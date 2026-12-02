/*
 * Copyright (C) 2012 The Android Open Source Project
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

package org.dslul.openboard.inputmethod.latin.settings;

import android.app.ActionBar;
import android.content.Intent;
import android.os.Bundle;
import android.preference.PreferenceActivity;
import android.graphics.drawable.ColorDrawable;
import org.dslul.openboard.inputmethod.latin.R;
import org.dslul.openboard.inputmethod.latin.permissions.PermissionsManager;
import org.dslul.openboard.inputmethod.latin.utils.FragmentUtils;

import androidx.core.app.ActivityCompat;

import android.view.View;
import android.view.ViewGroup;

public final class SettingsActivity extends PreferenceActivity
        implements ActivityCompat.OnRequestPermissionsResultCallback {
    private static final String DEFAULT_FRAGMENT = SettingsFragment.class.getName();

    @Override
    protected void attachBaseContext(final android.content.Context newBase) {
        final android.content.SharedPreferences prefs = org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils.getSharedPreferences(newBase);
        final String lang = prefs.getString("pref_app_ui_language", "system");
        final android.content.Context context = updateLocale(newBase, lang);
        super.attachBaseContext(context);
    }

    private android.content.Context updateLocale(final android.content.Context context, final String lang) {
        final java.util.Locale locale;
        if ("system".equals(lang)) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                locale = android.content.res.Resources.getSystem().getConfiguration().getLocales().get(0);
            } else {
                locale = android.content.res.Resources.getSystem().getConfiguration().locale;
            }
        } else {
            locale = java.util.Locale.forLanguageTag(lang);
        }
        java.util.Locale.setDefault(locale);
        final android.content.res.Configuration configuration =
                new android.content.res.Configuration(context.getResources().getConfiguration());
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            configuration.setLocales(new android.os.LocaleList(locale));
        } else {
            configuration.locale = locale;
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.JELLY_BEAN_MR1) {
            return context.createConfigurationContext(configuration);
        } else {
            context.getResources().updateConfiguration(configuration, context.getResources().getDisplayMetrics());
            return context;
        }
    }

    public static final String EXTRA_ENTRY_KEY = "entry";
    public static final String EXTRA_ENTRY_VALUE_LONG_PRESS_COMMA = "long_press_comma";
    public static final String EXTRA_ENTRY_VALUE_APP_ICON = "app_icon";
    public static final String EXTRA_ENTRY_VALUE_NOTICE_DIALOG = "important_notice";
    public static final String EXTRA_ENTRY_VALUE_SYSTEM_SETTINGS = "system_settings";

    private boolean mShowHomeAsUp;
    private final SettingsMonetization mMonetization = SettingsMonetizationProvider.create();

    @Override
    protected void onCreate(final Bundle savedState) {
        SettingsThemeUtils.applyLightVariant(this);
        super.onCreate(savedState);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setHomeButtonEnabled(true);
            actionBar.setHomeAsUpIndicator(R.drawable.ic_settings_back);
            actionBar.setElevation(0f);
            actionBar.setBackgroundDrawable(new ColorDrawable(
                    getResources().getColor(R.color.cmkey_settings_canvas)));
        }
        getWindow().setStatusBarColor(getResources().getColor(R.color.cmkey_settings_canvas));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.cmkey_settings_canvas));

        try {
            final ViewGroup root = (ViewGroup) findViewById(android.R.id.content);
            if (root != null && root.getChildCount() > 0) {
                final View preferenceView = root.getChildAt(0);
                root.removeView(preferenceView);
                mMonetization.attachSettingsContent(this, root, preferenceView);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onPause() {
        mMonetization.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mMonetization.onResume();
    }

    @Override
    protected void onDestroy() {
        mMonetization.onDestroy();
        super.onDestroy();
    }

    @Override
    public Intent getIntent() {
        final Intent intent = super.getIntent();
        final String fragment = intent.getStringExtra(EXTRA_SHOW_FRAGMENT);
        if (fragment == null) {
            intent.putExtra(EXTRA_SHOW_FRAGMENT, DEFAULT_FRAGMENT);
        }
        intent.putExtra(EXTRA_NO_HEADERS, true);
        return intent;
    }

    @Override
    public boolean isValidFragment(final String fragmentName) {
        return FragmentUtils.isValidFragment(fragmentName);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        PermissionsManager.get(this).onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
}
