/*
 * Copyright (C) 2025 T2D Team
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */

package org.dslul.openboard.inputmethod.latin.settings;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import org.dslul.openboard.inputmethod.latin.R;

/** "About" screen: logo, app name, version, Terms, Privacy, contact e-mail, copyright. */
public final class AboutActivity extends Activity {

    @Override
    protected void attachBaseContext(final android.content.Context newBase) {
        final android.content.SharedPreferences prefs =
                org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils.getSharedPreferences(newBase);
        final String lang = prefs.getString("pref_app_ui_language", "system");
        super.attachBaseContext(updateLocale(newBase, lang));
    }

    private static android.content.Context updateLocale(final android.content.Context context, final String lang) {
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
        return context.createConfigurationContext(configuration);
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        SettingsThemeUtils.applyLightVariant(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);
        if (getActionBar() != null) {
            getActionBar().setTitle(R.string.about_title);
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }

        final TextView versionView = findViewById(R.id.about_version);
        versionView.setText(getString(R.string.about_version, getVersionName()));

        final String email = getString(R.string.contact_email);
        final TextView emailView = findViewById(R.id.about_email);
        emailView.setText(getString(R.string.about_contact_label) + ": " + email);
        emailView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                final android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_SENDTO);
                intent.setData(android.net.Uri.parse("mailto:" + email));
                try {
                    startActivity(intent);
                } catch (final android.content.ActivityNotFoundException e) {
                    // Không có app email — bỏ qua.
                }
            }
        });

        findViewById(R.id.about_terms).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                showTextDialog(R.string.about_terms, R.string.about_terms_content);
            }
        });
        findViewById(R.id.about_privacy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                showTextDialog(R.string.about_privacy, R.string.about_privacy_content);
            }
        });
    }

    private void showTextDialog(final int titleRes, final int bodyRes) {
        new android.app.AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setMessage(bodyRes)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private String getVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (final android.content.pm.PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    @Override
    public boolean onOptionsItemSelected(final android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
