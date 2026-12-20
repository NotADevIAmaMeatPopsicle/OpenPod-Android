# OpenPod SP8096: LineageOS Android TV product
# TV base first (AOSP atv_base + LineageOS full TV), then the Pod device.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, device/google/atv/products/atv_base.mk)
$(call inherit-product, vendor/lineage/config/common_full_tv.mk)
$(call inherit-product, device/mersive/sp8096/device.mk)

PRODUCT_DEVICE := sp8096
PRODUCT_NAME := lineage_sp8096
PRODUCT_BRAND := OpenPod
PRODUCT_MODEL := OpenPod SP8096
PRODUCT_MANUFACTURER := OpenPod
PRODUCT_CHARACTERISTICS := tv
