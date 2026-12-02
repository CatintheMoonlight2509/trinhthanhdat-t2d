package org.dslul.openboard.inputmethod.latin

import android.content.Context
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils

/**
 * Single source of truth for the Premium entitlement used by the keyboard.
 *
 * Premium has three sources, checked in this order:
 *  - a lifetime non-consumable IAP (`pref_premium_owned`)
 *  - a first-use trial that begins only when the user accepts the trial popup
 *  - a rewarded-ad unlock (`pref_premium_ad_expire_ts`) whose duration is centralized
 *
 * This object is the one place the IME service, the Settings screens and the
 * unlock activity ask "may this feature be used right now?" — hence
 * [canUsePremiumFeature].
 *
 * The rewarded-ad timestamp doubles as the ad cooldown: once that window
 * ends, another rewarded ad may be watched. All state lives in the
 * device-protected default SharedPreferences so the IME process and
 * Settings/monetization activities read the same values.
 */
object PremiumGate {

    const val PREF_PREMIUM_UNLOCK_TS = "pref_premium_unlock_ts"
    /** Absolute expiry of the rewarded-ad unlock (ms). */
    const val PREF_PREMIUM_AD_EXPIRE_TS = "pref_premium_ad_expire_ts"
    const val PREF_PREMIUM_TRIAL_STARTED = "pref_premium_trial_started"
    /** Trial start timestamp; written only when the user accepts Popup 1. */
    const val PREF_PREMIUM_TRIAL_START_TS = "pref_premium_trial_start_ts"
    /** Newest wall-clock value ever observed, so rolling the clock back cannot extend unlocks. */
    const val PREF_PREMIUM_LAST_SEEN_TS = "pref_premium_last_seen_ts"
    const val PREF_PREMIUM_INTRO_SHOWN = "pref_premium_intro_shown"
    const val PREF_PREMIUM_UI_INITIALIZED = "pref_premium_ui_initialized"
    const val PREF_PREMIUM_PENDING_FEATURE = "pref_premium_pending_feature"
    const val PREF_PREMIUM_UNLOCK_EVENT = "pref_premium_unlock_event"

    const val FEATURE_FUNNY_MODE = "funny_mode"
    const val FEATURE_TRANSLATION = "translation"

    /** Current on/off state of Funny Mode, separate from the preference that controls icon visibility. */
    const val PREF_FUNNY_MODE_ACTIVE = "pref_funny_mode_active"

    /** Written by the release-only billing flow once a lifetime IAP is owned. */
    const val PREF_PREMIUM_OWNED = "pref_premium_owned"

    /**
     * First-use trial duration. The trial begins only after the user accepts
     * the first-use popup and lasts three days.
     */
    @JvmField
    val TRIAL_WINDOW_MS: Long = PremiumConfig.FREE_TRIAL_DURATION_MS

    /** Play-account country cached by BillingRepository (release flavor only —
     *  the IME process never touches BillingClient). */
    const val PREF_PLAY_COUNTRY = "pref_play_country"

    /** Centralized rewarded-ad duration; retained as a source-compatible alias. */
    @JvmField
    val REWARD_AD_UNLOCK_DURATION_MS: Long = PremiumConfig.REWARD_AD_UNLOCK_DURATION_MS
    @JvmField
    val AD_WINDOW_DEFAULT_MS: Long = REWARD_AD_UNLOCK_DURATION_MS
    @JvmField
    val AD_WINDOW_VN_MS: Long = REWARD_AD_UNLOCK_DURATION_MS

    /** Actions the IME asks PremiumUnlockActivity to perform for it. */
    const val ACTION_WATCH_AD = "watch_ad"
    const val ACTION_BUY_LIFETIME = "buy_lifetime"

    @JvmStatic
    fun initializeFeatureDefaultsIfNeeded(context: Context) {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        // The trial is intentionally not seeded here: it starts only after the
        // user taps "Agree" in the first-use popup.
        if (prefs.getBoolean(PREF_PREMIUM_UI_INITIALIZED, false)) {
            return
        }
        val editor = prefs.edit()
        if (!prefs.contains("pref_enable_translation")) {
            editor.putBoolean("pref_enable_translation", true)
        }
        if (!prefs.contains("pref_enable_funny_mode")) {
            editor.putBoolean("pref_enable_funny_mode", true)
        }
        editor.putBoolean(PREF_PREMIUM_UI_INITIALIZED, true).apply()
    }

