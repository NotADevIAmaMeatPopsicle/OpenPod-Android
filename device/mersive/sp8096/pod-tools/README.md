# Optional `pod-xbox-remote` helper

Lightweight userspace daemon that maps a paired Xbox Bluetooth controller into an
Android TV D-pad remote + right-stick mouse cursor via `uinput`.

Kept decoupled from `device.mk` / `init.pod.wifi.rc` so it can be enabled or dropped
independently.

## Enable in a build

In `device/mersive/sp8096/device.mk`:

```makefile
PRODUCT_PACKAGES += \
    pod-xbox-remote
```

In `device/mersive/sp8096/rootdir/etc/init.pod.wifi.rc`:

```rc
service pod_xbox_remote /vendor/bin/pod-xbox-remote
    user root
    group root
    seclabel u:r:shell:s0
    disabled

on property:sys.boot_completed=1
    start pod_xbox_remote
```
