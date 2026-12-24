#!/system/bin/sh
# Keep the bootstrap off init's main thread. A single long inline command
# exceeds the kernel log line limit and obscures individual failures.
if [ -x /vendor/bin/xow ]; then
    start pod_xow
fi
sleep 2
/system/bin/dumpsys battery set present 0
/system/bin/dumpsys battery set ac 1
/system/bin/dumpsys battery set status 5
/system/bin/dumpsys battery set level 100
/system/bin/dumpsys deviceidle disable
/system/bin/settings put secure tv_user_setup_complete 1
/system/bin/settings put global device_provisioned 1
/system/bin/settings put secure advanced_reboot 1

for module in ccm mac80211 ath ath10k_core; do
    insmod "/vendor/lib/modules/$module.ko"
done
insmod /vendor/lib/modules/ath10k_pci.ko irq_mode=2 reset_mode=1
insmod /vendor/lib/modules/wlan.ko
chown wifi:wifi /sys/module/wlan/parameters/fwpath
chmod 0666 /sys/module/wlan/parameters/fwpath
sleep 3
/system/bin/svc wifi enable

# Android can re-enable power saving while joining a saved network. Wait
# for DHCP before tuning the radio, with a bounded wait for offline Pods.
remaining=40
while [ "$remaining" -gt 0 ]; do
    if /system/bin/ip -4 addr show wlan0 2>/dev/null | /system/bin/grep -q 'inet '; then
        break
    fi
    sleep 1
    remaining=$((remaining - 1))
done
if [ -d /sys/class/net/wlan0 ]; then
    /system/bin/iw dev wlan0 set power_save off
fi
