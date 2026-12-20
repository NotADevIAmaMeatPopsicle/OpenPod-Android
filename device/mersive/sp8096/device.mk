#
# Copyright (C) 2026 The OpenPod Project
#
# SPDX-License-Identifier: Apache-2.0
#

# Resource overlays (UI_MODE_TYPE_TELEVISION, no telephony, no battery, TvSettings surround/CEC/BT setup)
DEVICE_PACKAGE_OVERLAYS += \
    $(LOCAL_PATH)/overlay

# Native Android TV HDMI-CEC HAL (fb1/cec -> HdmiControlService: One-Touch Play, Standby, AVR volume)
PRODUCT_PACKAGES += \
    android.hardware.tv.cec@1.0-service.sp8096 \
    TvSettings \
    TvSystemUI

# Android TV / Leanback permissions
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.software.leanback.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.software.leanback.xml \
    frameworks/native/data/etc/android.hardware.type.television.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.type.television.xml \
    frameworks/native/data/etc/android.hardware.hdmi.cec.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.hdmi.cec.xml \
    frameworks/native/data/etc/android.hardware.ethernet.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.ethernet.xml \
    frameworks/native/data/etc/android.hardware.wifi.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.wifi.xml \
    frameworks/native/data/etc/android.hardware.bluetooth.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.bluetooth.xml \
    frameworks/native/data/etc/android.hardware.bluetooth_le.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.bluetooth_le.xml

# OpenPod init, power, thermal, Ethernet MAC, and Xbox TV keylayouts
PRODUCT_COPY_FILES += \
    device/mersive/sp8096/../../../system/init/init.pod.wifi.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/init.pod.wifi.rc \
    device/mersive/sp8096/../../../system/bin/init.power.sh:$(TARGET_COPY_OUT_VENDOR)/bin/init.power.sh \
    device/mersive/sp8096/../../../system/etc/thermal-engine-8996.conf:$(TARGET_COPY_OUT_VENDOR)/etc/thermal-engine-8996.conf \
    device/mersive/sp8096/../../../system/scripts/pod-eth-mac.sh:$(TARGET_COPY_OUT_VENDOR)/bin/pod-eth-mac.sh \
    device/mersive/sp8096/../../../system/scripts/pod-hdmi-hotplug.sh:$(TARGET_COPY_OUT_VENDOR)/bin/pod-hdmi-hotplug.sh \
    device/mersive/sp8096/../../../system/keylayout/Vendor_045e_Product_0b13.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b13.kl \
    device/mersive/sp8096/../../../system/keylayout/Vendor_045e_Product_02e0.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_02e0.kl \
    device/mersive/sp8096/../../../system/keylayout/Vendor_045e_Product_02e3.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_02e3.kl \
    device/mersive/sp8096/../../../system/keylayout/Vendor_045e_Product_0b05.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b05.kl \
    device/mersive/sp8096/../../../system/keylayout/Vendor_045e_Product_0b22.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/Vendor_045e_Product_0b22.kl

# TV properties (320 dpi 1080p UI, no RIL, OpenPod BT name, ADB key auth)
PRODUCT_PROPERTY_OVERRIDES += \
    ro.sf.lcd_density=320 \
    ro.radio.noril=yes \
    ro.config.media_vol_default=15 \
    ro.adb.secure=1 \
    ro.hdmi.device_type=4 \
    ro.hdmi.wake_on_hotplug=true \
    ro.hdmi.set_menu_language=false \
    persist.sys.hdmi.keep_awake=false \
    bluetooth.device.default_name=OpenPod\ SP8096 \
    qcom.bluetooth.soc=rome \
    persist.vendor.qcom.bluetooth.soc=rome \
    vendor.qcom.bluetooth.soc=rome \
    persist.speaker.prot.enable=false \
    persist.vendor.audio.speaker.prot.enable=false
