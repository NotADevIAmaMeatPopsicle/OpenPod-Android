# Building from Source

This guide reproduces the full **SP8096 Android 15 (LineageOS 22.2)** boot, recovery, and system images on **Ubuntu 24.04** (native Linux or WSL2).

---

## 1. Host Prerequisites (Ubuntu 24.04 / WSL2)

```bash
sudo apt-get update
sudo apt-get install -y \
  git bc bison flex libssl-dev device-tree-compiler \
  gcc-aarch64-linux-gnu binutils-aarch64-linux-gnu \
  python3 python3-cryptography cpio gzip xz-utils e2fsprogs \
  android-sdk-libsparse-utils
```

## 2. Upstream Donor Inputs (Not Stored in This Repo)

Download or extract these upstream inputs into a local working directory (e.g. `export POD_WORK="$HOME/sp8096-build"`):

1. **Kernel source:** LineageOS `android_kernel_lge_msm8996` (Linux 4.4.302, branch `lineage-22.2`; tested on commit `9448843df28073c841f8bc80bc296e43a98818ed`, identical to `lineage-22.1`)
   ```bash
   git clone --depth 1 -b lineage-22.2 https://github.com/LineageOS/android_kernel_lge_msm8996.git "$POD_WORK/android_kernel_lge_msm8996"
   ```
2. **System & recovery donor:** Official **LineageOS 22.2** ZIP for **LG G5 (`h850`)**. Extract `system.img`, the boot ramdisk (`h850-boot-ramdisk.raw`), and the recovery ramdisk (`h850-recovery-ramdisk.raw`) into `$POD_WORK` / `$POD_DONOR_DIR`.
3. **QCA6174A Wi-Fi & BT HAL donor:** Official **LineageOS 22.2** ZIP for **Xiaomi Mi 5 (`gemini`)**. Extract QTI Wi-Fi/BT HALs using `system/scripts/extract-gemini-wifi-hal.sh` and `system/scripts/extract-gemini-bt-hal.sh`.
4. **Upstream QCA6174A Wi-Fi firmware (`linux-firmware`):**
   - `ath10k/QCA6174/hw3.0/firmware-6.bin` (`WLAN.RM.4.4.1-00309`) Ã¢â€ â€™ install as `firmware-5.bin`
   - `ath10k/QCA6174/hw3.0/board-2.bin` and `board.bin`
5. **Your Pod's own stock `boot-backup.img`** (for boot header geometry/pagesize/cmdline reference).

---

## 3. Build the Kernel, DTB, and Matched Modules

```bash
export POD_KERNEL_SRC="$POD_WORK/android_kernel_lge_msm8996"
export POD_OUT="$POD_WORK/build-pod-minimal"
export POD_JOBS="$(nproc)"

# Apply the full ordered series through 0038, then copy the shims.
cd "$POD_KERNEL_SRC"
for p in /path/to/repo/kernel/patches/*.patch; do
  git apply "$p"
done
cp /path/to/repo/kernel/shims/wlan.c drivers/misc/wlan.c
grep -q "wlan.o" drivers/misc/Makefile || echo "obj-m += wlan.o" >> drivers/misc/Makefile

# Build Image.gz and loadable modules (ath10k_pci, bluetooth-power, wlan, etc.)
# Fast boot (quiet, no IOMMU pagetable selftest) is the default; set
# POD_VERBOSE_BOOT=1 to restore earlycon, ignore_loglevel, and the IOMMU
# selftest across build-minimal-diagnostic.sh, pack-los22-boot.sh, and
# pack-los22-recovery.sh.
bash /path/to/repo/kernel/scripts/build-minimal-diagnostic.sh

# Build static arm64 HDMI-CEC daemon (install to /vendor/bin/pod-cec-daemon)
aarch64-linux-gnu-gcc -static -O2 -Wall -Wextra \
  /path/to/repo/system/cec/pod-cec-daemon.c -o "$POD_WORK/pod-cec-daemon"
aarch64-linux-gnu-strip "$POD_WORK/pod-cec-daemon"

# Build DTB, enforce < 0x2000000 layout ceiling, pack & verify signed boot and recovery images
# (You can alternatively reuse signed TWRP from erikb-lab/solstice-pod-gen3-androidtv for recovery.)
bash /path/to/repo/kernel/scripts/rebuild-dtb-and-pack-los22.sh
bash /path/to/repo/kernel/scripts/pack-los22-recovery.sh
```

> [!IMPORTANT]
> Always verify `check-image-layout.py` and `verify-packed-diagnostic.py` pass before RAM-booting (`fastboot boot`) the resulting boot image.

---

## 4. Build the Patched LineageOS 22.2 System Image

