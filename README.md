<p align="center">
  <img src="docs/images/openpod-seed-pod.png" width="96" alt="OpenPod seed-pod icon">
</p>

# OpenPod Android

### Android 15 (LineageOS 22.2) TV port for the Mersive Solstice Pod Gen3 (`SP8096`)

> **Looking for the full SP8096 guide?** Hardware teardown, OpenPod Linux (Mainline 6.12), 5-Pod clustering, OpenPod Conference, and OpenPod Patcher walkthroughs live at **[OpenPod Hub](https://notadeviamameatpopsicle.github.io/OpenPod-Hub/)**.

Surplus **Mersive Solstice Pod Gen3 (`SP8096`)** boxes ship with a locked Android 7.1.1 build on Linux 3.18 around a Qualcomm Snapdragon 820 (`APQ8096`), 4 GB RAM, 16 GB eMMC, dual HDMI outputs, Gigabit PoE+, dual USB 3.0, and QCA6174A Wi-Fi/Bluetooth.

This repository holds the complete source-buildable **LineageOS 22.2 Native Android TV** device tree (`device/mersive/sp8096/`), reproducible kernel patches (`0001`-`0037` on Linux `4.4.302-podmin+`), `OpenPodSettings` TV app, native `android.hardware.tv.cec@1.0-service.sp8096` HAL, init/thermal/power configs, and donor build scripts for running cold self-booting **Android 15 TV (LineageOS 22.2)** on physical hardware. Native 4K@60 Hz `HDMI 1` (primary Display 0 with EDID resolution picker and HDR10 EDID), `HDMI 2` (`ADV7533`), native `HDMI-CEC`, Dolby Digital / Digital Plus (`AC-3` / `E-AC-3`) HDMI passthrough, 5 GHz `ath10k_pci` Wi-Fi, Bluetooth A2DP + BLE Xbox controller auto-reconnect (`hogp_reconnection=ENABLED`), optional Xbox Wireless Adapter (`xow`), Gigabit Ethernet, 3.5 mm stereo audio, and full CPU/GPU clock scaling are verified on TV hardware; kernel/CLI `TC358840` front HDMI-IN capture works in RAM-boot tests while Android app UI integration remains pending.

<p>
  <a href="https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Android/actions/workflows/ci.yml"><img src="https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Android/actions/workflows/ci.yml/badge.svg" alt="CI" height="18"></a>
  <img src="https://img.shields.io/badge/SoC-APQ8096-2274c7?style=flat" alt="SoC" height="18">
  <img src="https://img.shields.io/badge/Android-15_(LOS_22.2_Rev_4)-2ea44f?style=flat" alt="Android 15 Rev 4" height="18">
  <a href="https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Android/releases/tag/v0.2.0"><img src="https://img.shields.io/badge/Release-v0.2.0-orange?style=flat" alt="Release v0.2.0" height="18"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0_%2F_GPL--2.0-blue?style=flat" alt="License" height="18"></a>
</p>

**[OpenPod Hub](https://notadeviamameatpopsicle.github.io/OpenPod-Hub/)** · **[Current status](#current-status)** · **[v0.2.0 Tuning](#v020-performance--thermal-tuning)** · **[Bring-up highlights](#bring-up-highlights)** · **[Build & flash](#build--flash)** · **[Repository layout](#repository-layout)** · **[Changelog](CHANGELOG.md)**

| Projectivy Launcher (4K@60 Hz) | Android 15 (LineageOS 22.2) |
| :---: | :---: |
| ![Projectivy Launcher running on SP8096 Android 15 TV](docs/images/ui-home-apps.jpg) | ![Android 15 Settings screen on SP8096](docs/images/ui-android15-version.png) |

---

## Current status

| Subsystem | Hardware / Driver | Status | Notes |
| --- | --- | --- | --- |
| **Boot & OS** | `APQ8096`, 4 GB RAM, 16 GB eMMC | Working | Cold self-boot into source-built LineageOS 22.2 Native Android TV (`lineage_sp8096`, Rev 4) on Linux `4.4.302-podmin+` (~73 s clean boot) |
| **GPU & 4K Decode** | Adreno 530 + Qualcomm Venus | Working | `315-624 MHz` Adreno + smooth 4K60 VP9 / 4K HEVC / 1080p H.264 hardware decode (software AV1 decoders disabled by default) |
| **HDMI 1 (4K Out)** | Native `9a0000.qcom,hdmi_tx` (`GPIO 127`) | Working | Primary Display 0 (`4096x2160@60` & `3840x2160@60`), TvSettings resolution picker, OpenPodSettings mode switching, HDR10 EDID (`0029`), HPD sleep retention (`0034`), MDSS `IRQ_NOAUTOEN` (`0035`) |
| **HDMI 2 (1080p Out)** | DSI0 -> `ADV7533` bridge + `SEC_MI2S_RX` audio | Working | `1920x1080@60` with clean HDMI audio |
| **HDMI Audio & Dolby** | Compressed HDMI offload + EDID multichannel PCM | Working | Stereo/multichannel PCM plus Dolby Digital (`AC-3`) and Dolby Digital Plus (`E-AC-3`) passthrough (`0032`, `0036`, `0002-hal-hdmi-dolby-direct.patch`) |
| **Wi-Fi (2.4 / 5 GHz)** | QCA6174A hw3.2 (upstream `ath10k_pci`) | Working | 5 GHz 802.11ac with Tx bitrate reporting (`0031`); `pod-wifi-start.sh` waits for IPv4 DHCP before setting `power_save off` |
| **Bluetooth & Controllers** | `QCNFA324` (`bluetooth-power.ko` + QTI HAL) | Working | A2DP audio + BLE Xbox Elite 2 / Series X\|S auto-reconnect (`hogp_reconnection=ENABLED`) + optional USB Xbox Wireless Adapter (`xow` Linux 4.4 patch) |
| **Ethernet & USB 3.0** | Atheros `atl1c` + `6a00000.dwc3` | Working | 1000 Mbps Full Duplex with factory MAC from `/persist/eth.txt` + ADB over Ethernet/Wi-Fi (`:5555`) |
| **3.5 mm Audio Jack** | `WCD9335` (`J6 AUDIO`, `SLIMBUS_6_RX`) | Working | Verified left + right stereo output (`RX2`/`RX3` mixer path) |
| **HDMI-CEC** | `qcom,hdmi_tx` CEC (`0021`, `0037`) + native HIDL HAL | Working | Native `android.hardware.tv.cec@1.0-service.sp8096` (One-Touch Play, standby, AVR volume, quiet discovery polls) |
| **HDMI Input** | Toshiba `TC358840` (`msm_camera_v2` + `QUAT_MI2S_TX`) | Verified (RAM boot) | Live 1920x1080 UYVY video + 48 kHz stereo audio verified; Android UI app pending ([notes](docs/AUDIO-AND-HDMI-IN.md)) |

---

## v0.2.0 Performance & Thermal Tuning

In `v0.2.0`, phone-oriented thermal rules that held the SoC at `1190 / 1478 MHz` and pinned Adreno 530 at `133 MHz` were replaced with SP8096 `quiet_therm` board guards (`system/etc/thermal-engine-8996.conf`), unlocked governor/bus scaling (`system/bin/init.power.sh`), idle cleanup (`system/init/init.pod.wifi.rc`, gated `pod-hdmi-hotplug.sh`), and `0.5x` UI animation defaults:

| Metric | Before Tuning | After `v0.2.0` Tuning |
| --- | --- | --- |
| **Clean cold reboot** | `131.09 s` | `98.01 s` (`-33.08 s`) |
| **CPU & Adreno GPU clocks** | Capped `1190 / 1478 MHz`, GPU stuck `133 MHz` | `307.2-1593.6 MHz` LITTLE, `307.2-2150.4 MHz` BIG, `214-624 MHz` GPU |
| **eMMC 64 MiB sequential I/O** | `33 MB/s` write, `201 MB/s` uncached read, `587 MB/s` cached | `40 MB/s` write (+21%), `241 MB/s` uncached (+20%), `744 MB/s` cached (+27%) |
| **Projectivy UI jank (`gfxinfo`)** | `42.99%` (`p90` `113 ms`) | `5.06%` (`p90` `30 ms`) |
| **Stress tests (stock heatsink)** | Baseline | 60 s 4-core CPU SHA-256 (`77.1 °C` / `170.8 °F` peak SoC) & 30 s UI stress (`83.9 °C` / `183.0 °F` peak SoC), `0` crashes |

---

## Bring-up highlights

1. **Staying under the `32 MB` (`0x2000000`) `aboot` wall:** Trimming unused phone drivers from `msm_defconfig` keeps uncompressed kernel + DTB below Little Kernel's `0x2000000` ceiling, verified automatically by `kernel/scripts/check-image-layout.py`.
2. **Pairing LineageOS 22.2 donors:** Official LineageOS 22.2 for **LG G5 (`h850`)** supplies the Android 15 system/GPU/Venus base, paired with **Xiaomi Mi 5 (`gemini`)** QTI Wi-Fi/Bluetooth HALs for `QCA6174A`.
3. **Unlocking 4K@60 HDMI 1 (`GPIO 127`):** Driving TLMM `GPIO 127` high on boot and enabling Display 2 afterward locks `HDMI 1` cleanly onto 4K@60 Hz (`594 MHz` pixel clock).
4. **Upstream `ath10k_pci` + 1-line `ce.c` fix:** Replacing `qcacld-3.0` with `ath10k_pci`, fixing a NULL `vaddr_rri_on_ddr` dereference (`0017`), closing an MSI race/ASPM issue (`0018`), and adding a tiny `wlan.ko` parameter shim brought 5 GHz Wi-Fi online alongside Bluetooth A2DP.
5. **Native `HDMI-CEC`:** Removing `#define BLOCK_CEC` in `mdss_hdmi_tx.c` (`0021`) enabled `fb1/cec`, paired with `pod-cec-daemon` on logical address `8`.

---

## Build & flash

> **Source-only repository:** No proprietary vendor blobs, ROM images, or APKs are redistributed here. Follow `docs/BUILD.md` to assemble the three images from official upstream LineageOS 22.2 donor builds.

1. **Build the Android 15 images:** Follow [`docs/BUILD.md`](docs/BUILD.md) on Ubuntu 24.04 / WSL2 to generate `pod44-los22-boot-signed.img`, `pod44-los22-recovery-signed.img`, and `pod-los22-system.simg`.
2. **Open the case & back up stock partitions:** Follow the **[OpenPod Hub Teardown & Safety Guide](https://notadeviamameatpopsicle.github.io/OpenPod-Hub/safety.html)** (and [`docs/SAFETY.md`](docs/SAFETY.md)) to save `boot`, `recovery`, `persist`, `modem`, and `bt_firmware`, then hold internal `VOL-` (`S3`) on power-up to enter Fastboot.
3. **Flash & provision:** Use **[OpenPod Patcher v0.2.2](https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Patcher/releases/latest)** (recommended cross-platform GUI with Easy Mode TV defaults and 34-app upstream picker including OpenPod Conference) or [`installer/flash-new-pod.ps1`](installer/README.md) on Windows PowerShell. Both leave `persist`, `modem`, and `bt_firmware` untouched.

---

## Repository layout

- `device/mersive/sp8096/`: Source-buildable LineageOS 22.2 Native Android TV target (`lineage_sp8096`), `OpenPodSettings` TV app, native `android.hardware.tv.cec@1.0-service.sp8096` HAL, audio/display/TvSettings patches, `sync.sh`, `extract-files.sh`, `build-sp8096.sh`, `check-rev3.py`, and `patch-thermal-telemetry.py`
- `kernel/`: `0001`-`0037` Linux `4.4.302` kernel patches, SP8096 device tree (`apq8096-v3-sbc-pod.dts`), `wlan.ko` / `bluetooth-power.ko` shims, `pack-pod-boot.py`, `pack-los22-boot.sh`, and `pack-los22-recovery.sh`
- `system/`: `thermal-engine-8996.conf`, `init.power.sh`, `init.pod.wifi.rc`, `pod-hdmi-hotplug.sh`, `pod-cec-daemon`, `xow` Linux 4.4 patch, Xbox TV keylayouts, and `patch-los22-pod-hals.sh`
- `installer/`: Resumable PowerShell batch installer (`flash-new-pod.ps1`) and [installer notes](installer/README.md)
- `tools/hdmi-in/`: Kernel/CLI `TC358840` capture & audio routing tools
- `docs/`: [`BUILD.md`](docs/BUILD.md), [`ARCHITECTURE.md`](docs/ARCHITECTURE.md), [`SOFTWARE.md`](docs/SOFTWARE.md), [`AUDIO-AND-HDMI-IN.md`](docs/AUDIO-AND-HDMI-IN.md), [`SAFETY.md`](docs/SAFETY.md), and [`LINUX.md`](docs/LINUX.md)
- [`CHANGELOG.md`](CHANGELOG.md) & [`NOTICE.md`](NOTICE.md)

---

## Related projects & credits

- **[OpenPod Hub](https://notadeviamameatpopsicle.github.io/OpenPod-Hub/)**: Central guide covering SP8096 hardware internals, Android 15 TV, Mainline Linux 6.12, OpenPod Conference, OpenPod Patcher, and teardown/recovery
- **[OpenPod Patcher](https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Patcher)**: Cross-platform Rust GUI flasher, upgrader, app picker, and SHA-256 backup/restore utility
- **[OpenPod Linux](https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Linux)**: Mainline Linux `6.12.22` LTS kernel/DTS port, `TC358840` 1080p60 + `QUAT_MI2S` HDMI-IN capture, and 5-Pod cluster documentation
- **[OpenPod Conference (`v1.0.0`)](https://github.com/NotADevIAmaMeatPopsicle/OpenPod-Conference/releases/tag/v1.0.0)**: Self-contained Android TV wireless screen sharing, scan-and-join QR, Touchless Markup, digital signage, room calendar, and Home Assistant MQTT APK (`io.openpod.tv`)

Credit to [erikb-lab/solstice-pod-gen3-androidtv](https://github.com/erikb-lab/solstice-pod-gen3-androidtv) for the initial Solstice Pod Gen3 Android TV lead and bring-up work.

<sub>Mersive and Solstice are trademarks of Mersive Technologies. This is an independent open-source project unaffiliated with Mersive Technologies. See [NOTICE.md](NOTICE.md) for licensing and image attributions.</sub>
