package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.TwoStatePreference;

import org.dslul.openboard.inputmethod.latin.R;

/** Secondary Settings window for Premium features. */
public final class PremiumSettingsFragment extends SubScreenFragment {
    private final SettingsMonetization mMonetization = SettingsMonetizationProvider.create();

    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mMonetization.initialize(getActivity());
        addPreferencesFromResource(R.xml.prefs_screen_premium);
        setupPreferences();
    }

    @Override
    public void onResume() {
        super.onResume();
        mMonetization.onResume();
    }

    @Override
    public void onPause() {
        mMonetization.onPause();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        mMonetization.onDestroy();
        super.onDestroy();
    }

    private void setupPreferences() {
        final Preference customChars = findPreference("pref_premium_custom_chars");
        final Preference translation = findPreference("pref_enable_translation");
        final Preference funnyMode = findPreference("pref_enable_funny_mode");
        if (customChars == null || translation == null || funnyMode == null) {
            return;
        }
        customChars.setOnPreferenceClickListener(preference -> {
            final Activity activity = getActivity();
            if (activity != null) {
                mMonetization.runUnlockedAction(activity, preference, () ->
                        CharacterCustomizationDialog.INSTANCE.show(activity));
            }
            return true;
        });
        if (funnyMode instanceof TwoStatePreference) {
            ((TwoStatePreference) funnyMode).setChecked(
                    funnyMode.getSharedPreferences().getBoolean("pref_enable_funny_mode", false));
        }
        funnyMode.setOnPreferenceChangeListener((preference, value) -> {
            final boolean enabled = Boolean.TRUE.equals(value);
            if (!enabled) {
                org.dslul.openboard.inputmethod.latin.GhostEngine.setCombatModeActive(false);
                preference.getSharedPreferences().edit()
                        .putBoolean("pref_enable_funny_mode", false)
                        .putBoolean(org.dslul.openboard.inputmethod.latin.PremiumGate.PREF_FUNNY_MODE_ACTIVE,
                                false).apply();
                return true;
            }
            final Activity activity = getActivity();
            if (activity == null) {
                return false;
            }
            return mMonetization.runUnlockedAction(activity, preference, () -> {
                org.dslul.openboard.inputmethod.latin.GhostEngine.setCombatModeActive(true);
                preference.getSharedPreferences().edit()
                        .putBoolean("pref_enable_funny_mode", true)
                        .putBoolean(org.dslul.openboard.inputmethod.latin.PremiumGate.PREF_FUNNY_MODE_ACTIVE,
                                true).apply();
            });
        });
        translation.setOnPreferenceChangeListener((preference, value) -> {
            final boolean enabled = Boolean.TRUE.equals(value);
            if (!enabled) {
                preference.getSharedPreferences().edit()
                        .putBoolean(preference.getKey(), false).apply();
                return true;
            }
            final Activity activity = getActivity();
            if (activity == null) {
                return false;
            }
            return mMonetization.runUnlockedAction(activity, preference, () ->
                    preference.getSharedPreferences().edit()
                            .putBoolean(preference.getKey(), true).apply());
        });
        if (!org.dslul.openboard.inputmethod.latin.PremiumGate.isPremiumActive(getActivity())) {
            funnyMode.getSharedPreferences().edit()
                    .putBoolean(org.dslul.openboard.inputmethod.latin.PremiumGate.PREF_FUNNY_MODE_ACTIVE,
                            false).apply();
            org.dslul.openboard.inputmethod.latin.GhostEngine.setCombatModeActive(false);
        }
    }
}
