#!/usr/bin/env bash
# Shallow LineageOS 22.2 sync + LG h850 local manifest + SP8096 audio/display patches.
set -euo pipefail

SRC_DIR="${SRC_DIR:-$PWD}"
REPO_ROOT="${REPO_ROOT:-$(cd "$(dirname "$0")/../../../.." && pwd)}"
JOBS="${JOBS:-16}"
DEVICE_DIR="$REPO_ROOT/device/mersive/sp8096"

cd "$SRC_DIR"
[ -d .repo ] || repo init -u https://github.com/LineageOS/android.git -b lineage-22.2 --git-lfs --depth=1 --no-clone-bundle
mkdir -p .repo/local_manifests
cp "$DEVICE_DIR/pod-h850.xml" .repo/local_manifests/pod-h850.xml
repo sync -c -j"$JOBS" --no-tags --no-clone-bundle --optimized-fetch --prune --fail-fast ||     repo sync -c -j"$(( JOBS > 8 ? 8 : JOBS ))" --no-tags --no-clone-bundle --optimized-fetch

if [ ! -e device/mersive/sp8096 ]; then
    echo "Link or copy $DEVICE_DIR into $SRC_DIR/device/mersive/sp8096 before building."
fi

apply_once() {
    local repo_dir="$1" patch_file="$2"
    if git -C "$repo_dir" apply --reverse --check "$patch_file" >/dev/null 2>&1; then
        echo "Already applied: $patch_file"
    else
        git -C "$repo_dir" apply "$patch_file"
        echo "Applied: $patch_file"
    fi
}

apply_once hardware/qcom-caf/msm8996/audio     "$DEVICE_DIR/patches/0001-hal-hdmi-edid-driven-multichannel-mixer-output.patch"
apply_once hardware/qcom-caf/msm8996/audio     "$DEVICE_DIR/patches/0002-hal-hdmi-dolby-direct.patch"
apply_once hardware/qcom-caf/msm8996/display     "$DEVICE_DIR/patches/0001-sdm-hdmi-prefer-modes-at-50Hz-or-more.patch"
apply_once hardware/qcom-caf/msm8996/display     "$DEVICE_DIR/patches/0002-sdm-hdmi-primary-when-connected.patch"
apply_once packages/apps/TvSettings              "$DEVICE_DIR/patches/0001-tvsettings-show-resolution-without-boot-display-mode.patch"
apply_once packages/apps/TvSettings              "$DEVICE_DIR/patches/0002-tvsettings-add-skip-button-in-oobe-bt-pairing.patch"

# Enable Android 15 Bluetooth HOGP auto-reconnect flag in bp1a
mkdir -p "$SRC_DIR/build/release/aconfig/bp1a/com.android.bluetooth.flags"
cp "$DEVICE_DIR/configs/aconfig/hogp_reconnection_flag_values.textproto" \
    "$SRC_DIR/build/release/aconfig/bp1a/com.android.bluetooth.flags/hogp_reconnection_flag_values.textproto"

echo "SYNC_DONE $(date -Is)"
