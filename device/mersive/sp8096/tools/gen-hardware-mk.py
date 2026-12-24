#!/usr/bin/env python3
"""Generate sp8096/sp8096-hardware.mk from device/lge/msm8996-common/msm8996.mk,
keeping only SoC/hardware sections and dropping phone-only ones (camera, RIL, sensors...).
Re-run after LineageOS updates msm8996.mk:
  tools/gen-hardware-mk.py device/lge/msm8996-common/msm8996.mk sp8096/sp8096-hardware.mk"""
import re, sys, pathlib
COMMON = "device/lge/msm8996-common"
src = pathlib.Path(sys.argv[1]).read_text()
# Whole sections that only make sense on the G5 phone
DROP = {"Lineage Health",   # needs a battery; without one it never registers and
        # LineageOS ChargingControlController blocks system_server until the watchdog kills it
        "Camera","Doze","Fingerprint","FlipFlap","Gesture Handler","GPS","IPACM","IRSC","LiveDisplay",
        "NFC","RIL","Sensors","Telephony","Touchscreen","Dalvik"}
# Single PRODUCT_PACKAGES / PRODUCT_COPY_FILES entries that sp8096 replaces with its own
# (device.mk / vendor/mersive/sp8096 install the Pod versions)
DROP_ITEMS = {
    "init.qcom.rc", "init.target.rc", "ueventd.qcom.rc",       # Pod versions in sp8096/rootdir
    "android.hardware.bluetooth@1.0-impl",                       # Broadcom BT stack -> QCA6174 (QTI HAL)
    "android.hardware.bluetooth@1.0-service", "libbt-vendor",
    "android.hardware.wifi-service",                             # Broadcom build -> gemini qcwcn HAL
    COMMON + "/bluetooth/bt_vendor.conf:system/etc/bluetooth/bt_vendor.conf",
}
# vendor_prop.mk values that sp8096 replaces in device.mk
OVERRIDDEN_PROPS = [
    "ro.sf.lcd_density",                          # G5 panel 560 -> TV 320
    "persist.cne.feature",                        # no modem -> 0
    "persist.vendor.audio.speaker.prot.enable",   # no phone speaker -> false
    "vendor.audio.offload.passthrough",           # HDMI AVR passthrough -> true
    "vidc.debug.perf.mode",                       # Venus perf mode -> 1
    "ro.frp.pst",                                 # UFS persistent -> eMMC frp
]
# PRODUCT_COPY_FILES destinations that sp8096 device.mk replaces with Pod versions.
# (Inherited copy entries win over device.mk's, so the originals must not be listed at all.)
REPLACED_DESTS = (
    "/etc/audio_platform_info.xml", "/etc/audio_policy_configuration.xml",
    "/etc/media_codecs_performance.xml", "/etc/media_codecs_google_c2_video.xml",
    "/etc/wifi/wpa_supplicant_overlay.conf", "/etc/wifi/p2p_supplicant_overlay.conf",
    "/etc/mixer_paths_tasha.xml", "/etc/thermal-engine-8996.conf",
    "/etc/permissions/android.software.sip.voip.xml",
)
# Phone/carrier apps in LG's vendor blob list. On a Pod (no modem) QtiTelephonyService and
# friends crash-loop, and the crash count drives RescueParty into reboots/factory resets.
VENDOR_MK = "vendor/lge/msm8996-common/msm8996-common-vendor.mk"
VENDOR_OUT = "device/mersive/sp8096/sp8096-common-vendor.mk"
DROP_VENDOR_PACKAGES = {
    "CneApp", "IWlanService", "QtiTelephonyService", "dpmserviceapp", "qcrilmsgtunnel",
    "SprintDM", "SprintHM", "UnifiedSettingsApp", "VZWAPNLib", "VZWAVSLibrary",
}
# LG carrier library declarations refer to absent APKs/JARs and advertise LTE.
# CNE is disabled on the Pod. Keep unrelated Wi-Fi and Ethernet configuration.
CARRIER_DEST = re.compile(
    r"^(?:\$\(TARGET_COPY_OUT_SYSTEM\)/etc/permissions/com\.(?:verizon|vzw)\.[\w.]+"
    r"|\$\(TARGET_COPY_OUT_SYSTEM\)/etc/cne/Nexus/(?:ATT|ROW|VZW)/\w+"
    r"|\$\(TARGET_COPY_OUT_VENDOR\)/etc/cne/wqeclient/(?:ATT|ROW|VZW)/\w+)\.xml$"
)