Run `prepare-pod-los22-system.sh` **first** (it removes LG `sns`/`drm`/`mpt` fstab mounts and sets initial `7600000.dwc3` USB props), then run `patch-los22-pod-hals.sh` (which installs `firmware-5.bin`, `wlan.ko`, `init.pod.wifi.rc`, `pod-hdmi-hotplug.sh`, `pod-cec-daemon`, `thermal-engine-8996.conf`, and `init.power.sh`, disables software AV1 decoders, sets full-scale `15/15` HDMI media volume default, and sets `ro.radio.noril=yes` to eliminate telephony ANRs):

```bash
export POD_DONOR_DIR="$POD_WORK/h850-donor"
export POD_OUT_DIR="$POD_WORK/out"
export POD_CEC_BIN="$POD_WORK/pod-cec-daemon"

bash /path/to/repo/system/scripts/prepare-pod-los22-system.sh
bash /path/to/repo/system/scripts/patch-los22-pod-hals.sh
```

This produces `$POD_OUT_DIR/pod-los22-system.simg` alongside `pod44-los22-boot-signed.img` and `pod44-los22-recovery-signed.img`, ready for `installer/flash-new-pod.ps1` or **OpenPod Patcher**.

---

## 5. Building Rev 4 Native Android TV from Source (`device/mersive/sp8096/`)

For a full source-built **LineageOS 22.2 Native Android TV** image (`lineage_sp8096-bp1a-userdebug`, Rev 4) with `OpenPodSettings`, native `android.hardware.tv.cec@1.0-service.sp8096`, Dolby Digital/Digital Plus HDMI passthrough, `hogp_reconnection=ENABLED`, patched thermal telemetry, `pod-wifi-start.sh`, and the 130-file LG phone debloat:

1. **Install build dependencies** on Ubuntu 24.04 (64 GB RAM and ~400 GB free disk recommended; e.g. a temporary cloud builder with local NVMe + attached ext4 volume):
   ```bash
   sudo apt-get update
   sudo apt-get install -y \
     git git-lfs bc bison flex libssl-dev device-tree-compiler \
     gcc-aarch64-linux-gnu binutils-aarch64-linux-gnu \
     python3 python3-cryptography cpio gzip xz-utils e2fsprogs \
     android-sdk-libsparse-utils ccache curl zip unzip rsync \
     build-essential libncurses-dev zlib1g-dev libxml2-utils xsltproc \
     fontconfig lz4 schedtool libelf-dev libtinfo6
   curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o /usr/local/bin/repo
   chmod +x /usr/local/bin/repo
   ```
2. **Sync LineageOS 22.2 and apply SP8096 patches** (pulls `TheMuppets/proprietary_vendor_lge_*` via `pod-h850.xml`, applies all 5 SP8096 audio/display/TvSettings patches, and enables `hogp_reconnection=ENABLED`):
   ```bash
   export SRC_DIR=/path/to/los22
   export REPO_ROOT=/path/to/OpenPod-Android
   mkdir -p "$SRC_DIR"
   bash "$REPO_ROOT/device/mersive/sp8096/scripts/sync.sh"
   mkdir -p "$SRC_DIR/device/mersive"
   cp -a "$REPO_ROOT/device/mersive/sp8096" "$SRC_DIR/device/mersive/sp8096"
   ```
3. **Populate `vendor/mersive/sp8096`** from your own donor/Pod files (QCA6174A `gemini` BT/Wi-Fi HALs, `ath10k` `QCA6174/hw3.0` firmware, matched `4.4.302-podmin+` kernel modules, and stock Pod `*_cal.acdb`):
   ```bash
   cd "$SRC_DIR"
   bash device/mersive/sp8096/extract-files.sh \
     --gemini-dir /path/to/gemini-vendor \
     --ath10k-dir /path/to/ath10k-hw3.0 \
     --modules-dir /path/to/matched-modules \
     --acdb-dir /path/to/stock-acdbdata \
     --out "$SRC_DIR/vendor/mersive/sp8096"
   ```
4. **Build `system.img` and `ramdisk.img` and run the Rev 4 staging checker:**
   ```bash
   cd "$SRC_DIR"
   OUT_DIR=/path/to/out JOBS="$(nproc)" bash device/mersive/sp8096/scripts/build-sp8096.sh
   python3 device/mersive/sp8096/scripts/check-rev3.py /path/to/out/target/product/sp8096 --rev4
   ```
