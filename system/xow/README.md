# Xbox Wireless Adapter (`045e:02fe`) via Patched `xow`

This directory contains a source patch against upstream [`medusalix/xow`](https://github.com/medusalix/xow) (base commit `d335d6024f8380f52767a7de67727d9b2f867871`) enabling native low-latency Xbox wireless controller support on the SP8096 Linux 4.4 kernel via the Microsoft Xbox Wireless Adapter for Windows (Gen 2, USB ID `045e:02fe`, MediaTek MT7612U).

## What the Patch Fixes

- **Linux 4.4 `uinput` compatibility (`controller/input.h`, `controller/input.cpp`):**
  - Replaces `UI_ABS_SETUP` (Linux 4.5+ only) with `struct uinput_user_dev` + `write()` + `UI_DEV_CREATE`, fixing `InputException: Error setting up axis: Invalid argument` on SP8096's Linux 4.4 kernel.
  - Leaves `dongle/mt76.cpp`'s channel candidate table intact (the MT7612U firmware requires its original channel table matching `writeBeacon()`). If using 5 GHz Wi-Fi simultaneously with the adapter, use Ethernet or a short USB extension cable to physically separate the dongle from the Pod's internal Wi-Fi antennas.

## Build and Install (Static `aarch64`)

Microsoft's dongle firmware (`FW_ACC_00U.bin`) is proprietary and is **not** redistributed in this repository. Fetch it directly from Microsoft using `xow`'s `xow-get-firmware.sh` (or `xone-get-firmware.sh`).

```bash
# 1. Cross-compile static libusb-1.0 (without udev) for aarch64 into /tmp/xow-build/sysroot
# 2. Clone medusalix/xow at d335d6024f8380f52767a7de67727d9b2f867871 and apply our patch:
git apply 0001-sp8096-linux44-uinput.patch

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
