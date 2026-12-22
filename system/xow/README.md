# Xbox Wireless Adapter (`045e:02fe`) via Patched `xow`

This directory contains a source patch against upstream [`medusalix/xow`](https://github.com/medusalix/xow) (base commit `d335d6024f8380f52767a7de67727d9b2f867871`) enabling native low-latency Xbox wireless controller support on the SP8096 Linux 4.4 kernel via the Microsoft Xbox Wireless Adapter for Windows (Gen 2, USB ID `045e:02fe`, MediaTek MT7612U).

## What the Patch Fixes

1. **Linux 4.4 `uinput` compatibility (`controller/input.h`, `controller/input.cpp`):**
   - Replaces `UI_ABS_SETUP` (Linux 4.5+ only) with `struct uinput_user_dev` + `write()` + `UI_DEV_CREATE`, fixing `InputException: Error setting up axis: Invalid argument` on SP8096's Linux 4.4 kernel.
2. **5 GHz Wi-Fi co-channel interference fix (`dongle/mt76.cpp`):**
   - Removes UNII-3 channels 149-165 (`0x95`, `0x99`, `0x9d`, `0xa1`, `0xa5`) from `FW_CHANNEL_CANDIDATES_SET` and parks the initial radio channel on UNII-1 channel 36 (`0x24`, 5180 MHz).
   - Prevents the Pod's internal QCA6174A 5 GHz Wi-Fi radio (commonly operating at 20 dBm on channels 149-161) from jamming the adjacent USB dongle and causing repeated controller disconnects while on Wi-Fi.

## Build and Install (Static `aarch64`)

Microsoft's dongle firmware (`FW_ACC_00U.bin`) is proprietary and is **not** redistributed in this repository. Fetch it directly from Microsoft using `xow`'s `xow-get-firmware.sh` (or `xone-get-firmware.sh`).

```bash
# 1. Cross-compile static libusb-1.0 (without udev) for aarch64 into /tmp/xow-build/sysroot
# 2. Clone medusalix/xow at d335d6024f8380f52767a7de67727d9b2f867871 and apply our patch:
git apply 0001-sp8096-linux44-uinput-and-unii1-channels.patch

# 3. Build static aarch64 xow pointing to /vendor/firmware/xow_dongle.bin:
make BUILD=RELEASE \
  FIRMWARE=/vendor/firmware/xow_dongle.bin \
  CXX=aarch64-linux-gnu-g++ \
  CPPFLAGS="-I/tmp/xow-build/sysroot/include" \
  LDFLAGS="-static -L/tmp/xow-build/sysroot/lib" \
  xow

# 4. Deploy binary and user-fetched firmware to the Pod:
adb root
adb shell mount -o rw,remount /
adb push xow /vendor/bin/xow
adb push xow_dongle.bin /vendor/firmware/xow_dongle.bin
adb shell "chmod 0755 /vendor/bin/xow; chmod 0644 /vendor/firmware/xow_dongle.bin; mount -o ro,remount /"
```

Once `/vendor/bin/xow` is present, `init.pod.wifi.rc` starts `service pod_xow` automatically on boot. Pair controllers using the physical pairing button on the dongle and controller; `Vendor_045e_Product_0b00.kl` maps the Xbox Guide button to Android TV `HOME`.
