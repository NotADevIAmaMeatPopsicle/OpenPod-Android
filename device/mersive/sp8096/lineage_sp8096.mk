#
# Copyright (C) 2026 The OpenPod Project
#
# SPDX-License-Identifier: Apache-2.0
#

# Inherit native Android TV base product (TvSettings, TvSystemUI, UI_MODE_TYPE_TELEVISION, no telephony)
$(call inherit-product, device/google/atv/products/atv_base.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)

# Inherit LineageOS Android TV configuration
$(call inherit-product, vendor/lineage/config/common_full_tv.mk)

# Inherit SP8096 hardware and OpenPod configs
$(call inherit-product, device/mersive/sp8096/device.mk)

PRODUCT_NAME := lineage_sp8096
PRODUCT_DEVICE := sp8096
PRODUCT_BRAND := OpenPod
PRODUCT_MODEL := OpenPod SP8096
PRODUCT_MANUFACTURER := Mersive

PRODUCT_GMS_CLIENTID_BASE := android-openpod

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="sp8096-user 15 AP4A.250205.002 release-keys" \
    BuildFingerprint=OpenPod/lineage_sp8096/sp8096:15/AP4A.250205.002/1:user/release-keys
