# OpenPod SP8096 board configuration
DEVICE_PATH := device/mersive/sp8096

# SoC board config from LineageOS lge msm8996-common (no g5/h850 layers)
-include device/lge/msm8996-common/BoardConfigCommon.mk

# Kernel: OpenPod 4.4.302 kernel + Pod DTB, prebuilt (extracted from SP8096 boot image).
# The signed boot.img is produced by OpenPod's pack-pod-boot.py (VerifiedBoot v1), not by this build.
# Kernel: the tree builds msm8996-common's kernel/lge/msm8996 (lge_msm8996_defconfig) so the HALs get
# matching UAPI headers (KERNEL_OBJ/usr); a forced prebuilt generates no headers.
# The image actually booted on the Pod is OpenPod's 4.4.302 kernel + Pod DTB, prebuilt/Image.gz-dtb,
# packed with $(OUT)/ramdisk.img and signed by OpenPod's pack-pod-boot.py (VerifiedBoot v1).
# TODO: build OpenPod's patched kernel inline (Pod DTB, pod config, OpenPod patches).
# Same config stack as the official h850 build (base + G5 'alice' + h850 fragments); the LG
# display code (e.g. SKIP_ROI_SIZE) does not compile with the base defconfig alone.
TARGET_KERNEL_CONFIG += vendor/lge/lge_alice_common.config vendor/lge/h850.config
BOARD_KERNEL_CMDLINE := console=ttyHSL0,115200,n8 androidboot.console=ttyHSL0 androidboot.hardware=qcom user_debug=31 msm_rtb.filter=0x237 ehci-hcd.park=3 lpm_levels.sleep_disabled=1 cma=32M@0-0xffffffff msm-restart.download_mode=0 log_buf_len=4M usbcore.usbfs_memory_mb=32 androidboot.boot_devices=soc/7464900.sdhci loop.max_part=7

# Pod eMMC partition sizes (bytes)
BOARD_BOOTIMAGE_PARTITION_SIZE := 67108864
BOARD_RECOVERYIMAGE_PARTITION_SIZE := 67108864
BOARD_SYSTEMIMAGE_PARTITION_SIZE := 3221225472
BOARD_CACHEIMAGE_PARTITION_SIZE := 268435456

TARGET_OTA_ASSERT_DEVICE := sp8096
TARGET_RECOVERY_FSTAB := $(DEVICE_PATH)/rootdir/etc/fstab.qcom

# Properties whose values contain spaces (make lists would split them)
TARGET_VENDOR_PROP += $(DEVICE_PATH)/vendor.prop

# Audio: compile HDMI compressed bitstream passthrough (audio_extn/passthru.c)
AUDIO_FEATURE_ENABLED_HDMI_PASSTHROUGH := true

# VINTF: msm8996-common manifest minus phone-only HALs
DEVICE_MANIFEST_FILE := $(DEVICE_PATH)/manifest.xml

# Wi-Fi: QCA6174A on upstream ath10k_pci. Kept bcmdhd here so wpa_supplicant/hostapd match
# SP8096; the Wi-Fi HAL itself is the gemini Qualcomm one from vendor/mersive/sp8096.

# Root mount points the Pod fstab needs (QCA6174A BT firmware partition). Without it
# mount_all fails, init never triggers the data-ready stage and installd never starts.
BOARD_ROOT_EXTRA_FOLDERS += bt_firmware

# SELinux: labels for the Pod-only paths above
BOARD_VENDOR_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/vendor

# Private: Pod kernel modules
-include vendor/mersive/sp8096/BoardConfigVendor.mk
