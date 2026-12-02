package org.dslul.openboard.inputmethod.latin

/** Production Premium timing: three days for both trial and rewarded-ad unlock. */
object PremiumConfig {
    @JvmField
    val USE_TEST_DURATIONS: Boolean = false

    const val FREE_TRIAL_DURATION_MS: Long = 3L * 24L * 60L * 60L * 1000L
    const val REWARD_AD_UNLOCK_DURATION_MS: Long = 3L * 24L * 60L * 60L * 1000L
}