5. **Pack and verify the signed Rev 4 `boot.img`:**
   - **GZIP ramdisk required:** LineageOS 22.2 outputs `$OUT/ramdisk.img` compressed with **XZ** (`fd377a58`), while the Linux 4.4 Pod kernel requires **GZIP** (`1f8b0800`). Convert it first (`xz -dc "$OUT/ramdisk.img" | gzip -9 > ramdisk.gz`) or reuse the verified GZIP ramdisk from your Pod's working boot image. `pack-pod-boot.py` rejects non-GZIP ramdisks.
   - **AOSP public test `verity.pk8`:** AOSP removed `verity.pk8` from `build/make/target/product/security/` in Android 14+. Fetch the public AOSP test key (for example from `LineageOS/android_build` branch `lineage-18.1`) and convert it to PEM:
     ```bash
     openssl pkcs8 -inform DER -nocrypt -in verity.pk8 -out verity.pem
     ```
   - **Check layout, pack, and verify before touching hardware:**
     ```bash
     # Default fast-boot cmdline (swap "quiet" back to
     # "earlycon=msm_serial_dm,0x075b0000 ignore_loglevel" for verbose serial bringup).
     EXTRA_CMDLINE="console=ttyMSM0,115200n8 quiet androidboot.selinux=permissive androidboot.boot_devices=soc/7464900.sdhci loop.max_part=7"
     python3 "$REPO_ROOT/kernel/scripts/check-image-layout.py" "$IMG" "$DTB" --boot-header "$STOCK_BOOT"
     VERITY_KEY=/path/to/verity.pem POD_EXTRA_CMDLINE="$EXTRA_CMDLINE" \
       python3 -I "$REPO_ROOT/kernel/scripts/pack-pod-boot.py" \
       "$IMG" "$DTB" "$STOCK_BOOT" "$RAMDISK_GZ" boot-unsigned.img pod44-rev4-boot-signed.img
     python3 "$REPO_ROOT/kernel/scripts/verify-packed-diagnostic.py" \
       pod44-rev4-boot-signed.img "$IMG" "$DTB" "$RAMDISK_GZ" "$STOCK_BOOT" \
       --extra-cmdline "$EXTRA_CMDLINE"
     ```
   - **Always RAM-boot first:** Test every new boot image with `fastboot boot pod44-rev4-boot-signed.img` and confirm ADB, Wi-Fi, Bluetooth, and kernel modules before running `fastboot flash boot`.
6. **Optional post-flash tuning on the Pod:**
   - Hide the status-bar battery icon across non-TV apps: `adb shell settings put secure icon_blacklist battery`
   - Set snappier `0.5x` TV UI animations: `adb shell settings put global window_animation_scale 0.5` (and `transition_animation_scale`, `animator_duration_scale`)
   - After installing and signing into streaming apps, run ART AOT compilation immediately instead of waiting for overnight idle: `adb shell cmd package compile -m speed -f <package>`
   - **Windows ADB tip:** Prefer network ADB (`adb connect <pod-ip>:5555`) for long backup/maintenance tasks; repeated `adb.exe` server restarts over USB on Windows can reset the Linux 4.4 `7600000.dwc3` gadget and trigger a `PS_HOLD` reboot.

## Rev 3 native TV package check

The source build uses OpenPodSettings module overrides to omit PrintSpooler and
CameraExtensionsProxy. The Pod advertises neither printing nor camera support.
The vendor makefile generator skips LG carrier network profiles and Verizon
permission declarations, including three incorrect cellular feature flags.
The SP8096 tree also excludes the LG camera effects, camera postprocessing
firmware, PN548 NFC firmware, modem profiles, QCRIL database and radio daemon.
It omits the CNE and DPM daemons that previously ran until boot completion.
Keep the shared networking libraries, contacts and calendar providers,
Setup Wizard, and APEX modules. IPACM retains its packaged init definition.

On Rev 2 these exclusions matched 130 files totaling 53,492,836 bytes before
compression. The actual size change depends on the build and image layout.
The donor image patch scripts do not apply these source build exclusions.

After a clean native build, check the staging tree from the LineageOS root
before flashing. The checker also detects stale service references and requires
exactly one IPACM service definition.

```bash
python3 device/mersive/sp8096/scripts/check-rev3.py "$OUT"
```

On the flashed Pod, verify that the following filters return no matches.

```bash
adb shell pm list packages -s | grep -E '^package:com[.]android[.](cameraextensions|printspooler)$'
adb shell pm list features | grep 'com[.]verizon[.]hardware[.]telephony'
```

Check first-run setup, HOME and TV Settings navigation, app installation,
Wi-Fi scans, Ethernet, controller input, HDMI audio and video after a cold boot.
Review the crash buffer and ANR directory before release.

## Rev 4 camera and thermal services

Keep the framework camera service running with zero camera providers. Stopping
it at boot makes Android retry its camera callbacks every second. Verify with
`adb shell dumpsys media.camera` and check the `CameraManagerGlobal` log.

