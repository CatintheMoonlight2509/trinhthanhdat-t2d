package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.content.Context;

import org.dslul.openboard.inputmethod.keyboard.KeyboardTheme;
import org.dslul.openboard.inputmethod.latin.R;

/** Applies the Light variant to Settings surfaces without changing keyboard resources. */
public final class SettingsThemeUtils {
    private SettingsThemeUtils() {}

    public static void applyLightVariant(final Activity activity) {
        final KeyboardTheme theme = KeyboardTheme.getKeyboardTheme(activity);
        if (KeyboardTheme.THEME_VARIANT_LIGHT.equals(
                KeyboardTheme.getThemeVariant(theme.mThemeId))) {
            activity.setTheme(R.style.CmkeySettingsLightActivityTheme);
        }
    }
}
