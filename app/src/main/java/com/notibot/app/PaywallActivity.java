package com.notibot.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class PaywallActivity extends Activity implements BillingManager.Listener {

    private BillingManager billing;
    private TextView statusTv;
    private Button dayBtn, weekBtn, monthBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = dp(18);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView h = new TextView(this);
        h.setText("NotiBot Premium");
        h.setTextColor(Color.parseColor("#2AABEE"));
        h.setTextSize(26);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(h);

        TextView sub = new TextView(this);
        sub.setText("You get 10 notifications free. After that, pick a plan to keep forwarding.");
        sub.setTextSize(14);
        sub.setPadding(0, dp(6), 0, dp(10));
        root.addView(sub);

        statusTv = new TextView(this);
        statusTv.setTextSize(14);
        statusTv.setTypeface(Typeface.DEFAULT_BOLD);
        statusTv.setPadding(0, 0, 0, dp(12));
        root.addView(statusTv);

        dayBtn = planButton(root, "1-Day Pass", "Unlock for 24 hours", v -> buy(Entitlement.DAY_PASS));
        weekBtn = planButton(root, "Weekly", "Auto-renews every week", v -> buy(Entitlement.SUB_WEEKLY));
        monthBtn = planButton(root, "Monthly", "Auto-renews every month", v -> buy(Entitlement.SUB_MONTHLY));

        TextView note = new TextView(this);
        note.setText("Prices and billing are handled securely by Google Play. "
                + "Subscriptions can be cancelled anytime in the Play Store.");
        note.setTextSize(12);
        note.setTextColor(0xFF9A9A9A);
        note.setPadding(0, dp(16), 0, 0);
        root.addView(note);

        setContentView(scroll);

        billing = new BillingManager(this, this);
        billing.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (billing != null) billing.refreshPurchases();
        updateUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (billing != null) billing.stop();
    }

    private void buy(String productId) {
        if (billing != null) billing.buy(this, productId);
    }

    @Override
    public void onBillingChanged() {
        runOnUiThread(this::updateUi);
    }

    private void updateUi() {
        // status
        if (Entitlement.subActive(this)) {
            statusTv.setText("\u2705 Subscription active");
            statusTv.setTextColor(0xFF4CAF50);
        } else if (Entitlement.dayPassActive(this)) {
            String until = new SimpleDateFormat("d MMM, HH:mm", Locale.ENGLISH)
                    .format(new Date(Entitlement.dayPassExpiry(this)));
            statusTv.setText("\u2705 Day pass active until " + until);
            statusTv.setTextColor(0xFF4CAF50);
        } else {
            int left = Entitlement.remainingFree(this);
            statusTv.setText(left > 0
                    ? "Free notifications left: " + left + " / " + Entitlement.FREE_LIMIT
                    : "\u26A0 Free limit reached \u2014 choose a plan below");
            statusTv.setTextColor(left > 0 ? 0xFFCCCCCC : 0xFFFFB300);
        }

        // prices
        setPrice(dayBtn, "1-Day Pass", billing.priceOf(Entitlement.DAY_PASS));
        setPrice(weekBtn, "Weekly", billing.priceOf(Entitlement.SUB_WEEKLY));
        setPrice(monthBtn, "Monthly", billing.priceOf(Entitlement.SUB_MONTHLY));
    }

    private void setPrice(Button b, String name, String price) {
        b.setText(price == null || price.isEmpty() ? name : (name + "  \u2014  " + price));
    }

    private Button planButton(LinearLayout root, String title, String desc, View.OnClickListener click) {
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(0xFF9A9A9A);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(14);
        d.setLayoutParams(dlp);
        root.addView(d);

        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2AABEE);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        b.setTextColor(Color.WHITE);
        b.setOnClickListener(click);
        root.addView(b);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
