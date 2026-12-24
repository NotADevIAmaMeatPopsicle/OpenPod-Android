#!/usr/bin/env bash
# Build OpenPod SP8096 LineageOS 22.2 system image + boot ramdisk.
# Note: $OUT/boot.img carries the headers-only LG kernel; pack the final signed
# SP8096 boot image with kernel/scripts/pack-pod-boot.py using the OpenPod 4.4.302
# kernel + DTB and $OUT/ramdisk.img.
#
# ADB requires RSA key auth by default. For local headless bring-up only, pass:
#   WITH_ADB_INSECURE=true ./build-sp8096.sh
set -eo pipefail

SRC_DIR="${SRC_DIR:-$PWD}"
LUNCH_TARGET="${LUNCH_TARGET:-lineage_sp8096-bp1a-userdebug}"
JOBS="${JOBS:-$(nproc)}"
CCACHE_DIR="${CCACHE_DIR:-}"

cd "$SRC_DIR"
if [ -n "$CCACHE_DIR" ]; then
    export USE_CCACHE=1
    export CCACHE_DIR
    export CCACHE_EXEC="${CCACHE_EXEC:-$(command -v ccache)}"
    ccache -M "${CCACHE_SIZE:-50G}" >/dev/null
fi

# Prepare a Pod-only copy of the known LG thermal engine in the local build
# tree. Keep an untouched donor copy under OUT_DIR for regeneration.
thermal=vendor/lge/msm8996-common/proprietary/vendor/bin/thermal-engine
if [ -f "$thermal" ]; then
    python3 device/mersive/sp8096/tools/patch-thermal-telemetry.py \
        --prepare-build "$thermal" "${OUT_DIR:-out}/openpod/thermal-engine.original"
fi

source build/envsetup.sh >/dev/null
lunch "$LUNCH_TARGET" >/dev/null
echo "== START $(date -Is) target=$LUNCH_TARGET jobs=$JOBS"
m -j"$JOBS" bootimage systemimage
echo "== END $(date -Is)"
ls -la "$OUT/system.img" "$OUT/ramdisk.img" 2>/dev/null || true