    /**
     * Wall clock that cannot move backwards: the larger of "now" and the
     * newest value ever recorded. If the user sets the device clock back, the
     * trial keeps its elapsed time instead of restarting (or going negative).
     */
    @JvmStatic
    fun effectiveNow(context: Context): Long {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        val now = System.currentTimeMillis()
        val lastSeen = prefs.getLong(PREF_PREMIUM_LAST_SEEN_TS, 0L)
        // Persist at most once a minute — this is called from onStartInputView.
        if (now > lastSeen + 60_000L) {
            prefs.edit().putLong(PREF_PREMIUM_LAST_SEEN_TS, now).apply()
        }
        return if (now > lastSeen) now else lastSeen
    }

    /** Whether the 10-minute/test or release free trial is still running. */
    @JvmStatic
    fun isInFreeTrial(context: Context): Boolean {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        val trialStart = prefs.getLong(PREF_PREMIUM_TRIAL_START_TS, 0L)
        if (trialStart <= 0L) {
            return false
        }
        val elapsed = effectiveNow(context) - trialStart
        return elapsed >= 0L && elapsed < TRIAL_WINDOW_MS
    }

    enum class EntitlementState {
        LIFETIME,
        ACTIVE,
        NOT_STARTED,
        EXPIRED_LOCKED
    }

    @JvmStatic
    fun getState(context: Context, now: Long = System.currentTimeMillis()): EntitlementState {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        if (prefs.getBoolean(PREF_PREMIUM_OWNED, false)) {
            return EntitlementState.LIFETIME
        }
        val trialExpire = trialExpireTime(context)
        val adExpire = adUnlockExpireTime(context)
        if (now < trialExpire || now < adExpire) {
            return EntitlementState.ACTIVE
        }
        if (!prefs.getBoolean(PREF_PREMIUM_TRIAL_STARTED, false)) {
            return EntitlementState.NOT_STARTED
        }
        return EntitlementState.EXPIRED_LOCKED
    }

    @JvmStatic
    fun trialExpireTime(context: Context): Long {
        val start = DeviceProtectedUtils.getSharedPreferences(context)
            .getLong(PREF_PREMIUM_TRIAL_START_TS, 0L)
        return if (start > 0L) start + TRIAL_WINDOW_MS else 0L
    }
    /** Milliseconds left in the free trial (0 when not started or expired). */
    @JvmStatic
    fun trialRemainingMs(context: Context): Long {
        val trialExpire = trialExpireTime(context)
        val remaining = trialExpire - effectiveNow(context)
        return if (remaining > 0L) remaining else 0L
    }

    /**
     * The single entitlement check for a premium feature. True when the user
     * owns lifetime, is still in the install-based trial, or watched a
     * rewarded ad whose window has not expired yet.
     */
    @JvmStatic
    @JvmOverloads
    fun canUsePremiumFeature(context: Context, feature: String? = null): Boolean {
        // Both current premium features share the same entitlement windows; the
        // parameter is kept so per-feature rules can be added without touching callers.
        return isPremiumActive(context)
    }

    @JvmStatic
    fun isPremiumActive(context: Context): Boolean {
        return when (getState(context, effectiveNow(context))) {
            EntitlementState.LIFETIME, EntitlementState.ACTIVE -> true
            EntitlementState.NOT_STARTED, EntitlementState.EXPIRED_LOCKED -> false
        }
    }

    /** True when the toolbar icon should show a small lock badge. */
    @JvmStatic
    fun needsUnlock(context: Context): Boolean = !isPremiumActive(context)

    /**
     * Whether a premium toolbar icon should be shown. The existing feature-activation
     * preference is also the icon visibility preference; entitlement only controls
     * whether tapping the visible icon can use the feature.
     */
    @JvmStatic
    fun shouldShowFeature(context: Context, preferenceKey: String): Boolean {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        if (!prefs.contains(preferenceKey)) {
            return true
        }
        return prefs.getBoolean(preferenceKey, true)
    }

    /** Rewarded-ad unlock window, centralized for the test and release builds. */
    @JvmStatic
    fun adRewardWindowMs(context: Context): Long = PremiumConfig.REWARD_AD_UNLOCK_DURATION_MS

    /** Whole-day count used by release UI. */
    @JvmStatic
    fun adRewardWindowDays(context: Context): Int = 3