# Drop complete phone-only groups, not the QMI, CNE or DPM client libraries.
PHONE_MODULES = {
    "qcrild", "libril-qc-hal-qmi", "cnd", "dpmd", "dpmQmiMgr",
    "libmmcamera_chromaflash_lib", "libmmcamera_optizoom_lib",
    "libmmcamera_stillmore_lib", "libmmcamera_trueportrait_lib",
    "libmmcamera_ubifocus_lib", "libchromaflash", "liboptizoom",
    "libseemore", "libtrueportrait", "libubifocus", "libshim_camera",
    "libts_detected_face_hal", "libts_face_beautify_hal",
}
PHONE_VENDOR_FILES = re.compile(
    r"\$\(TARGET_COPY_OUT_VENDOR\)/(?:"
    r"etc/camera/(?:film/\d+_film|selfie/\d+_selfie)\.dat"
    r"|firmware/cpp_firmware_v1_\d+_\d+\.fw"
    r"|firmware/image/modem_pr/mcfg/configs/mcfg_(?:hw|sw)/.+/mcfg_(?:hw|sw)\.mbn"
    r"|radio/qcril_database/(?:qcril\.db|upgrade/\w+\.sql)"
    r"|etc/init/(?:qcrild|cnd|dpmQmiMgr)\.rc"
    r"|lib/libpn548ad_fw\.so)"
)


def gen_vendor(top):
    keep, gone = [], []
    for line in pathlib.Path(top, VENDOR_MK).read_text().splitlines():
        item = line.strip().removesuffix("\\").strip()
        dest = item.partition(":")[2]
        if item in DROP_VENDOR_PACKAGES:
            gone.append(item)
        elif not (item in PHONE_MODULES or CARRIER_DEST.fullmatch(dest)
                  or PHONE_VENDOR_FILES.fullmatch(dest)
                  or dest == "$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/init/dpmd.rc"):
            keep.append(line)
            continue
        # A removed item can terminate a multiline PRODUCT_COPY_FILES or
        # PRODUCT_PACKAGES assignment. Do not join it to the next Make rule.
        if not line.rstrip().endswith("\\") and keep and keep[-1].endswith("\\"):
            keep[-1] = keep[-1][:-1].rstrip()
    hdr = ["# GENERATED by tools/gen-hardware-mk.py from " + VENDOR_MK,
           "# Dropped phone/carrier apps: " + ", ".join(gone),
           "# Phone-only native modules and data filtered by gen-hardware-mk.py.", ""]
    pathlib.Path(top, VENDOR_OUT).write_text("\n".join(hdr + keep) + "\n", newline="\n")
    return gone


lines = src.splitlines(); out=[]; dropped=[]; cur=None; skip=False; items=[]
for l in lines:
    m = re.match(r"^# ([A-Za-z][A-Za-z0-9 /&-]*)$", l)
    if m and not l.startswith("# Copyright") and not l.startswith("# Licensed") and len(m.group(1))<40:
        cur = m.group(1).strip(); skip = cur in DROP
        if skip: dropped.append(cur)
    if skip: continue
    l = l.replace("$(LOCAL_PATH)", COMMON)
    l = l.replace("inherit-product, " + VENDOR_MK, "inherit-product, " + VENDOR_OUT)
    item = l.strip().rstrip("\\").strip()
    if ":" in item and item.split(":",1)[1].endswith(REPLACED_DESTS):
        items.append(item); continue
    if item in DROP_ITEMS:
        items.append(l.strip().rstrip("\\").strip()); continue
    out.append(l)
    if "vendor_prop.mk" in l:
        # Props that device.mk sets to Pod values; a second assignment fails build.prop
        out.append("# Props that device.mk sets to Pod values (a duplicate assignment fails build.prop)")
        out.append("PRODUCT_PROPERTY_OVERRIDES := $(filter-out " + " ".join(p + "=%" for p in OVERRIDDEN_PROPS)
                   + ",$(PRODUCT_PROPERTY_OVERRIDES))")
hdr = ["# GENERATED by tools/gen-hardware-mk.py from device/lge/msm8996-common/msm8996.mk",
       "# Dropped phone-only sections: " + ", ".join(dropped),
       "# Replaced by sp8096 versions: " + ", ".join(i.split(":")[0].split("/")[-1] for i in items), ""]
pathlib.Path(sys.argv[2]).write_text("\n".join(hdr+out)+"\n")
print("dropped vendor apps:", gen_vendor(pathlib.Path(sys.argv[1]).resolve().parents[3]))
print("dropped sections:", dropped); print("dropped items:", items)
