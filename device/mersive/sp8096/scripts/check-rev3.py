#!/usr/bin/env python3
"""Check a clean SP8096 product output directory before flashing."""
import re
import sys
from pathlib import Path

if len(sys.argv) != 2:
    sys.exit("Usage: python3 check-rev3.py PRODUCT_OUT")

out = Path(sys.argv[1])
roots = [out / "system", out / "system_ext", out / "product", out / "vendor"]
# A merged system image can stage the other partitions under system/.
roots.extend(out / "system" / name for name in ("system_ext", "product", "vendor"))
roots = {p.resolve() for p in roots if p.is_dir()}
if not (out / "system").is_dir():
    sys.exit("Missing system staging directory")

forbidden = (
    "app/*/CameraExtensionsProxy.apk", "app/*/PrintSpooler.apk",
    "priv-app/*/CameraExtensionsProxy.apk", "priv-app/*/PrintSpooler.apk",
    "etc/permissions/com.verizon.*.xml", "etc/permissions/com.vzw.*.xml",
    "etc/cne/Nexus/*/*.xml", "etc/cne/wqeclient/*/*.xml",
    "etc/camera/film/*_film.dat", "etc/camera/selfie/*_selfie.dat",
    "firmware/cpp_firmware_v1_*.fw", "lib/libpn548ad_fw.so",
    "firmware/image/modem_pr/mcfg/configs/**/mcfg_*.mbn",
    "radio/qcril_database/qcril.db", "radio/qcril_database/upgrade/*.sql",
    "bin/hw/qcrild", "bin/init.radio.sh", "lib*/libril-qc-hal-qmi.so",
    "bin/cnd", "bin/dpmd", "bin/dpmQmiMgr",
    "etc/init/cnd.rc", "etc/init/dpmd.rc", "etc/init/dpmQmiMgr.rc", "etc/init/qcrild.rc",
    "lib*/libmmcamera_*_lib.so", "lib*/libshim_camera.so",
    "lib*/libts_detected_face_hal.so", "lib*/libts_face_beautify_hal.so",
    "lib*/libchromaflash.so", "lib*/liboptizoom.so", "lib*/libseemore.so",
    "lib*/libtrueportrait.so", "lib*/libubifocus.so",
)
errors = [f"Unexpected {path}" for root in roots for pattern in forbidden
          for path in root.glob(pattern)]
for pattern in (
    "priv-app/OpenPodSettings/OpenPodSettings.apk", "etc/init/init.pod.wifi.rc",
    "etc/init/hw/init.qcom.rc", "etc/init/hw/init.target.rc", "etc/init/ipacm.rc",
    "bin/ipacm", "bin/thermal-engine", "bin/qseecomd",
    "lib/modules/ath10k_pci.ko", "lib/modules/bluetooth-power.ko",
):
    if not any((root / pattern).is_file() for root in roots):
        errors.append(f"Missing {pattern}")

# Check the staged rc files too. Donor init rules can survive independently
# of PRODUCT_PACKAGES, or be restored by a later vendor copy.
obsolete = {
    "vendor.rfs_access", "vendor.msm_irqbalance", "port-bridge", "qmuxd",
    "vendor.ipacm-diag", "fpc_early_loader", "qfp-daemon", "qvop-daemon",
    "vendor.radio-sh", "vendor.qcamerasvr", "vendor.qcrild", "vendor.qcrild2",
    "vendor.qcrild3", "vendor.cnd", "dpmQmiMgr", "dpmd",
}
ipacm = []
for root in sorted(roots):
    for rc in (root / "etc/init").rglob("*.rc"):
        if not rc.is_file():
            continue
        for n, line in enumerate(rc.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            match = re.match(r"\s*(service|start|stop|restart)\s+(\S+)", line)
            if not match:
                continue
            command, name = match.groups()
            if name in obsolete:
                errors.append(f"{rc}:{n} references retired service {name}")
            if name == "vendor.ipacm" and command == "service":
                ipacm.append(rc)
if len(ipacm) != 1:
    errors.append(f"Expected one vendor.ipacm service, found {len(ipacm)}")
if errors:
    sys.exit("\n".join(sorted(errors)))
print("SP8096 package, firmware and init checks passed in staging.")
