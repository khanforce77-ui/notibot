package com.notibot.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class PaywallActivity extends Activity implements BillingManager.Listener {

    private BillingManager billing;
    private TextView statusTv;
    private Button dayBtn, weekBtn, monthBtn, moveBtn, manageBtn;
    private LinearLayout subCard;
    private TextView subText, titleTv, introTv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Ui u = new Ui(this, this::finish);
        titleTv = u.title("Choose a plan");
        introTv = u.text(u.root, "The first " + Entitlement.FREE_LIMIT + " notifications are free. Pick a "
                + "plan on this phone to keep them coming.", 16, Ui.GREY, 8);
        statusTv = u.bold(u.root, "", 16, Ui.INK, 14);

        subCard = u.card(14);
        subText = u.text(subCard, "", 16, Ui.INK, 0);
        moveBtn = u.primary(subCard, "Use it on this phone", 12, () -> {
            moveBtn.setText("Moving\u2026");
            billing.moveSubscriptionHere();
        });
        manageBtn = u.secondary(subCard, "Cancel or manage subscription", 10, this::manage);

        dayBtn = plan(u, "1 day", "Pay once. Does not renew.", Entitlement.DAY_PASS);
        weekBtn = plan(u, "Weekly", "Renews every week until you cancel.", Entitlement.SUB_WEEKLY);
        monthBtn = plan(u, "Monthly", "Renews every month until you cancel.", Entitlement.SUB_MONTHLY);

        u.text(u.root, "Google Play handles the payment. One subscription works on one "
                + "phone. You can cancel it here at any time.", 14, Ui.GREY, 18);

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
        if (!billing.buy(this, productId)) {
            Toast.makeText(this, "Google Play is not ready. Please try again in a moment.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Google Play's own page is where a subscription is cancelled. */
    private void manage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://play.google.com/store/account/subscriptions?package=" + getPackageName())));
        } catch (Exception e) {
            Toast.makeText(this, "Open the Play Store > Payments & subscriptions",
                    Toast.LENGTH_LONG).show();
        }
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

        boolean here = Entitlement.subActive(this), elsewhere = Entitlement.subElsewhere(this);
        subCard.setVisibility(here || elsewhere ? View.VISIBLE : View.GONE);
        subText.setText(here ? "Your subscription is on this phone. If you cancel, it keeps "
                + "working until the end of the time you paid for."
                : "Your subscription is in use on another phone. You can move it here, and it "
                + "will stop there.");
        moveBtn.setVisibility(elsewhere ? View.VISIBLE : View.GONE);
        moveBtn.setText("Use it on this phone");
        titleTv.setText(here ? "Your plan" : "Choose a plan");
        introTv.setVisibility(here ? View.GONE : View.VISIBLE);
        // Nobody should pay for a second plan by accident.
        show(dayBtn, !here);
        show(weekBtn, !here && !elsewhere);
        show(monthBtn, !here && !elsewhere);

        // prices
        setPrice(dayBtn, billing.priceOf(Entitlement.DAY_PASS));
        setPrice(weekBtn, billing.priceOf(Entitlement.SUB_WEEKLY));
        setPrice(monthBtn, billing.priceOf(Entitlement.SUB_MONTHLY));
    }

    private static void show(Button b, boolean on) {
        ((View) b.getParent()).setVisibility(on ? View.VISIBLE : View.GONE);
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
