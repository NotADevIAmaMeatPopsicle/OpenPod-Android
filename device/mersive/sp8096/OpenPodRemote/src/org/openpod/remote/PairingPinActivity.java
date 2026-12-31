package org.openpod.remote;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Full-screen dimmed overlay with a wide, high-contrast TV card displaying the
 * 6-character hex PIN for Android TV Remote Protocol v2 pairing.
 */
public class PairingPinActivity extends Activity {
    static final String EXTRA_CLIENT_NAME = "client_name";
    static final String EXTRA_PIN = "pin";

    private static WeakReference<PairingPinActivity> activeInstance = new WeakReference<>(null);
    private static Runnable cancelListener;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeoutTask = this::finishAndCancel;

    static void setCancelListener(Runnable listener) {
        cancelListener = listener;
    }

    static void dismissActive() {
        PairingPinActivity act = activeInstance.get();
        if (act != null && !act.isFinishing()) {
            act.finish();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = new WeakReference<>(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String clientName = getIntent().getStringExtra(EXTRA_CLIENT_NAME);
        if (clientName == null || clientName.isEmpty()) clientName = "Remote Client";
        String pin = getIntent().getStringExtra(EXTRA_PIN);
        if (pin == null) pin = "------";

        StringBuilder spaced = new StringBuilder();
        for (int i = 0; i < pin.length(); i++) {
            if (i > 0) spaced.append(' ');
            spaced.append(pin.charAt(i));
        }

        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(Color.argb(185, 8, 12, 10));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(44), dp(32), dp(44), dp(28));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#18221D"));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(2), Color.parseColor("#4F8A6B"));
        card.setBackground(bg);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        cardLp.setMargins(dp(32), dp(24), dp(32), dp(24));
        card.setMinimumWidth(dp(440));
        backdrop.addView(card, cardLp);

        TextView title = new TextView(this);
        title.setText("Pair Android TV Remote");
        title.setTextColor(Color.parseColor("#EDF3EE"));
        title.setTextSize(26f);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText("Enter this code on \"" + clientName + "\"");
        desc.setTextColor(Color.parseColor("#A7D7BA"));
        desc.setTextSize(17f);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, dp(10), 0, dp(20));
        card.addView(desc);

        TextView pinView = new TextView(this);
        pinView.setText(spaced.toString());
        pinView.setTextColor(Color.parseColor("#FFFFFF"));
        pinView.setTextSize(42f);
        pinView.setSingleLine(true);
        pinView.setGravity(Gravity.CENTER);
        pinView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pinView.setPadding(dp(32), dp(14), dp(32), dp(14));
        GradientDrawable pinBg = new GradientDrawable();
        pinBg.setColor(Color.parseColor("#0D1411"));
        pinBg.setCornerRadius(dp(10));
        pinBg.setStroke(dp(2), Color.parseColor("#3E5B4E"));
        pinView.setBackground(pinBg);
        card.addView(pinView);

        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setAllCaps(false);
        cancel.setTextColor(Color.parseColor("#EDF3EE"));
        cancel.setTextSize(16f);
        cancel.setPadding(dp(32), dp(10), dp(32), dp(10));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(Color.parseColor("#2A3B33"));
        btnBg.setCornerRadius(dp(8));
        btnBg.setStroke(dp(1), Color.parseColor("#4F8A6B"));
        cancel.setBackground(btnBg);
        cancel.setOnClickListener(v -> finishAndCancel());
        cancel.requestFocus();
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.setMargins(0, dp(22), 0, 0);
        card.addView(cancel, btnLp);

        setContentView(backdrop);
        handler.postDelayed(timeoutTask, 90_000);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(timeoutTask);
        if (activeInstance.get() == this) {
            activeInstance.clear();
        }
        super.onDestroy();
    }

    private void finishAndCancel() {
        Runnable r = cancelListener;
        cancelListener = null;
        if (r != null) r.run();
        finish();
    }
}
