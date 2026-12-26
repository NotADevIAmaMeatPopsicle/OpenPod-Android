# Changelog

All notable changes to **OpenPod Android** (`SP8096` / Mersive Solstice Pod Gen3) are documented in this file.

## [Unreleased]

### Fixed
- **AVR HDMI Audio/HPD Recovery & CEC/Overlay Polish (`kernel/patches/0038`, `device/mersive/sp8096/`, PR #17, credit `@birwin88`):**
  - Added `0038-mdss-hdmi-rearm-hpd-and-audio-when-panel-kept-on.patch` and updated `0002-sdm-hdmi-primary-when-connected.patch` to keep primary HDMI alive on HPD disconnect for CEC while re-arming `HPD_CONNECT_POLARITY` and re-sending HDMI audio notifications across AVR input switches.
  - Set `config_cecPowerStateChangeOnActiveSourceLostNone_default=true` (avoiding unwanted standby on AVR/TV input bounces while keeping explicit TV `<Standby>`) and fixed `config_defaultPinnerServiceFiles` to pin `TvSystemUI.apk`.
  - Guarded dead binder callbacks in `HdmiCec.cpp`, checked `fb1/hpd` on switch transitions, and removed the duplicate `AUDIO_FORMAT_E_AC3_JOC` macro in `0002-hal-hdmi-dolby-direct.patch`.
- **Bluetooth Air-Mouse / Keyboard Remote QWERTY Support (`device/mersive/sp8096/configs/Vendor_1d5a_Product_c081.kl`, PR #19, credit `@birwin88`):**
  - Overrode LineageOS ATV's 19-key partial `Vendor_1d5a_Product_c081.kl` with a full QWERTY keylayout so Bluetooth air-mouse/keyboard remotes (VID `1d5a`, PID `c081`, e.g. iPazzPort X6B-B) retain full keyboard input.

### Added
- **Visible OOBE Bluetooth Pairing Skip Option (`device/mersive/sp8096/patches/0002-tvsettings-add-skip-button-in-oobe-bt-pairing.patch`, `scripts/sync.sh`, PR #18, credit `@birwin88`):**
  - Added a visible, focusable **Skip** option to `TvSettings` `AddAccessoryActivity` when launched during OOBE (`no_input_mode=true`) so users without a Bluetooth accessory can skip cleanly without waiting for the 90 s timeout.

### Changed
- **Fast Quiet Boot Default with `POD_VERBOSE_BOOT=1` Opt-In (`kernel/scripts/build-minimal-diagnostic.sh`, `pack-los22-boot.sh`, `pack-los22-recovery.sh`, `docs/BUILD.md`, PR #20, credit `@birwin88`):**
  - Defaulted kernel cmdline to `quiet` (removing `earlycon` and `ignore_loglevel` serial console throttling) and disabled `CONFIG_IOMMU_IO_PGTABLE_FAST_SELFTEST` (~3.65 s selftest), cutting measured SP8096 cold boot from `72.2 s` to `51.3 s` (`-20.9 s`) while keeping UART warnings/panics, `pstore`/`ramoops`, `log_buf_len=4M`, and byte-identical `Module.symvers`.
  - Added `POD_VERBOSE_BOOT=1` opt-in (and `POD_EXTRA_CMDLINE` override in packing scripts) to restore verbose serial bring-up logging on demand.

## [Rev 4] - 2026-12-25

Hardware-verified source-built **LineageOS 22.2 Native Android TV** (`lineage_sp8096-bp1a-userdebug`) on Linux `4.4.302-podmin+` (`0001`-`0037`): `73.19 s` clean eMMC boot, `0` crashes/ANRs, `0` HDMI-CEC discovery error spam, automatic Wi-Fi `power_save off` after DHCP, 4K60 VP9 hardware decode (`OMX.qcom.video.decoder.vp9`), and full streaming/gaming app validation.

### Fixed
- Enforce GZIP ramdisk magic (`1f8b`) in `kernel/scripts/pack-pod-boot.py` so XZ-compressed LineageOS 22.2 `$OUT/ramdisk.img` files cannot be packed accidentally for the Linux 4.4 kernel, and preserve LF line endings for `device/mersive/sp8096/**` in `.gitattributes`.
- Keep HDMI hot-plug detection armed during display sleep and defer MDSS IRQ activation until initialization completes. Preserve spinlock stack traces before a watchdog reset.
- Route Dolby Digital and Dolby Digital Plus through nonblocking HDMI offload. Validate the encoded rate against sink capabilities, select the compressed DSP topology and avoid duplicate drain and stop flushes.
- Default content frame-rate matching to off on first use to prevent HDMI audio stalls during mode changes. Preserve explicit user settings.

- Keep the framework camera service running on the camera-free Pod. Skip the two battery reads in the periodic thermal report for the verified LG donor build.
- Shorten HDMI-CEC discovery retries and avoid duplicate error messages for unoccupied addresses. Distinguish a busy bus from a negative acknowledgment in the HAL.
- Omit IPACM and its boot-time shutdown on hardware with IPA and RMNET IPA disabled.
- Run native startup from a shell script and wait for IPv4 assignment before turning off Wi-Fi power saving. Bound the wait for offline Pods.

### Added
- Add Rev 4 staging checks for stale IPACM files, camera shutdown, the native HDMI-CEC service and the Dolby policy route.
- Add optional BPF tracing for diagnostic builds with GPIO tracing disabled to retain Bluetooth module compatibility.
- **Native OpenPod Settings TV App & Android TV First-Boot Polish (`device/mersive/sp8096/`):**
  - Added privileged `OpenPodSettings` Android TV app (`device/mersive/sp8096/OpenPodSettings/`, with Android 15 `privapp-permissions-openpod.xml` allowlist) featuring a live hardware monitor (Kryo CPU/Adreno 530 clocks, board temperature, RAM, LAN IPs, `xow` status), one-click HDMI mode override (`persist.vendor.openpod.hdmi_mode`), granular HDMI-CEC toggles, Private DNS presets (AdGuard, Cloudflare, Quad9), and TV Power/Recovery/Bootloader actions.
  - Set default Android TV scaling to `ro.sf.lcd_density=213` (`tvdpi`, keeping `atv_base.mk`'s native `ro.config.media_vol_default=20` 100% TV volume) in `device/mersive/sp8096/device.mk`.
  - Added first-boot defaults for `tv_user_setup_complete=1`, `device_provisioned=1`, and `advanced_reboot=1` in `device/mersive/sp8096/rootdir/etc/init.pod.wifi.rc` so clean flashes skip the forced Bluetooth remote wizard and enable Home + Advanced Restart immediately (verified live on SP8096 hardware).
  - Added `device/mersive/sp8096/configs/aconfig/hogp_reconnection_flag_values.textproto` and updated `device/mersive/sp8096/scripts/sync.sh` to apply all 4 SP8096 patches and enable `com.android.bluetooth.flags.hogp_reconnection=ENABLED` automatically.
- **Xbox Wireless Adapter (`045e:02fe`) `xow` Linux 4.4 Patch (`system/xow/`, `system/init/init.pod.wifi.rc`, `device/mersive/sp8096/rootdir/etc/init.pod.wifi.rc`):**
  - Added `system/xow/0001-sp8096-linux44-uinput.patch` and build instructions (`system/xow/README.md`) for running `medusalix/xow` on SP8096's Linux 4.4 kernel (`uinput_user_dev` compatibility replacing Linux 4.5+ `UI_ABS_SETUP`, keeping the MT7612U firmware's original channel table intact).
  - Wired optional `service pod_xow /vendor/bin/xow` auto-start into both `init.pod.wifi.rc` files when `/vendor/bin/xow` is present.
- **Low-Latency Streaming Boot Tuning & Xbox Elite 2 Keylayouts (`system/init/init.pod.wifi.rc`, `device/mersive/sp8096/`):**
  - Persisted `tcp_low_latency=1`, `vendor.vidc.debug.turbo=1`, and `iw dev wlan0 set power_save off` on boot for low-jitter cloud/local game streaming.
  - Added Xbox Elite Series 2 USB keylayout (`Vendor_045e_Product_0b00.kl`) and synced into `device/mersive/sp8096/configs/` + `device.mk`.
  - Documented Android 15 Bluetooth HOGP auto-reconnect AConfig build flags (`hogp_reconnection`, `le_enc_on_reconnection`) in `device/mersive/sp8096/device.mk`.
- **HDMI Primary Display 0, TvSettings Resolution Picker, CEC RX Fix, AC Tuning & `ath10k` Tx Bitrate (`device/mersive/sp8096/`, `kernel/patches/0030`-`0031`, PRs #12-#16, credit `@birwin88`):**
  - PR #12: Fixed `HdmiCec.cpp` cold-boot enable, `0x00` RX operand preservation, and full `rd_msg` page drain so TV remote navigation works alongside AVR volume.
  - PR #13: Exposed active HDMI as `Display 0` (`0002-sdm-hdmi-primary-when-connected.patch`) and enabled the native `TvSettings` EDID resolution picker (`0001-tvsettings-show-resolution-without-boot-display-mode.patch`).
  - PR #14: Disabled unused cellular daemons and tuned `init.power.sh` / `vendor.prop` for wall/PoE+ AC power.
  - PR #15: Added `0030-ath10k-clamp-napi-poll-budget.patch` and `0031-ath10k-report-tx-bitrate-via-wmi-peer-stats.patch` for live Wi-Fi Tx bitrate reporting.
  - PR #16: Enabled HDMI audio passthrough, wired framework overlays + SEPolicy (`hal_graphics_composer_default.te`, `init_power.te`), and disabled auto-suspend.
- **Working LineageOS 22.2 Native Android TV Device Tree (`device/mersive/sp8096/`, PRs #9, #10, #11, credit `@birwin88`):** Full source-buildable `lineage_sp8096` Android TV target including eMMC `fstab.qcom` + `/bt_firmware` mount, `rootdir`, `sepolicy`, VINTF `manifest.xml`, audio/media/thermal/Wi-Fi configs, `msm8996-common` generator scripts, `pod-h850.xml` local manifest, `sync.sh`, `extract-files.sh`, `build-sp8096.sh`, and optional `pod-tools/pod-xbox-remote`.
- **ART Background Dexopt AC/Battery Fix (`system/init/init.pod.wifi.rc`, PR #5, credit `@birwin88`):** Report `ac=1`, `status=5` (full), and `level=100` right after `dumpsys battery set present 0` so Android's JobScheduler enables ART `bg-dexopt` ahead-of-time compilation automatically.
- **EDID-Driven Multichannel HDMI PCM Audio HAL Patch (`device/mersive/sp8096/patches/0001-hal-hdmi-edid-driven-multichannel-mixer-output.patch`, `system/scripts/patch-los22-pod-hals.sh`, PR #6, credit `@birwin88`):** Caps HDMI multichannel PCM mixer output to the sink's EDID channel count at 48 kHz and registers a dynamic `hdmi_multichannel` mixPort.
- **HDMI >=50 Hz Auto Mode & Persistent Mode Override (`device/mersive/sp8096/patches/0001-sdm-hdmi-prefer-modes-at-50Hz-or-more.patch`, `system/init/init.pod.wifi.rc`, PR #8, credit `@birwin88`):** Prefers `>= 50 Hz` EDID modes in `DisplayHDMI::GetBestConfig()` (preventing HDMI 1.4 AVRs from defaulting to 4K@24 Hz) and adds `persist.vendor.openpod.hdmi_mode` override support with runtime hot-plug refresh.
- **Phase 0 Source-Build Fixes (`device/mersive/sp8096/BoardConfig.mk`, `vendor.prop`, PR #7, credit `@birwin88`):** Moved `bluetooth.device.default_name=OpenPod SP8096` into `vendor.prop` (avoiding GNU Make whitespace splitting) and added `TARGET_KERNEL_CONFIG` for inline kernel UAPI headers.
- **Factory Ethernet MAC Provisioning (`system/scripts/pod-eth-mac.sh`, `system/init/init.pod.wifi.rc`, `system/scripts/patch-los22-pod-hals.sh`):** Read-only first-boot script that reads and validates each Pod's factory Ethernet MAC from `/persist/eth.txt` and applies it to `eth0` (`atl1c`) before DHCP runs, preventing MAC collisions on multi-Pod LANs (verified live after cold reboot).
- **ADB over Ethernet Toggle (`system/init/init.pod.wifi.rc`):** Tied `service.adb.tcp.port=5555` directly to the USB-debugging toggle (`persist.sys.usb.config`) so ADB over Ethernet works automatically without Wi-Fi (verified live after cold reboot).
- **5.1/7.1 PCM & Bitstream HDMI Audio (`system/scripts/patch-los22-pod-hals.sh`):** Added `hdmi_passthrough` (`AUDIO_OUTPUT_FLAG_DIRECT|AUDIO_OUTPUT_FLAG_IEC958_NONAUDIO`) and explicit 5.1/7.1 PCM, `AC3`, `E-AC3`, `E-AC3-JOC`, `DTS`, `DTS-HD`, `DOLBY_TRUEHD`, and `IEC61937` profiles to `audio_policy_configuration.xml` while preserving 2-ch stereo fallback (fixes `HDMI` showing `Profiles (0)`; verified live in `dumpsys media.audio_policy`).
- **Xbox Bluetooth TV Keylayouts (`system/keylayout/Vendor_045e_Product_*.kl`):** Added Xbox Series X|S (`0b13`), Xbox One S (`02e0`), Xbox Elite Series 1 (`02e3`), and Xbox Elite Series 2 (`0b05`, `0b22`) TV keylayouts mapping the Xbox Guide button to `HOME` while preserving standard gamepad controls.
- **HDR10 EDID Kernel Patch & Live Verification (`kernel/patches/0029-mdss-hdmi-edid-enable-hdr10.patch`, `system/scripts/probe-hdr10.sh`):** Removed LG's `#define LGE_TEMP_PATCH_FOR_4K_OUT_FORMAT_TO_RGB` in `mdss_hdmi_edid.c` that compiled out `HDR_STATIC_METADATA_DATA_BLOCK`, `COLORIMETRY_DATA_BLOCK` (BT.2020), and `Y420` EDID parsing. Verified live on cold-booted hardware (`fb1/hdr_data = 1, 13, 1, 0, 0, 0`, `is_hdr_enabled = 1`, and clean 96-byte `mdp_hdr_stream_ctrl` InfoFrame writes to `fb1/hdr_stream`).
- **Phase 0 Native Android TV Device Tree & Native CEC HAL (`device/mersive/sp8096/`):** Added LineageOS 22.2 Android TV product target (`atv_base.mk`, `common_full_tv.mk`, `BoardConfig.mk` with `TARGET_USES_COLOR_METADATA := true` and `AUDIO_FEATURE_ENABLED_HDMI_PASSTHROUGH := true`, `TvSettings` surround/CEC/BT-setup overlay, `UI_MODE_TYPE_TELEVISION = 4`, `ro.adb.secure=1`), plus a native `android.hardware.tv.cec@1.0-service.sp8096` C++ HIDL HAL backed directly by `/sys/devices/virtual/graphics/fb1/cec/*`.

### Changed
- **Android TV Leanback Permissions & OpenPod Branding (`system/scripts/patch-los22-pod-hals.sh`):** Baked `/system/etc/permissions/android.software.leanback.xml` (`android.software.leanback` + `android.hardware.type.television`) so unified streaming apps render 10-foot TV UI, and updated `bluetooth.device.default_name` to `OpenPod SP8096`.
- **HDMI-CEC Standby, Wake & OpenPod OSD (`system/cec/pod-cec-daemon.c`):** Added TV `Standby` (`0x36` -> `KEY_SLEEP`), `Set Stream Path`/`Routing Change` wake (`KEY_WAKEUP` + `Image View On`), real On/Standby power-status reporting (`0x8F`), CEC power keys (`0x6C`/`0x6D`), and `"OpenPod"` OSD branding (verified running on `fb1/cec` after cold reboot).
- **Unified OpenPod suite branding:** Renamed repository branding to **OpenPod Android** and updated cross-project links across docs to **OpenPod Hub**, **OpenPod Linux**, **OpenPod Conference**, and **OpenPod Patcher**.

### Fixed
- **Android TV Home Button & Xbox Elite 2 Bluetooth Keylayouts (`installer/flash-new-pod.ps1`, `system/keylayout/`, `device/mersive/sp8096/configs/`):**
  - Set `settings put secure tv_user_setup_complete 1` during provisioning so Android TV `PhoneWindowManager` stops blocking `KEYCODE_HOME` with `Not going home because user setup is in progress`.
  - Removed duplicate `key 0xac` (decimal `172`) entry in `Vendor_045e_Product_0b22.kl` and `Vendor_045e_Product_0b05.kl` that caused `KeyLayoutMap` to reject the file and fall back to `Generic.kl`, and added `key 102 HOME` (`KEY_HOME`).
- **Automatic Hardware Video Codec Negotiation (`system/scripts/patch-los22-pod-hals.sh`):** Disabled Android 15's CPU software AV1 decoders (`c2.android.av1-dav1d.decoder` and `c2.android.av1.decoder` via `update="true" enabled="false"` in `media_codecs_google_c2_video.xml`) so streaming apps like SmartTube and Plex automatically select Qualcomm Venus hardware H.264/HEVC/VP9 decode instead of stuttering on software AV1.
- **Full-Scale Default HDMI Media Volume (`system/scripts/patch-los22-pod-hals.sh`, `installer/flash-new-pod.ps1`):** Set `ro.config.media_vol_default=15` in vendor `build.prop` and `cmd media_session volume --stream 3 --set 15` during provisioning so fresh TV installs output full-scale `0 dB` HDMI audio instead of the phone donor's `5/15` (`-33 dB`) default.
- **No-RIL / Cellular Silence (`system/scripts/patch-los22-pod-hals.sh`):** Added `ro.radio.noril=yes` and removed the 3 donor cellular telephony permission XMLs (`gsm`, `cdma`, `verizon`), eliminating `com.android.phone` ANRs and `IRadio`/`IFactory` binder storms on boot.
- **Zero-Spam HDMI Hot-Plug Polling (`system/scripts/pod-hdmi-hotplug.sh`):** Poll `/sys/class/switch/hdmi/state` before falling back to `/sys/class/graphics/fb1/connected`, eliminating repeated `hdmi_tx_sysfs_rda_connected` `dmesg` spam.

## [v0.2.0] - 2026-12-08

### Added
- **Boot & Recovery Packing Scripts in Tree:**
  - Added `kernel/scripts/pack-pod-boot.py` (adapted from `erikb-lab/solstice-pod-gen3-androidtv`) and updated `kernel/scripts/pack-los22-boot.sh` to invoke it directly inside the repo.
  - Added `kernel/scripts/pack-los22-recovery.sh` to patch LineageOS 22.2 `h850` recovery ramdisks for `SP8096` eMMC (`7464900.sdhci`) and USB (`7600000.dwc3`) and produce verified `pod44-los22-recovery-signed.img` images.
- **Thermal & Power Performance Profile (hardware-verified on physical SP8096 hardware):**
  - Added `system/etc/thermal-engine-8996.conf`, disabling 12 smartphone skin/battery/eMMC/camera/LCD mitigation rules (`SKIN_MSM_THERM_*`, `SKIN_EMMC_THERM_*`, `EMMC_THERM_*`, `AFFINITY_MONITOR`) that previously capped LITTLE at `1190.4 MHz`, BIG at `1478.4 MHz`, and Adreno 530 GPU at `133 MHz`, replacing them with `quiet_therm` board guards (`68 °C` CPU / `65–74 °C` GPU) and `250 ms` `SS-CPUS-ALL` / `SS-GPU` / `SS-POPMEM` loops (`75 °C` set point / `65 °C` clear).
  - Added `system/bin/init.power.sh` unlocking full Kryo clocks (`307.2–1593.6 MHz` LITTLE, `307.2–2150.4 MHz` BIG) with cool-idle / fast-burst `interactive` parameters (`max_freq_hysteresis=0`, `go_hispeed_load=85`, `input_boost_ms=80`), Adreno 530 `214–624 MHz` (`msm-adreno-tz`, `thermal_pwrlevel=0`), DDR bus DCVS, and eMMC `noop` scheduler with `512 KB` read-ahead (`+20%` uncached / `+27%` cached sequential read).
  - Verified on physical `SP8096` hardware: clean reboot reduced from `131.09 s` to `98.01 s` (`-33.08 s`), Projectivy UI jank dropped from `42.99%` to `5.06%` (`p90` `113 ms -> 30 ms`), cold app launches improved `12–23%` (`Settings`, `SmartTube`, `Plex`), with full 60 s 4-core SHA-256 and 30 s UI composition stress tests completing with `0` crashes and `0` hash errors.
- **Boot & Idle Overhead Reduction (`system/init/init.pod.wifi.rc`, `system/scripts/pod-hdmi-hotplug.sh`, `installer/flash-new-pod.ps1`):**
  - Unbind phantom `soc:qcom,bcl` battery current limiter on boot, reset stale boot-time `cpu_min_freq` floors on `sys.boot_completed=1`, disable runtime UART `ignore_loglevel`, and stop unused cellular/modem/sensor daemons (`qcrild*`, `loc_launcher`, `vendor.cnd`, `dpmQmiMgr`, `dpmd`, `vendor.sensor-sh`).
  - Gate `pod-hdmi-hotplug.sh` behind `/sys/class/graphics/fb1/connected` so HDMI hot-plug polling uses `0%` CPU when HDMI 1 is disconnected.
  - Set `0.5x` UI animation scales and disable `sound_effects_enabled` during TV provisioning.

### Fixed
- **Kernel Patch Cleanliness (`0018`, `0019`, `0020`):** Regenerated patches `0018-ath10k-pci-msi-race-no-aspm-nops.patch`, `0019-btpower-extldo-and-btfm-slim-guard.patch`, and `0020-cfg80211-band-compat-macros.patch` directly against `LineageOS/android_kernel_lge_msm8996` (`9448843df28073c841f8bc80bc296e43a98818ed`) so all `0001`–`0028` patches apply cleanly with `git apply`.
- **System Image Patcher Sync (`system/scripts/patch-los22-pod-hals.sh`):** Fixed `firmware-4.bin` -> `firmware-5.bin` (with `firmware-6.bin` -> `firmware-5.bin` fallback), included `wlan.ko`, replaced the stale inline `init.pod.wifi.rc` heredoc with `system/init/init.pod.wifi.rc`, disabled crash-looping `vendor.sensor-sh` and `loc_launcher`, and added installation of `thermal-engine-8996.conf`, `init.power.sh`, `pod-hdmi-hotplug.sh`, and `pod-cec-daemon`.
- **Documentation & Status Updates:** Updated `docs/BUILD.md`, `docs/SOFTWARE.md`, `docs/software.html`, `README.md`, and `installer/README.md` with exact tested kernel revision, `0003`–`0012` patch-numbering clarification, actual boot times (`~98 s` tuned), H.264/HEVC vs. AV1 hardware-decode guidance, and the Linux 4.4 `ath10k` `cmd wifi status` Tx link-speed reporting note.

---

## [2026-12-02 – 2026-12-03] HDMI-IN Verification, Audio Fix & Site Refresh

### Added
- Hardware-verified `TC358840` front HDMI-IN capture (`1920x1080` UYVY video via `msm_camera_v2` + `48 kHz` stereo audio via `QUAT_MI2S_TX`) on RAM-booted Android 15 (`0022`–`0028` patches and `tools/hdmi-in/`).
- `ADV7533` manual CTS 48 kHz I2S HDMI 2 audio patch (`0026`) and `Secondary MI2S Playback` DPCM backend fix (`0001`).
- 5-Pod Mainline Linux 6.12 cluster showcase (`docs/cluster.html`), DCO CI workflow, and links to [Solstice-Pod-Linux](https://github.com/NotADevIAmaMeatPopsicle/Solstice-Pod-Linux) and [OpenPod](https://github.com/NotADevIAmaMeatPopsicle/OpenPod).

### Changed
- Renamed project branding to **Solstice Pod Android** and updated status tables across `README.md`, `docs/SOFTWARE.md`, `docs/index.html`, and `docs/software.html`.

---

## [linux-v0.1.1] – 2026-11-28

### Added
- Prebuilt Mainline Linux `6.12.22` LTS images (Debian 12 XFCE4 Desktop & Headless Docker CE + Compose v2 Server) with `SHA256SUMS.txt` and Pod Patcher `v0.2.1` support.
- Hardware-verified Adreno 530 (`Mesa freedreno FD530`), Dual HDMI, TV HDMI audio, Venus 4K decode, Wi-Fi, Bluetooth 4.2, Gigabit Ethernet, and Docker Engine (`iptables-legacy`).

---

## [linux-v0.1.0] – 2026-11-27

### Added
- Initial prebuilt Mainline Linux `6.12.22` LTS release images and documentation (`docs/LINUX.md`) alongside Pod Patcher `v0.2.0` Linux Apps & Docker Stack Picker.

---

## [v0.1.0] – 2026-11-26

### Added
- **Initial Android 15 TV (LineageOS 22.2 on Linux `4.4.302-podmin+`) port for SP8096:**
  - Cold self-booting kernel + DTB staying under the `0x2000000` (`32 MB`) `aboot` layout ceiling (`check-image-layout.py` & `verify-packed-diagnostic.py`).
  - Native 4K@60 Hz `HDMI 1` (`TLMM GPIO 127`) with automatic hot-plug / input-switch recovery (`pod-hdmi-hotplug.sh`) and `1080p60` `HDMI 2` (`ADV7533`).
  - Upstream `ath10k_pci` 5 GHz Wi-Fi (`0017`, `0018`, `wlan.ko` shim) + QCA6174A Bluetooth A2DP (`bluetooth-power.ko`, `gemini` QTI HALs), Gigabit Ethernet (`atl1c`), USB 3.0, and 3.5 mm stereo audio (`WCD9335` / `SLIMBUS_6_RX`).
  - Native HDMI-CEC TV remote control (`0021-mdss-hdmi-tx-enable-cec.patch` + `pod-cec-daemon` on logical address `8` with `Set Stream Path` / `Routing Change` handling) and `msm_watchdog_v2`.
  - Projectivy Launcher TV setup (landscape lock, hidden battery icon & status bar, 12 phone/Mersive apps disabled) and resumable batch PowerShell installer (`installer/flash-new-pod.ps1`).
  - Standalone cross-platform GUI flasher spun out to [Pod-Patcher](https://github.com/NotADevIAmaMeatPopsicle/Pod-Patcher) (`v0.1.0` / `v0.1.1`).
  - Teardown walkthrough, `VOL-` (`S3`) fastboot guide, GitHub Pages site (`docs/index.html`, `docs/software.html`), and App Compatibility table.
