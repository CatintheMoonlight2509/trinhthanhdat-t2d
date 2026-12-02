package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.TwoStatePreference;

import org.dslul.openboard.inputmethod.latin.R;

/** Secondary Settings window for choosing the CMkey application language. */
public final class LanguageSettingsFragment extends SubScreenFragment {
    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.prefs_screen_language);
        final Preference vi = findPreference("pref_lang_vi");
        final Preference en = findPreference("pref_lang_en");
        if (vi == null || en == null) {
            return;
        }
        final String current = resolveUiLanguage(vi);
        setChecked(vi, "vi".equals(current));
        setChecked(en, "en".equals(current));
        vi.setOnPreferenceChangeListener((preference, value) -> {
            applyUiLanguage(Boolean.TRUE.equals(value) ? "vi" : "en", vi);
            return true;
        });
        en.setOnPreferenceChangeListener((preference, value) -> {
            applyUiLanguage(Boolean.TRUE.equals(value) ? "en" : "vi", en);
            return true;
        });
    }

    private static void setChecked(final Preference preference, final boolean checked) {
        if (preference instanceof TwoStatePreference) {
            ((TwoStatePreference) preference).setChecked(checked);
        }
    }

    private String resolveUiLanguage(final Preference preference) {
        final String lang = preference.getSharedPreferences()
                .getString("pref_app_ui_language", "system");
        if ("vi".equals(lang) || "en".equals(lang)) {
            return lang;
        }
        final java.util.Locale locale = getResources().getConfiguration().locale;
        return locale != null && "vi".equals(locale.getLanguage()) ? "vi" : "en";
    }

    private void applyUiLanguage(final String lang, final Preference preference) {
        preference.getSharedPreferences().edit().putString("pref_app_ui_language", lang).apply();
        final Activity activity = getActivity();
        if (activity != null) {
            activity.recreate();
        }
    }
}