    /** Human-readable production rewarded-ad duration. */
    @JvmStatic
    fun adRewardWindowLabel(context: Context): String = "3 ngày"

    /** Grants a rewarded-ad unlock using the centralized test/release duration. */
    @JvmStatic
    fun grantRewardedAdUnlock(context: Context): Long {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        val now = System.currentTimeMillis()
        val currentExpire = adUnlockExpireTime(context)
        val base = if (currentExpire > now) currentExpire else now
        val expire = base + PremiumConfig.REWARD_AD_UNLOCK_DURATION_MS
        prefs.edit()
            .putLong(PREF_PREMIUM_AD_EXPIRE_TS, expire)
            .putLong(PREF_PREMIUM_UNLOCK_TS, now)
            .apply()
        markIntroShown(context)
        return expire
    }

    /** Absolute expiry timestamp of the current ad unlock window (0 when none). */
    @JvmStatic
    fun adUnlockExpireTime(context: Context): Long {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        val expire = prefs.getLong(PREF_PREMIUM_AD_EXPIRE_TS, 0L)
        if (expire > 0L) {
            return expire
        }
        // Legacy start-timestamp model.
        val ts = prefs.getLong(PREF_PREMIUM_UNLOCK_TS, 0L)
        return if (ts <= 0L) 0L else ts + PremiumConfig.REWARD_AD_UNLOCK_DURATION_MS
    }

    /** Whether the first-use popup has already been accepted or an unlock completed. */
    @JvmStatic
    fun hasShownIntro(context: Context): Boolean {
        return DeviceProtectedUtils.getSharedPreferences(context)
            .getBoolean(PREF_PREMIUM_INTRO_SHOWN, false)
    }

    @JvmStatic
    fun markIntroShown(context: Context) {
        DeviceProtectedUtils.getSharedPreferences(context).edit()
            .putBoolean(PREF_PREMIUM_INTRO_SHOWN, true)
            .apply()
    }

    /** Whether the user has accepted the first-use Free Trial popup. */
    @JvmStatic
    fun hasStartedTrial(context: Context): Boolean {
        return DeviceProtectedUtils.getSharedPreferences(context)
            .getBoolean(PREF_PREMIUM_TRIAL_STARTED, false)
    }

    @JvmStatic
    fun enablePremiumFeatures(context: Context) {
        DeviceProtectedUtils.getSharedPreferences(context).edit()
            .putBoolean("pref_enable_translation", true)
            .putBoolean("pref_enable_funny_mode", true)
            .apply()
    }

    /** Starts the one-time Free Trial from the user's explicit popup acceptance. */
    @JvmStatic
    fun startTrialIfNeeded(context: Context): Boolean {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        if (prefs.getBoolean(PREF_PREMIUM_TRIAL_STARTED, false)) {
            return false
        }
        prefs.edit()
            .putBoolean(PREF_PREMIUM_TRIAL_STARTED, true)
            .putLong(PREF_PREMIUM_TRIAL_START_TS, System.currentTimeMillis())
            .apply()
        markIntroShown(context)
        return true
    }

    /**
     * Publishes a one-shot unlock event for the live IME process. The pending
     * feature is consumed by LatinIME, while the event counter guarantees a
     * SharedPreferences callback even if the same feature is requested twice.
     */
    @JvmStatic
    fun publishFeatureUnlocked(context: Context, feature: String) {
        val prefs = DeviceProtectedUtils.getSharedPreferences(context)
        val nextEvent = prefs.getLong(PREF_PREMIUM_UNLOCK_EVENT, 0L) + 1L
        prefs.edit()
            .putString(PREF_PREMIUM_PENDING_FEATURE, feature)
            .putLong(PREF_PREMIUM_UNLOCK_EVENT, nextEvent)
            .apply()
    }

    /** true only when the lifetime IAP flag is set (no trial/ad grant). */
    @JvmStatic
    fun isPremiumOwned(context: Context): Boolean {
        return DeviceProtectedUtils.getSharedPreferences(context)
            .getBoolean(PREF_PREMIUM_OWNED, false)
    }

    /** Debug-only helper for the no-Billing debug flavor. */
    @JvmStatic
    fun setPremiumOwnedForDebug(context: Context) {
        DeviceProtectedUtils.getSharedPreferences(context).edit()
            .putBoolean(PREF_PREMIUM_OWNED, true)
            .apply()
    }
}
