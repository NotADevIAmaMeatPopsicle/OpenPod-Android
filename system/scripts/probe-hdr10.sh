#!/system/bin/sh
# Read-only HDR10 hardware capability probe for SP8096 HDMI 1 (fb1)
# Run on a Pod connected to an HDR10-capable 4K TV or AVR.

FB="/sys/class/graphics/fb1"
echo "=== SP8096 fb1 HDR10 Hardware Probe ==="
echo "connected:           $(cat "$FB/connected" 2>/dev/null || echo n/a)"
echo "vendor_name:         $(cat "$FB/vendor_name" 2>/dev/null || echo n/a)"
echo "product_description: $(cat "$FB/product_description" 2>/dev/null || echo n/a)"
echo "pa:                  $(cat "$FB/pa" 2>/dev/null || echo n/a)"
echo "edid_modes:          $(cat "$FB/edid_modes" 2>/dev/null || echo n/a)"

echo ""
echo "=== HDR sysfs nodes on fb1 ==="
ls -la "$FB"/*hdr* 2>/dev/null || echo "(no *hdr* sysfs nodes under $FB)"
for f in hdr_data hdr_stream; do
    if [ -e "$FB/$f" ]; then
        echo "--- $FB/$f ---"
        cat "$FB/$f" 2>&1
        echo ""
    fi
done

echo ""
echo "=== Android DisplayManager HDR & Color Modes ==="
dumpsys display 2>/dev/null | grep -iE 'DisplayDeviceInfo|supportedHdrTypes|mSupportedColorModes|mActiveColorMode|hdrCapabilities' | head -n 40

echo ""
echo "=== Kernel HDMI/HDR dmesg ==="
dmesg 2>/dev/null | grep -iE 'hdr|hdmi_tx|edid|bt2020' | tail -n 30
