package com.notibot.app;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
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

        Ui u = new Ui(this, this::finish);
        u.title("Keep your notifications coming");
        u.text(u.root, "The first " + Entitlement.FREE_LIMIT + " notifications are free. Pick a "
                + "plan on the phone that sends.", 16, Ui.GREY, 8);
        statusTv = u.bold(u.root, "", 16, Ui.INK, 14);

        dayBtn = plan(u, "1 day", "Pay once. Does not renew.", Entitlement.DAY_PASS);
        weekBtn = plan(u, "Weekly", "Renews every week until you cancel.", Entitlement.SUB_WEEKLY);
        monthBtn = plan(u, "Monthly", "Renews every month until you cancel.", Entitlement.SUB_MONTHLY);

        u.text(u.root, "Google Play handles the payment. You can cancel a subscription at any "
                + "time in the Play Store.", 14, Ui.GREY, 18);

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
            statusTv.setText("Subscription active");
            statusTv.setTextColor(Ui.GREEN);
        } else if (Entitlement.dayPassActive(this)) {
            String until = new SimpleDateFormat("d MMM, HH:mm", Locale.ENGLISH)
                    .format(new Date(Entitlement.dayPassExpiry(this)));
            statusTv.setText("Day pass active until " + until);
            statusTv.setTextColor(Ui.GREEN);
        } else {
            int left = Entitlement.remainingFree(this);
            statusTv.setText(left > 0
                    ? left + " of " + Entitlement.FREE_LIMIT + " free notifications left"
                    : "Free limit reached");
            statusTv.setTextColor(left > 0 ? Ui.GREY : Ui.AMBER);
        }

        // prices
        setPrice(dayBtn, billing.priceOf(Entitlement.DAY_PASS));
        setPrice(weekBtn, billing.priceOf(Entitlement.SUB_WEEKLY));
        setPrice(monthBtn, billing.priceOf(Entitlement.SUB_MONTHLY));
    }

    private void setPrice(Button b, String price) {
        b.setText(price == null || price.isEmpty() ? "Choose" : price);
    }

    private Button plan(Ui u, String name, String detail, String productId) {
        LinearLayout c = u.card(14);
        u.bold(c, name, 18, Ui.INK, 0);
        u.text(c, detail, 15, Ui.GREY, 2);
        return u.primary(c, "Choose", 12, () -> buy(productId));
    }
}
