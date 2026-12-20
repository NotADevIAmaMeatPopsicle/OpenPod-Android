#
# Copyright (C) 2026 The OpenPod Project
#
# SPDX-License-Identifier: Apache-2.0
#

# Inherit msm8996-common hardware definitions when building in a LineageOS 22.2 tree
-include device/lge/msm8996-common/BoardConfigCommon.mk

TARGET_BOARD_PLATFORM := msm8996
TARGET_BOOTLOADER_BOARD_NAME := msm8996

# Kernel (4.4.302-podmin+ with patches 0001-0029 including CEC and HDR10 EDID)
BOARD_KERNEL_PAGESIZE := 4096
BOARD_KERNEL_BASE := 0x80000000
BOARD_KERNEL_OFFSET := 0x00008000
BOARD_RAMDISK_OFFSET := 0x01000000
BOARD_TAGS_OFFSET := 0x00000100
BOARD_KERNEL_IMAGE_NAME := Image.gz-dtb
# Inline kernel UAPI headers (avoids SKIP_ROI_SIZE errors in mdss_mdp_overlay.c)
TARGET_KERNEL_CONFIG += vendor/lge/lge_alice_common.config vendor/lge/h850.config

# Display & HDR10 (enables SDM HWC getHdrCapabilities() from verified fb1/hdr_data)
TARGET_USES_COLOR_METADATA := true
TARGET_USES_HDR_DYNAMIC_METADATA := false
TARGET_USES_HWC2 := true
TARGET_USES_GRALLOC1 := true

# Audio: HDMI 5.1/7.1 PCM + AC3/E-AC3/DTS/TrueHD bitstream passthrough
BOARD_USES_ALSA_AUDIO := true
AUDIO_FEATURE_ENABLED_HDMI_PASSTHROUGH := true
AUDIO_FEATURE_ENABLED_MULTI_CHANNEL := true
AUDIO_FEATURE_ENABLED_COMPRESS_VOIP := false
AUDIO_FEATURE_ENABLED_SPKR_PROTECTION := false

# Wi-Fi & Bluetooth (Qualcomm QCA6174A)
BOARD_WLAN_DEVICE := qcwcn
WPA_SUPPLICANT_VERSION := VER_0_8_X
BOARD_HOSTAPD_DRIVER := NL80211
BOARD_WPA_SUPPLICANT_DRIVER := NL80211
BOARD_HAVE_BLUETOOTH_QCOM := true
QCOM_BT_USE_BTNV := true

# Vendor properties (kept in a .prop file so spaces in values are preserved)
TARGET_VENDOR_PROP += device/mersive/sp8096/vendor.prop

# No cellular radio / telephony
BOARD_PROVIDES_LIBRIL := false