The native build script adapts the known LG thermal engine in the local vendor
tree and saves its original under `OUT_DIR/openpod/thermal-engine.original`.
The helper accepts only the tested donor hash and keeps the board sensor
readings and thermal mitigation rules intact. The raw vendor executable must
stay outside version control. Check that the CPU and GPU board rules load and
that the once-per-minute monitor reports three temperatures. A separate
startup check for `battery/system_temp_level` remains.

## Kernel compatibility checks

The experimental `POD_BPF_TRACE=1` option enables BPF tracepoints in the
diagnostic kernel. Keep GPIO event tracing off to preserve the existing
Bluetooth power module's symbol versions. Rebuild modules with the kernel
and test the image in RAM before deployment. Confirm that Bluetooth starts
and check `/sys/fs/bpf` for the GPU and CPU time programs. Loading a program
does not establish that the corresponding hardware event exists.

The 4.4 arm64 tree lacks userspace probe support and the BPF object information
syscall. The Android uprobe statistics and object ID lookups still fail.
Check networking separately under `/sys/fs/bpf/netd_shared`.

The ext4 driver lacks fs-verity support and the Pod's data filesystem lacks
the verity feature. Android cannot apply fs-verity to runtime-permission
files. A RAM boot alone cannot enable a persistent filesystem feature.
Keep the framework integrity checks enabled.

## Rev 4 IPACM and HDMI-CEC

The Pod device tree disables IPA and RMNET IPA. Rev 4 omits IPACM and its
configuration, so init no longer starts it at post-fs-data and stops it at
boot completion. Verify the staging tree with the Rev 4 option.

```bash
python3 device/mersive/sp8096/scripts/check-rev3.py "$OUT" --rev4
```

Patch 0037 limits retries for CEC discovery polls and keeps negative polls
at debug level. The HAL still reports a NACK for an unoccupied address.
Check the TV in `dumpsys hdmi_control`, verify One Touch Play, and check
the kernel log for failed commands. Test again with an AVR connected.

## Rev 4 HDMI wake and Dolby passthrough

Use the complete kernel patch series and the native SP8096 Android build together.
The kernel patches 0032 through 0037 select the compressed HDMI topology, record
spinlock stacks before watchdog resets, preserve hot-plug detection during
display sleep, defer MDSS interrupt activation until the handler is ready, and
skip duplicate Dolby drains and flushes after a successful drain with no new data.

Run `device/mersive/sp8096/scripts/sync.sh` before the native build. It applies
the Dolby HAL patch after the HDMI PCM patch. The device tree supplies the
`hdmi_dolby` policy route for nonblocking compressed playback. The donor image
scripts use a separate HAL and policy. The hot-plug script defaults content
frame-rate matching to off only when the user has no saved preference.

Test after a cold boot with surround output set to Auto. Check HDMI wake and
reconnection, then play 48 kHz 5.1 AC-3 and E-AC-3 and verify the receiver
produces sound. Check pause, flush, resume and release. Confirm the encoded
HDMI route in `dumpsys media.audio_flinger` and check the kernel log for
`ADSP_ENOTREADY`, opcode 68558 and watchdog barks. Repeat with stereo PCM
and a sink that lacks Dolby support.

The Rev 3 hardware tests used a temporary kernel diagnostic and a locally
patched HAL binary. Validate the source-built Rev 4 HAL on hardware, including
stream restart, other sample rates, JOC and multichannel PCM. The office TV
tests covered 48 kHz 5.1 AC-3 and E-AC-3. Confirm the original TV and AVR
chain separately.

## Rev 4 hardware checks before release

Treat results from Rev 3 and temporary RAM kernels as component tests. Repeat
the following checks on the actual Rev 4 system image and matching kernel.

- Boot with Ethernet disconnected and a saved Wi-Fi network. Check association,
  DHCP, the default route and a LAN transfer on wlan0. Check that
  `iw dev wlan0 get power_save` reports off after the startup script exits.
  Reconnect Ethernet and confirm that both interfaces and USB ADB recover.
- Check first-run setup, launcher focus, UI scaling and the resolution picker.
  Switch HDMI modes, restore Automatic and verify audio after reconnecting the TV.
- Check HDMI sleep and wake with the TV present and absent. Confirm that CEC
  discovery, One Touch Play and AVR volume control work on the intended setup.
- Verify xow, Bluetooth HOGP reconnect and controller input. Test OpenPodSettings
  controls, including Private DNS, and restore the previous preferences.
- Play a sustained 4K hardware-decoded clip and verify HDR with a capable sink.
  Check stereo and multichannel PCM, Dolby Digital, Dolby Digital Plus and
  Atmos with the original TV and Bose receiver. Check for DSP errors after stop.
- Check for crashes, ANRs, watchdogs and service restarts during extended use.
  Confirm the camera service stays available and the thermal report keeps
  reporting board temperatures. Record boot time and launcher responsiveness.
