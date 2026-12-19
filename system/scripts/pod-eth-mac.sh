#!/system/bin/sh
# Provision factory Ethernet MAC from Mersive /persist/eth.txt on SP8096
# Runs read-only against persist so multi-Pod LANs never collide on AR8151 (atl1c).

IFACE="eth0"

read_factory_mac() {
    for path in /persist/eth.txt /mnt/vendor/persist/eth.txt; do
        if [ -r "$path" ]; then
            tr -d ' \t\r\n' < "$path" 2>/dev/null | tr 'A-F' 'a-f'
            return 0
        fi
    done

    # Fallback: temporarily mount persist strictly read-only if not yet mounted
    PERSIST_DEV="/dev/block/bootdevice/by-name/persist"
    if [ ! -b "$PERSIST_DEV" ]; then
        return 1
    fi
    TMP_MNT="/dev/pod_persist_ro"
    mkdir -p "$TMP_MNT" 2>/dev/null || return 1
    if mount -t ext4 -o ro,noload "$PERSIST_DEV" "$TMP_MNT" 2>/dev/null; then
        if [ -r "$TMP_MNT/eth.txt" ]; then
            tr -d ' \t\r\n' < "$TMP_MNT/eth.txt" 2>/dev/null | tr 'A-F' 'a-f'
        fi
        umount "$TMP_MNT" 2>/dev/null || true
    fi
    rmdir "$TMP_MNT" 2>/dev/null || true
}

RAW_MAC="$(read_factory_mac)"
[ -n "$RAW_MAC" ] || exit 0

# Accept either xx:xx:xx:xx:xx:xx or bare 12-hex xxxxxxxxxxxx
case "$RAW_MAC" in
    [0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f])
        RAW_MAC="$(echo "$RAW_MAC" | sed 's/\(..\)\(..\)\(..\)\(..\)\(..\)\(..\)/\1:\2:\3:\4:\5:\6/')"
        ;;
esac

# Validate unicast non-zero non-broadcast MAC (first octet LSB must be 0)
case "$RAW_MAC" in
    00:00:00:00:00:00|ff:ff:ff:ff:ff:ff) exit 0 ;;
    [0-9a-f][02468ace]:[0-9a-f][0-9a-f]:[0-9a-f][0-9a-f]:[0-9a-f][0-9a-f]:[0-9a-f][0-9a-f]:[0-9a-f][0-9a-f]) ;;
    *) exit 0 ;;
esac

# Wait briefly for atl1c (eth0) to register
TRIES=0
while [ ! -e "/sys/class/net/$IFACE/address" ] && [ "$TRIES" -lt 20 ]; do
    sleep 0.2
    TRIES=$((TRIES + 1))
done
[ -e "/sys/class/net/$IFACE/address" ] || exit 0

CUR_MAC="$(tr 'A-F' 'a-f' < "/sys/class/net/$IFACE/address" 2>/dev/null)"
[ "$CUR_MAC" = "$RAW_MAC" ] && exit 0

# Bring interface down briefly to apply factory MAC, then restore link state
WAS_UP=0
if [ "$(cat "/sys/class/net/$IFACE/flags" 2>/dev/null)" != "" ]; then
    ip link show dev "$IFACE" 2>/dev/null | grep -q '<[^>]*UP[^>]*>' && WAS_UP=1
fi

ip link set dev "$IFACE" down 2>/dev/null || true
if ip link set dev "$IFACE" address "$RAW_MAC" 2>/dev/null; then
    log -t pod-eth-mac "Applied factory Ethernet MAC from persist/eth.txt"
else
    log -t pod-eth-mac "Failed to apply factory Ethernet MAC to $IFACE"
fi
if [ "$WAS_UP" -eq 1 ]; then
    ip link set dev "$IFACE" up 2>/dev/null || true
fi
