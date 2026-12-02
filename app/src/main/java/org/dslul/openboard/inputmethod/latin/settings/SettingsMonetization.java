package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.preference.Preference;
import android.view.View;
import android.view.ViewGroup;

public interface SettingsMonetization {

    /**
     * Callbacks the paywall popup hands to the monetization layer so it can
     * drive price loading, ad state and errors without touching views.
     */
    interface PaywallUi {
        /** Play price for the Lifetime product; null while still loading/unavailable. */
        void onPriceLoaded(String formattedPrice);

        /** Rewarded ad started/finished loading; the popup shows a spinner meanwhile. */
        void onAdLoadingChanged(boolean loading);

        /** User closed the ad before the reward was granted. */
        void onAdRewardDenied();

        /** Ad failed to load or show (offline/no-fill) — the popup offers a retry. */
        void onAdError();

        /** Purchase is PENDING (cash/carrier) and will finish later. */
        void onPurchasePending();

        /** Any other billing error; code is a short human-readable tag. */
        void onError(String code);
    }

    public enum RestoreStatus { FOUND, NONE, PENDING, ERROR }

    public interface RestoreCallback {
        void onRestored(RestoreStatus status, String message);
    }

    void initialize(Activity activity);

    void attachSettingsContent(Activity activity, ViewGroup root, View preferenceView);

    void onPause();

    void onResume();

    void onDestroy();

    boolean runUnlockedAction(Activity activity, Preference preference, Runnable action);

    boolean runUnlockedAction(Activity activity, String featureKey, Runnable action);

    boolean runLifetimePurchase(Activity activity, Runnable action);

    /**
     * Runs the rewarded-ad flow directly (no second paywall dialog). Used by
     * {@link PremiumUnlockActivity} when the user tapped "Watch ad".
     *
     * @return true when the flow was started; false when it cannot start
     *         (already in progress, or the feature is already unlocked).
     */
    boolean runRewardedAd(Activity activity, String featureKey, Runnable action);

    /** Connects the popup's UI callbacks (price, ad state, errors). */
    void bindPaywallUi(Activity activity, PaywallUi ui);

    /** Queries Play for an existing Lifetime purchase and grants it if found. */
    void restorePurchases(Activity activity, RestoreCallback callback);
}
