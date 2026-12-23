package org.openpod.settings;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

public class OpenPodSettingsActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView hwStatusView;
    private TextView hdmiStatusView;
    private TextView cecStatusView;
    private TextView dnsStatusView;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            updateAllStatuses();
            handler.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#111916"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(64, 48, 64, 48);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("OpenPod SP8096 Settings");
        title.setTextColor(Color.parseColor("#EDF3EE"));
        title.setTextSize(28f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("LineageOS 22.2 Native Android TV  |  D-Pad / Gamepad Ready");
        subtitle.setTextColor(Color.parseColor("#8FB39E"));
        subtitle.setTextSize(14f);
        subtitle.setPadding(0, 4, 0, 28);
        root.addView(subtitle);

        // 1. Hardware Monitor
        LinearLayout hwCard = addSectionCard(root, "Hardware Monitor (Live)");
        hwStatusView = addInfoText(hwCard);

        // 2. HDMI Output Mode
        LinearLayout hdmiCard = addSectionCard(root, "HDMI Output Mode");
        hdmiStatusView = addInfoText(hdmiCard);
        LinearLayout hdmiRow = addButtonRow(hdmiCard);
        addActionButton(hdmiRow, "Auto (>=50Hz)", v -> setHdmiMode("0", "Auto (>=50Hz)"));
        addActionButton(hdmiRow, "1080p 60Hz", v -> setHdmiMode("16", "1080p 60Hz"));
        addActionButton(hdmiRow, "4K 60Hz", v -> setHdmiMode("97", "2160p 60Hz"));
        addActionButton(hdmiRow, "4K 30Hz", v -> setHdmiMode("95", "2160p 30Hz"));
        addActionButton(hdmiRow, "720p 60Hz", v -> setHdmiMode("4", "720p 60Hz"));

        // 3. HDMI-CEC Controls
        LinearLayout cecCard = addSectionCard(root, "HDMI-CEC Controls");
        cecStatusView = addInfoText(cecCard);
        LinearLayout cecRow = addButtonRow(cecCard);
        addActionButton(cecRow, "Toggle CEC", v -> toggleGlobalInt("hdmi_control_enabled", 1, "HDMI-CEC"));
        addActionButton(cecRow, "Toggle Auto-Wake", v -> toggleGlobalInt("hdmi_control_auto_wakeup_enabled", 1, "CEC Auto-Wake"));
        addActionButton(cecRow, "Toggle Sleep Sync", v -> toggleGlobalInt("hdmi_control_auto_device_off_enabled", 1, "CEC Sleep Sync"));

        // 4. Private DNS / Ad-Blocking
        LinearLayout dnsCard = addSectionCard(root, "Private DNS & Ad-Block");
        dnsStatusView = addInfoText(dnsCard);
        LinearLayout dnsRow = addButtonRow(dnsCard);
        addActionButton(dnsRow, "Off (DHCP)", v -> setPrivateDns("off", ""));
        addActionButton(dnsRow, "AdGuard Ad-Block", v -> setPrivateDns("hostname", "dns.adguard-dns.com"));
        addActionButton(dnsRow, "Cloudflare 1.1.1.1", v -> setPrivateDns("hostname", "1dot1dot1dot1.cloudflare-dns.com"));
        addActionButton(dnsRow, "Quad9", v -> setPrivateDns("hostname", "dns.quad9.net"));

        // 5. Power & Recovery
        LinearLayout pwrCard = addSectionCard(root, "Power & Recovery");
        LinearLayout pwrRow = addButtonRow(pwrCard);
        addActionButton(pwrRow, "Reboot", v -> doReboot(null));
        addActionButton(pwrRow, "Reboot Recovery", v -> doReboot("recovery"));
        addActionButton(pwrRow, "Reboot Bootloader", v -> doReboot("bootloader"));

        setContentView(scroll);
        updateAllStatuses();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refreshTask);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshTask);
    }

    private LinearLayout addSectionCard(LinearLayout parent, String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(28, 22, 28, 22);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1A2621"));
        bg.setCornerRadius(14f);
        bg.setStroke(2, Color.parseColor("#2E443A"));
        card.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 20);
        card.setLayoutParams(lp);

        TextView h = new TextView(this);
        h.setText(heading);
        h.setTextColor(Color.parseColor("#A7D7BA"));
        h.setTextSize(17f);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, 0, 0, 10);
        card.addView(h);

        parent.addView(card);
        return card;
    }

    private TextView addInfoText(LinearLayout card) {
        TextView tv = new TextView(this);
        tv.setTextColor(Color.parseColor("#DCE6E0"));
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(0, 0, 0, 12);
        card.addView(tv);
        return tv;
    }

    private LinearLayout addButtonRow(LinearLayout card) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START);
        card.addView(row);
        return row;
    }

    private void addActionButton(LinearLayout row, String label, View.OnClickListener listener) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(14f);
        btn.setTextColor(Color.parseColor("#EDF3EE"));
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);
        btn.setPadding(24, 14, 24, 14);

        final GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#263830"));
        normal.setCornerRadius(10f);
        normal.setStroke(2, Color.parseColor("#3E5B4E"));

        final GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#3A6B54"));
        focused.setCornerRadius(10f);
        focused.setStroke(4, Color.parseColor("#9FE3BC"));

        btn.setBackground(normal);
        btn.setOnFocusChangeListener((v, hasFocus) -> v.setBackground(hasFocus ? focused : normal));
        btn.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 14, 0);
        btn.setLayoutParams(lp);
        row.addView(btn);
    }

    private void setHdmiMode(String code, String label) {
        try {
            SystemProperties.set("persist.vendor.openpod.hdmi_mode", code);
            Toast.makeText(this, "HDMI mode set to " + label, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
        updateAllStatuses();
    }

    private void toggleGlobalInt(String key, int defaultVal, String label) {
        int cur = Settings.Global.getInt(getContentResolver(), key, defaultVal);
        int next = (cur == 0) ? 1 : 0;
        Settings.Global.putInt(getContentResolver(), key, next);
        Toast.makeText(this, label + ": " + (next == 1 ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
        updateAllStatuses();
    }

    private void setPrivateDns(String mode, String host) {
        Settings.Global.putString(getContentResolver(), "private_dns_mode", mode);
        if (!host.isEmpty()) {
            Settings.Global.putString(getContentResolver(), "private_dns_specifier", host);
        }
        Toast.makeText(this, "Private DNS: " + (host.isEmpty() ? mode : host), Toast.LENGTH_SHORT).show();
        updateAllStatuses();
    }

    private void doReboot(String reason) {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            pm.reboot(reason);
        }
    }

    private void updateAllStatuses() {
        String cpu0 = readMhz("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq");
        String cpu2 = readMhz("/sys/devices/system/cpu/cpu2/cpufreq/scaling_cur_freq");
        String gpu = readGpuMhz();
        String temp = readBoardTemp();
        String mem = readMemInfo();
        String ip = readLanIps();
        String xow = new File("/vendor/bin/xow").exists() ? "installed" : "not installed";
        hwStatusView.setText(
                "CPU LITTLE/BIG: " + cpu0 + " / " + cpu2 + "   GPU: " + gpu + "   Board: " + temp + "\n" +
                "Memory: " + mem + "   IP: " + ip + "   Xbox Dongle (xow): " + xow
        );

        String hdmi = SystemProperties.get("persist.vendor.openpod.hdmi_mode", "0");
        hdmiStatusView.setText("Active override (persist.vendor.openpod.hdmi_mode): " + (hdmi.isEmpty() || "0".equals(hdmi) ? "Auto (>=50Hz)" : "EDID mode " + hdmi));

        int cec = Settings.Global.getInt(getContentResolver(), "hdmi_control_enabled", 1);
        int wake = Settings.Global.getInt(getContentResolver(), "hdmi_control_auto_wakeup_enabled", 1);
        int sleep = Settings.Global.getInt(getContentResolver(), "hdmi_control_auto_device_off_enabled", 1);
        cecStatusView.setText("CEC: " + onOff(cec) + "   Auto-Wake: " + onOff(wake) + "   Sleep Sync: " + onOff(sleep));

        String dnsMode = Settings.Global.getString(getContentResolver(), "private_dns_mode");
        String dnsHost = Settings.Global.getString(getContentResolver(), "private_dns_specifier");
        if (dnsMode == null) dnsMode = "opportunistic";
        dnsStatusView.setText("Mode: " + dnsMode + (dnsHost != null && !dnsHost.isEmpty() ? " (" + dnsHost + ")" : ""));
    }

    private String onOff(int v) {
        return v == 1 ? "ON" : "OFF";
    }

    private String readLine(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            return line != null ? line.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private String readMhz(String path) {
        String s = readLine(path);
        try {
            return (Long.parseLong(s) / 1000) + " MHz";
        } catch (Exception e) {
            return "n/a";
        }
    }

    private String readGpuMhz() {
        String s = readLine("/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq");
        try {
            return (Long.parseLong(s) / 1000000) + " MHz";
        } catch (Exception e) {
            return "n/a";
        }
    }

    private String readBoardTemp() {
        for (int i = 0; i < 30; i++) {
            String type = readLine("/sys/class/thermal/thermal_zone" + i + "/type");
            if ("quiet_therm".equals(type) || "tsens_tz_sensor0".equals(type)) {
                String raw = readLine("/sys/class/thermal/thermal_zone" + i + "/temp");
                try {
                    long val = Long.parseLong(raw);
                    if (val > 200) val = val / 10;
                    return val + " C (" + type + ")";
                } catch (Exception ignored) {
                }
            }
        }
        return "n/a";
    }

    private String readMemInfo() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return "n/a";
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long usedMb = (mi.totalMem - mi.availMem) / (1024 * 1024);
        long totalMb = mi.totalMem / (1024 * 1024);
        return usedMb + " / " + totalMb + " MB";
    }

    private String readLanIps() {
        StringBuilder sb = new StringBuilder();
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address) {
                        if (sb.length() > 0) sb.append(", ");
                        sb.append(nif.getName()).append("=").append(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return sb.length() > 0 ? sb.toString() : "offline";
    }
}
