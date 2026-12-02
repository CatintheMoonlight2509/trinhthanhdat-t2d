package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import org.dslul.openboard.inputmethod.latin.PremiumGate;
import org.dslul.openboard.inputmethod.latin.R;

/**
 * Headless bridge for monetization actions launched from the IME attached dialog.
 *
 * This Activity never renders a Premium popup. It exists only because Google Play
 * Billing and rewarded ads require an Activity host. Popup 1 and Popup 2 are
 * rendered by LatinIME's attached dialogs.
 */
public final class PremiumUnlockActivity extends Activity {

    public static final String EXTRA_FEATURE = "premium_feature";
    public static final String EXTRA_ACTION = "premium_action";
    public static final String EXTRA_DIRECT_PURCHASE = "premium_direct_purchase";
    public static final String EXTRA_TRIGGER_FEATURE = "premium_trigger_feature";
    public static final String ACTION_RESTORE = "restore_purchases";
    public static final String EXTRA_HEADLESS = "premium_headless";
    /** Kept for intent compatibility; popup rendering no longer happens here. */
    public static final String EXTRA_POPUP_MODE = "premium_popup_mode";
    public static final String POPUP_MODE_FREE_TRIAL = "free_trial";
    public static final String POPUP_MODE_EXPIRED_SUPPORT = "expired_support";

    private SettingsMonetization mMonetization;
    private String mFeature;
    private boolean mCompleted;

    @Override
    protected void attachBaseContext(final android.content.Context newBase) {
        super.attachBaseContext(
                org.dslul.openboard.inputmethod.latin.utils.DialogUtils
                        .applyAppLocale(newBase));
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mFeature = getIntent().getStringExtra(EXTRA_FEATURE);
        if (mFeature == null || mFeature.length() == 0) {
            mFeature = getIntent().getStringExtra(EXTRA_TRIGGER_FEATURE);
        }
        final String action = getIntent().getStringExtra(EXTRA_ACTION);
        final boolean validAction = ACTION_RESTORE.equals(action)
                || PremiumGate.ACTION_WATCH_AD.equals(action)
                || PremiumGate.ACTION_BUY_LIFETIME.equals(action);
        if (mFeature == null || mFeature.length() == 0 || !validAction) {
            finish();
            return;
        }
        configureTransparentWindow();

        mMonetization = SettingsMonetizationProvider.create();
        mMonetization.initialize(this);
        if (ACTION_RESTORE.equals(action)) {
            requestRestore();
        } else if (PremiumGate.canUsePremiumFeature(this, mFeature)) {
            completeUnlock(false);
        } else if (PremiumGate.ACTION_BUY_LIFETIME.equals(action)) {
            requestLifetimePurchase();
        } else {
            requestRewardedAd();
        }
    }

    private void configureTransparentWindow() {
        final android.view.Window window = getWindow();
        if (window == null) {
            return;
        }
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0f);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        final android.view.View decor = window.getDecorView();
        decor.setBackgroundColor(Color.TRANSPARENT);
        decor.setBackground(null);
        decor.setPadding(0, 0, 0, 0);
        decor.setElevation(0f);
    }

    private static String rewardDuration(final android.content.Context context) {
        return PremiumGate.adRewardWindowLabel(context);
    }

    private void requestLifetimePurchase() {
        if (!mMonetization.runLifetimePurchase(this, () -> completeUnlock(true))) {
            Toast.makeText(this, R.string.premium_buy_unavailable_message,
                    Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void requestRewardedAd() {
        if (!mMonetization.runRewardedAd(this, mFeature, () -> completeUnlock(true))) {
            Toast.makeText(this, R.string.premium_paywall_ad_failed,
                    Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void requestRestore() {
        mMonetization.restorePurchases(this, (status, message) -> {
            final int toastRes;
            switch (status) {
                case FOUND:
                    PremiumGate.enablePremiumFeatures(this);
                    PremiumGate.publishFeatureUnlocked(this, mFeature);
                    toastRes = R.string.premium_paywall_restored;
                    break;
                case PENDING:
                    toastRes = R.string.premium_paywall_pending;
                    break;
                case ERROR:
                    toastRes = R.string.premium_paywall_restore_error;
                    break;
                case NONE:
                default:
                    toastRes = R.string.premium_paywall_restore_none;
                    break;
            }
            Toast.makeText(this, getString(toastRes), Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    private void completeUnlock(final boolean fromPurchaseOrAd) {
        if (mCompleted) {
            return;
        }
        mCompleted = true;
        PremiumGate.enablePremiumFeatures(this);
        PremiumGate.publishFeatureUnlocked(this, mFeature);
        setResult(RESULT_OK);
        if (fromPurchaseOrAd) {
            Toast.makeText(this, PremiumGate.isPremiumOwned(this)
                            ? R.string.premium_paywall_purchase_ok
                            : R.string.premium_paywall_unlocked,
                    Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        if (mMonetization != null) {
            mMonetization.onDestroy();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
