/*
 * Copyright (C) 2014 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.dslul.openboard.inputmethod.latin.utils;

import android.content.Context;
import android.view.ContextThemeWrapper;

import org.dslul.openboard.inputmethod.latin.R;
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils;

public final class DialogUtils {
    private DialogUtils() {
        // This utility class is not publicly instantiable.
    }

    /**
     * Rebind a context to the app's chosen UI language (pref_app_ui_language:
     * "system" | BCP-47 tag). Popup dialogs shown from the IME process or the
     * translucent unlock activity don't inherit SettingsActivity's locale
     * override, so without this they render in the system locale even when the
     * user picked Vietnamese/English in-app.
     */
    public static Context applyAppLocale(final Context base) {
        final android.content.SharedPreferences prefs =
                DeviceProtectedUtils.getSharedPreferences(base);
        final String lang = prefs.getString("pref_app_ui_language", "system");
        final java.util.Locale locale;
        if ("system".equals(lang) || lang == null || lang.isEmpty()) {
            return base;
        }
        locale = java.util.Locale.forLanguageTag(lang);
        final android.content.res.Configuration config =
                new android.content.res.Configuration(
                        base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }

    public static Context getPlatformDialogThemeContext(final Context context) {
        // Because {@link AlertDialog.Builder.create()} doesn't honor the specified theme with
        // createThemeContextWrapper=false, the result dialog box has unneeded paddings around it.
        return new ContextThemeWrapper(context, R.style.platformDialogTheme);
    }

    /**
     * Returns the platform-only Theme.Dialog used by Premium dialogs attached to the IME.
     * Keep this separate from the legacy platform dialog theme used by other menus.
     */
    public static Context getPaywallDialogThemeContext(final Context context) {
        return new ContextThemeWrapper(context, R.style.Theme_CMkey_PaywallDialog);
    }
}
