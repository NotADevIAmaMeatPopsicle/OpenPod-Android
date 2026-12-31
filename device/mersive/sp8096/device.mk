# OpenPod SP8096 device configuration
LOCAL_PATH := device/mersive/sp8096

# SP8096 framework/TV overlays (must precede msm8996-common overlays for priority)
DEVICE_PACKAGE_OVERLAYS += $(LOCAL_PATH)/overlay

# SoC / hardware support derived from LineageOS lge msm8996-common
# (phone-only sections removed; regenerate with tools/gen-hardware-mk.py)
$(call inherit-product, $(LOCAL_PATH)/sp8096-hardware.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/product_launched_with_m.mk)

# TV-appropriate Dalvik heap for 4 GB RAM
$(call inherit-product, frameworks/native/build/tablet-10in-xhdpi-2048-dalvik-heap.mk)

# Display: 1080p Android TV UI, 213 dpi (tvdpi Android TV standard)
TARGET_SCREEN_HEIGHT := 1080
TARGET_SCREEN_WIDTH := 1920
PRODUCT_PROPERTY_OVERRIDES += \
    ro.sf.lcd_density=213

# Storage: Pod eMMC fstab (7464900.sdhci), replaces the G5 UFS one.
# (No ramdisk copy: the working OpenPod boot ramdisk has none; first stage is unchanged.)
# (fstab.qcom is a module in sp8096/rootdir, listed by the generated hardware makefile)

PRODUCT_SOONG_NAMESPACES += \
    $(LOCAL_PATH)

# ---------------------------------------------------------------------------
# Pod hardware (ported from OpenPod-Android system/)
# ---------------------------------------------------------------------------

# Private blobs: QCA6174A BT HAL, ath10k modules + firmware, ACDB (not in public tree)
$(call inherit-product-if-exists, vendor/mersive/sp8096/sp8096-vendor.mk)

# Adreno 530 GPU firmware (from the LG h850 vendor blobs)
PRODUCT_COPY_FILES += \
    $(foreach f,a530_gpmu.fw2 a530_pfp.fw a530_pm4.fw a530_zap.b00 a530_zap.b01 a530_zap.b02 \
        a530_zap.elf a530_zap.mdt a530v1_pfp.fw a530v1_pm4.fw a530v2_seq.fw2 a530v3_gpmu.fw2 a530v3_seq.fw2,\
        vendor/lge/h850/proprietary/vendor/firmware/$(f):$(TARGET_COPY_OUT_VENDOR)/firmware/$(f))

# Init: Pod versions of the msm8996 init files, Pod bring-up rc and scripts
PRODUCT_PACKAGES += \
    init.qcom.rc.sp8096 \
    init.target.rc.sp8096 \
    ueventd.rc.sp8096 \
    init.pod.wifi.rc \
    pod-eth-mac.sh \
    pod-hdmi-hotplug.sh \
    pod-wifi-start.sh

# Audio: HDMI routing (speaker = ADV7533 on SEC_MI2S_RX), EDID-driven multichannel
# HDMI mixer (hdmi_multichannel + patched audio HAL), no phone speaker protection
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/audio/mixer_paths_tasha.xml:$(TARGET_COPY_OUT_VENDOR)/etc/mixer_paths_tasha.xml \
    $(LOCAL_PATH)/configs/audio/audio_platform_info.xml:$(TARGET_COPY_OUT_VENDOR)/etc/audio_platform_info.xml \
    $(LOCAL_PATH)/configs/audio/audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/audio_policy_configuration.xml \
    device/lge/g5-common/configs/media_profiles.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_profiles_V1_0.xml
PRODUCT_PROPERTY_OVERRIDES += \
    persist.speaker.prot.enable=false \
    persist.vendor.audio.speaker.prot.enable=false \
    vendor.audio.offload.passthrough=true

# Media: 4K60 AVC / 4K30 VP9 performance points, Venus perf mode
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/media/media_codecs_performance.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_performance.xml
PRODUCT_PROPERTY_OVERRIDES += \
    vidc.debug.perf.mode=1

# Software AV1 decoders off, so streaming apps pick Venus H.264/HEVC/VP9 (OpenPod upstream)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/media/media_codecs_google_c2_video.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_c2_video.xml

