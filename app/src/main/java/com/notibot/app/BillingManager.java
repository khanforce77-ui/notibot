package com.notibot.app;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.ConsumeParams;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Google Play Billing wrapper.
 * Products (create these in Play Console with the SAME IDs):
 *   - day_pass : one-time product (consumable) -> unlocks 24 hours
 *   - weekly   : subscription
 *   - monthly  : subscription
 */
public class BillingManager implements PurchasesUpdatedListener {

    public interface Listener {
        void onBillingChanged();
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    private final Context appCtx;
    private final Listener listener;
    private BillingClient client;
    private final Map<String, ProductDetails> products = new HashMap<>();

    public BillingManager(Context ctx, Listener listener) {
        this.appCtx = ctx.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        client = BillingClient.newBuilder(appCtx)
                .setListener(this)
                .enablePendingPurchases(
                        PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .build();
        client.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(@NonNull BillingResult result) {
                if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    queryProducts();
                    refreshPurchases();
                }
            }

            @Override
            public void onBillingServiceDisconnected() { /* will retry on next start() */ }
        });
    }

    /**
     * Asks Google Play again now and then, also when the app is never opened, so an ended
     * subscription stops and one bought on another phone with the same account starts.
     */
    static void refreshIfOld(Context c) {
        boolean locked = Entitlement.isLocked(c);
        if (!locked && !Entitlement.subActive(c)) return;
        if (!Entitlement.checkDue(c, 60 * 60 * 1000L)) return;
        Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() -> {
            BillingManager b = new BillingManager(app, null);
            b.start();
            new Handler(Looper.getMainLooper()).postDelayed(b::stop, 30_000);
        });
    }

    public void stop() {
        if (client != null) {
            try { client.endConnection(); } catch (Exception ignored) { }
            client = null;
        }
    }

    public String priceOf(String productId) {
        ProductDetails pd = products.get(productId);
        if (pd == null) return "";
        try {
            if (Entitlement.DAY_PASS.equals(productId)) {
                ProductDetails.OneTimePurchaseOfferDetails o = pd.getOneTimePurchaseOfferDetails();
                return o == null ? "" : o.getFormattedPrice();
            } else {
                List<ProductDetails.SubscriptionOfferDetails> offers = pd.getSubscriptionOfferDetails();
                if (offers == null || offers.isEmpty()) return "";
                List<ProductDetails.PricingPhase> phases =
                        offers.get(0).getPricingPhases().getPricingPhaseList();
                return phases.isEmpty() ? "" : phases.get(0).getFormattedPrice();
            }
        } catch (Exception e) {
            return "";
        }
    }

    private void queryProducts() {
        List<QueryProductDetailsParams.Product> list = new ArrayList<>();
        list.add(QueryProductDetailsParams.Product.newBuilder()
                .setProductId(Entitlement.DAY_PASS)
                .setProductType(BillingClient.ProductType.INAPP).build());
        QueryProductDetailsParams inapp = QueryProductDetailsParams.newBuilder()
                .setProductList(list).build();
        client.queryProductDetailsAsync(inapp, (res, result) -> {
            for (ProductDetails pd : result.getProductDetailsList()) products.put(pd.getProductId(), pd);
            notifyUi();
        });

        List<QueryProductDetailsParams.Product> subs = new ArrayList<>();
        subs.add(QueryProductDetailsParams.Product.newBuilder()
                .setProductId(Entitlement.SUB_WEEKLY)
                .setProductType(BillingClient.ProductType.SUBS).build());
        subs.add(QueryProductDetailsParams.Product.newBuilder()
                .setProductId(Entitlement.SUB_MONTHLY)
                .setProductType(BillingClient.ProductType.SUBS).build());
        QueryProductDetailsParams subParams = QueryProductDetailsParams.newBuilder()
                .setProductList(subs).build();
        client.queryProductDetailsAsync(subParams, (res, result) -> {
            for (ProductDetails pd : result.getProductDetailsList()) products.put(pd.getProductId(), pd);
            notifyUi();
        });
    }

    /** Returns false if Google Play is not ready yet. */
    public boolean buy(Activity activity, String productId) {
        if (client == null) return false;
        ProductDetails pd = products.get(productId);
        if (pd == null) return false;

        BillingFlowParams.ProductDetailsParams.Builder pb =
                BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd);

        if (!Entitlement.DAY_PASS.equals(productId)) {
            List<ProductDetails.SubscriptionOfferDetails> offers = pd.getSubscriptionOfferDetails();
            if (offers == null || offers.isEmpty()) return false;
            pb.setOfferToken(offers.get(0).getOfferToken());
        }

        List<BillingFlowParams.ProductDetailsParams> params = new ArrayList<>();
        params.add(pb.build());
        BillingFlowParams flow = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(params).build();
        return client.launchBillingFlow(activity, flow).getResponseCode()
                == BillingClient.BillingResponseCode.OK;
    }

    @Override
    public void onPurchasesUpdated(@NonNull BillingResult result, List<Purchase> purchases) {
        if (result.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (Purchase p : purchases) handlePurchase(p);
        }
    }

    private void handlePurchase(Purchase p) {
        if (p.getPurchaseState() != Purchase.PurchaseState.PURCHASED) return;

        boolean isDayPass = p.getProducts().contains(Entitlement.DAY_PASS);

        BillingClient client = this.client;
        if (isDayPass) {
            Entitlement.grantDayPass(appCtx, p.getPurchaseToken());
            // consume so it can be bought again next day; if this fails,
            // refreshPurchases() finds the purchase again and retries
            if (client == null) return;
            ConsumeParams cp = ConsumeParams.newBuilder()
                    .setPurchaseToken(p.getPurchaseToken()).build();
            client.consumeAsync(cp, (r, token) -> { });
        } else {
            // Just bought here, so it belongs to this phone.
            Entitlement.setSubActive(appCtx, true);
            applySubscriptions(Collections.singletonList(p.getPurchaseToken()), true);
            if (client != null && !p.isAcknowledged()) {
                AcknowledgePurchaseParams ap = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(p.getPurchaseToken()).build();
                client.acknowledgePurchase(ap, r -> { });
            }
        }
        notifyUi();
    }

    /**
     * Re-check purchases with Google Play: active subscriptions, and day passes that
     * were paid for but never unlocked (for example the app closed during the purchase).
     */
    public void refreshPurchases() { refreshPurchases(false); }

    /** Takes the subscription over from the phone that uses it now. */
    void moveSubscriptionHere() { refreshPurchases(true); }

    private void refreshPurchases(boolean move) {
        BillingClient client = this.client;
        if (client == null || !client.isReady()) return;
        client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                (res, purchases) -> {
                    if (res.getResponseCode() != BillingClient.BillingResponseCode.OK) return;
                    for (Purchase p : purchases) handlePurchase(p);
                });
        client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
                (res, purchases) -> {
                    // an error says nothing about the subscription, so keep the last known state
                    if (res.getResponseCode() != BillingClient.BillingResponseCode.OK) return;
                    List<String> tokens = new ArrayList<>();
                    for (Purchase p : purchases) {
                        if (p.getPurchaseState() != Purchase.PurchaseState.PURCHASED) continue;
                        tokens.add(p.getPurchaseToken());
                        if (!p.isAcknowledged()) {
                            AcknowledgePurchaseParams ap = AcknowledgePurchaseParams.newBuilder()
                                    .setPurchaseToken(p.getPurchaseToken()).build();
                            client.acknowledgePurchase(ap, r -> { });
                        }
                    }
                    applySubscriptions(tokens, move);
                });
    }

    private void applySubscriptions(List<String> tokens, boolean move) {
        EXEC.submit(() -> {
            Entitlement.applySubscriptions(appCtx, tokens, move);
            notifyUi();
        });
    }

    private void notifyUi() {
        if (listener != null) {
            try { listener.onBillingChanged(); } catch (Exception ignored) { }
        }
    }
}
