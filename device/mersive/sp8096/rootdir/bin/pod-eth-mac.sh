#!/system/bin/sh
# Program factory Ethernet MAC from /persist/eth.txt onto eth0 (AR8151 / atl1c).
[ -r /persist/eth.txt ] || exit 0
[ -d /sys/class/net/eth0 ] || exit 0

MAC=$(/system/bin/toybox tr -d " \t\r\n" < /persist/eth.txt)
case "$MAC" in
    [0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f])
        ;;
    *)
        exit 0
        ;;
esac

case "$MAC" in
    00:00:00:00:00:00|ff:ff:ff:ff:ff:ff|FF:FF:FF:FF:FF:FF)
        exit 0
        ;;
esac

/system/bin/ip link set dev eth0 down 2>/dev/null || /system/bin/ifconfig eth0 down 2>/dev/null || true
/system/bin/ip link set dev eth0 address "$MAC" 2>/dev/null || /system/bin/ifconfig eth0 hw ether "$MAC" 2>/dev/null || true
exit 0
