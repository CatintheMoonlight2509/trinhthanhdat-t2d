package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.preference.Preference;
import android.view.View;
import android.view.ViewGroup;

import org.dslul.openboard.inputmethod.latin.PremiumGate;

/**
 * Debug-flavor monetization: no AdMob, no Play Billing. Every unlock request
 * succeeds instantly so the toolbar/paywall flows stay testable offline.
 */
final class SettingsMonetizationImpl implements SettingsMonetization {

    @Override
    public void initialize(final Activity activity) {}

    @Override
    public void attachSettingsContent(final Activity activity, final ViewGroup root,
            final View preferenceView) {
        preferenceView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(preferenceView);
    }

    @Override
    public void onPause() {}

    @Override
    public void onResume() {}

    @Override
    public void onDestroy() {
    }

    @Override
    public boolean runUnlockedAction(final Activity activity, final Preference preference,
            final Runnable action) {
        return runUnlockedAction(activity, preference.getKey(), action);
    }

    @Override
    public boolean runUnlockedAction(final Activity activity, final String featureKey,
            final Runnable action) {
        action.run();
        return true;
    }

    @Override
    public boolean runLifetimePurchase(final Activity activity, final Runnable action) {
        // Debug has no Play Billing: emulate a completed lifetime purchase.
        PremiumGate.enablePremiumFeatures(activity);
        PremiumGate.setPremiumOwnedForDebug(activity);
        action.run();
        return true;
    }

    @Override
    public boolean runRewardedAd(final Activity activity, final String featureKey,
            final Runnable action) {
        if (PremiumGate.isPremiumActive(activity)) {
            return false;
        }
        PremiumGate.grantRewardedAdUnlock(activity);
        PremiumGate.enablePremiumFeatures(activity);
        action.run();
        return true;
    }

    @Override
    public void bindPaywallUi(final Activity activity, final PaywallUi ui) {
        if (ui != null) {
            ui.onPriceLoaded(null);
        }
    }

    @Override
    public void restorePurchases(final Activity activity, final RestoreCallback callback) {
        if (PremiumGate.isPremiumOwned(activity)) {
            callback.onRestored(RestoreStatus.FOUND, null);
        } else {
            callback.onRestored(RestoreStatus.NONE, null);
        }
    }
}