# Thermal: OpenPod TV profile (no 133 MHz Adreno cap)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/thermal/thermal-engine-8996.conf:$(TARGET_COPY_OUT_VENDOR)/etc/thermal-engine-8996.conf

# Wi-Fi: QCA6174A on upstream ath10k (modules loaded by init.pod.wifi.rc; HAL in vendor/mersive)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/wifi/wpa_supplicant_overlay.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/wpa_supplicant_overlay.conf \
    $(LOCAL_PATH)/configs/wifi/p2p_supplicant_overlay.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/p2p_supplicant_overlay.conf

# Bluetooth: QCA6174A "rome" over UART
# scripts/sync.sh installs configs/aconfig/hogp_reconnection_flag_values.textproto
# into build/release/aconfig/bp1a/com.android.bluetooth.flags/ so BLE HID-over-GATT
# controllers (Xbox Elite 2 / Series X|S) auto-reconnect after transient 0x3e RF drops.
PRODUCT_PROPERTY_OVERRIDES += \
    qcom.bluetooth.soc=rome \
    persist.vendor.qcom.bluetooth.soc=rome \
    vendor.qcom.bluetooth.soc=rome

# HDMI-CEC: native HAL (cec/) -> HdmiControlService as a playback device: One-Touch Play,
# standby both ways, AVR volume. (pod-tools/pod-cec-daemon is kept as source only.)
PRODUCT_PACKAGES += \
    android.hardware.tv.cec@1.0-service.sp8096
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.hdmi.cec.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.hdmi.cec.xml
PRODUCT_PROPERTY_OVERRIDES += \
    ro.hdmi.device_type=4 \
    ro.hdmi.cec_device_types=playback_device \
    ro.hdmi.wake_on_hotplug=true \
    ro.hdmi.set_menu_language=false \
    persist.sys.hdmi.keep_awake=false

# Native OpenPod TV Settings app (HDMI mode, CEC, Private DNS, live HW monitor, power menu)
PRODUCT_PACKAGES += \
    OpenPodSettings
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/OpenPodSettings/privapp-permissions-openpod.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/privapp-permissions-openpod.xml

# Open-source Android TV Remote Protocol v2 service (TCP 6466/6467 + _androidtvremote2._tcp, zero GApps)
PRODUCT_PACKAGES += \
    OpenPodRemote
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/OpenPodRemote/privapp-permissions-openpod-remote.xml:$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/permissions/privapp-permissions-openpod-remote.xml

# Xbox Bluetooth and USB controller keylayouts
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/Vendor_045e_Product_0b22.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b22.kl \
    $(LOCAL_PATH)/configs/Vendor_045e_Product_0b13.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b13.kl \
    $(LOCAL_PATH)/configs/Vendor_045e_Product_02e0.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_02e0.kl \
    $(LOCAL_PATH)/configs/Vendor_045e_Product_02e3.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_02e3.kl \
    $(LOCAL_PATH)/configs/Vendor_045e_Product_0b05.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b05.kl \
    $(LOCAL_PATH)/configs/Vendor_045e_Product_0b00.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b00.kl

# Override LineageOS ATV's partial Vendor_1d5a_Product_c081.kl so BT air-mouse/keyboard remotes keep full QWERTY
PRODUCT_PACKAGES += \
    Vendor_1d5a_Product_c081_sp8096.kl

# No modem: no RIL, no CNE; FRP on the Pod eMMC partition
PRODUCT_PROPERTY_OVERRIDES += \
    ro.radio.noril=yes \
    persist.cne.feature=0 \
    ro.frp.pst=/dev/block/bootdevice/by-name/frp

# USB (dwc3 at 7600000) and ADB. Ethernet ADB :5555 follows the USB-debugging toggle.
# ADB requires RSA key authorization (LineageOS default). For bring-up builds without the
# on-screen prompt, build with WITH_ADB_INSECURE=true (optional local bring-up only).
PRODUCT_PROPERTY_OVERRIDES += \
    sys.usb.controller=7600000.dwc3
PRODUCT_SYSTEM_DEFAULT_PROPERTIES += \
    persist.adb.tcp.port=5555
ifneq ($(TARGET_BUILD_VARIANT),user)
PRODUCT_SYSTEM_DEFAULT_PROPERTIES += \
    persist.sys.usb.config=adb
endif

# TODO (later): 4K port as the only display (ghost Display 0 / ADV7533), inline OpenPod kernel (modules from source).
