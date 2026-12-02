/*
 * Copyright (C) 2008 The Android Open Source Project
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
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceScreen;
import android.preference.TwoStatePreference;
import android.provider.Settings.Secure;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import org.dslul.openboard.inputmethod.latin.BuildConfig;
import org.dslul.openboard.inputmethod.latin.R;
import org.dslul.openboard.inputmethod.latin.utils.ApplicationUtils;
import org.dslul.openboard.inputmethod.latin.utils.FeedbackUtils;
import org.dslul.openboard.inputmethod.latin.utils.JniUtils;
import android.preference.PreferenceFragment;

public final class SettingsFragment extends PreferenceFragment {
    // We don't care about menu grouping.
    private static final int NO_MENU_GROUP = Menu.NONE;
    // The first menu item id and order.
    private static final int MENU_ABOUT = Menu.FIRST;
    // The second menu item id and order.
    private static final int MENU_HELP_AND_FEEDBACK = Menu.FIRST + 1;

    @Override
    public void onCreate(final Bundle icicle) {
        super.onCreate(icicle);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            getPreferenceManager().setStorageDeviceProtected();
        }
        setHasOptionsMenu(true);
        addPreferencesFromResource(R.xml.prefs);
        setupLanguageCollapse();
        setupTranslationPremiumPref();
        setupPremiumCollapse();
        setupAboutPref();
        setupDisableSpellcheckPref();

        final PreferenceScreen preferenceScreen = getPreferenceScreen();
        preferenceScreen.setTitle(
                ApplicationUtils.getActivityTitleResId(getActivity(), SettingsActivity.class));
        if (!JniUtils.sHaveGestureLib) {
            final Preference gesturePreference = findPreference(Settings.SCREEN_GESTURE);
            if (gesturePreference != null) {
                preferenceScreen.removePreference(gesturePreference);
            }
        }

        final Preference yLitePromo = findPreference("pref_ylite_promo");
        if (yLitePromo != null) {
            if (!getResources().getBoolean(R.bool.config_show_promo_cards)) {
                preferenceScreen.removePreference(yLitePromo);
            } else {
                yLitePromo.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(Preference preference) {
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW,
                                    android.net.Uri.parse(BuildConfig.PROMO_YLITE_URL));
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(intent);
                        } catch (Exception e) {}
                        return true;
                    }
                });
            }
        }

    }

    private final SettingsMonetization mMonetization = SettingsMonetizationProvider.create();
    private boolean mPremiumExpanded = false;
    private boolean mLangExpanded = false;
    private ListView mSettingsList;

    // Ngôn ngữ xổ xuống: ẩn 2 dòng Việt/Anh lúc đầu, bấm header để hiện/thu.
    // 2 dòng con là công tắc loại trừ nhau (gạt 1 cái là đổi ngôn ngữ, cái kia tự tắt).
    private void setupLanguageCollapse() {
        final PreferenceScreen screen = getPreferenceScreen();
        final Preference header = findPreference("pref_lang_header");
        if (header == null) {
            return;
        }
        final String currentLang = resolveUiLanguage(header);
        header.setSummary("vi".equals(currentLang) ? "Tiếng Việt" : "English");
        final Preference langVi = findPreference("pref_lang_vi");
        final Preference langEn = findPreference("pref_lang_en");
        if (langVi == null || langEn == null) {
            return;
        }
        if (langVi instanceof TwoStatePreference) {
            ((TwoStatePreference) langVi).setChecked("vi".equals(currentLang));
        }
        if (langEn instanceof TwoStatePreference) {
            ((TwoStatePreference) langEn).setChecked("en".equals(currentLang));
        }
        screen.removePreference(langVi);
        screen.removePreference(langEn);
        mLangExpanded = false;
        header.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(final Preference preference) {
                if (mLangExpanded) {
                    screen.removePreference(langVi);
                    screen.removePreference(langEn);
                } else {
                    screen.addPreference(langVi);
                    screen.addPreference(langEn);
                }
                mLangExpanded = !mLangExpanded;
                refreshSettingsRows();
                return true;
            }
        });
        // Gạt BẬT một bên = chọn ngôn ngữ đó. Gạt TẮT = chuyển sang bên còn lại
        // (luôn phải có đúng 1 ngôn ngữ đang dùng, không có trạng thái "tắt cả hai").
        langVi.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(final Preference preference, final Object newValue) {
                applyUiLanguage(Boolean.TRUE.equals(newValue) ? "vi" : "en");
                return true;
            }
        });
        langEn.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(final Preference preference, final Object newValue) {
                applyUiLanguage(Boolean.TRUE.equals(newValue) ? "en" : "vi");
                return true;
            }
        });
    }

    /**
     * Ngôn ngữ giao diện đang dùng, quy về "vi" hoặc "en". Khi pref còn là "system"
     * (chưa ai chọn) thì suy từ locale hệ thống để nút gạt không hiện tắt cả hai.
     */
    private String resolveUiLanguage(final Preference anyPref) {
        final String lang = anyPref.getSharedPreferences()
                .getString("pref_app_ui_language", "system");
        if ("vi".equals(lang) || "en".equals(lang)) {
            return lang;
        }
        final java.util.Locale locale = getResources().getConfiguration().locale;
        return locale != null && "vi".equals(locale.getLanguage()) ? "vi" : "en";
    }

    private void applyUiLanguage(final String lang) {
        final Preference header = findPreference("pref_lang_header");
        if (header != null) {
            header.getSharedPreferences().edit().putString("pref_app_ui_language", lang).apply();
            header.setSummary("vi".equals(lang) ? "Tiếng Việt" : "English");
        }
        final Activity activity = getActivity();
        if (activity != null) {
            activity.recreate();
        }
    }

    private void setupAboutPref() {
        final Preference about = findPreference("pref_about");
        if (about == null) {
            return;
        }
        about.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(final Preference preference) {
                final Activity activity = getActivity();
                if (activity != null) {
                    activity.startActivity(new Intent(activity, AboutActivity.class));
                }
                return true;
            }
        });
    }

    // Mục "Lưu ý": mở màn Cài đặt để người dùng tự tắt Kiểm tra chính tả của Android.
    // KHÔNG có action public mở thẳng màn spell-check (đã xác minh: android.settings.
    // SPELL_CHECKERS_SETTINGS không resolve trên MIUI), mỗi hãng giấu một nơi khác nhau. Nên thử
    // theo thứ tự: (1) action spell-check ẩn (một số máy có) -> (2) màn Cài đặt chính. Cái nào
    // resolve được thì mở; luôn có bước cuối làm lưới an toàn.
    private void setupDisableSpellcheckPref() {
        final Preference pref = findPreference("pref_disable_spellcheck");
        if (pref == null) {
            return;
        }
        pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(final Preference preference) {
                final Activity activity = getActivity();
                if (activity == null) {
                    return true;
                }
                final String[] actions = {
                        "android.settings.SPELL_CHECKERS_SETTINGS",
                        android.provider.Settings.ACTION_SETTINGS
                };
                for (final String action : actions) {
                    final Intent intent = new Intent(action);
                    intent.addCategory(Intent.CATEGORY_DEFAULT);
                    if (intent.resolveActivity(activity.getPackageManager()) != null) {
                        try {
                            activity.startActivity(intent);
                            return true;
                        } catch (final Exception e) {
                            // Thử action kế tiếp.
                        }
                    }
                }
                return true;
            }
        });
    }

    // Premium xổ xuống ngay tại màn chính: ẩn các mục con lúc đầu, bấm header để hiện/thu.
    private void setupPremiumCollapse() {
        final PreferenceScreen screen = getPreferenceScreen();
        final Preference header = findPreference("pref_premium_header");
        final Preference customChars = findPreference("pref_premium_custom_chars");
        final Preference translation = findPreference("pref_enable_translation");
        final Preference funnyMode = findPreference("pref_enable_funny_mode");
        if (screen == null || header == null || customChars == null || translation == null
                || funnyMode == null) {
            return;
        }
        customChars.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(final Preference preference) {
                final Activity activity = getActivity();
                if (activity != null) {
                    mMonetization.runUnlockedAction(activity, preference, new Runnable() {
                        @Override
                        public void run() {
                            CharacterCustomizationDialog.INSTANCE.show(activity);
                        }
                    });
                }
                return true;
            }
        });
        if (funnyMode instanceof TwoStatePreference) {
            ((TwoStatePreference) funnyMode).setChecked(
                    funnyMode.getSharedPreferences().getBoolean("pref_enable_funny_mode", false));
        }
        funnyMode.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(final Preference preference, final Object newValue) {
                final boolean enabled = Boolean.TRUE.equals(newValue);
                if (!enabled) {
                    org.dslul.openboard.inputmethod.latin.GhostEngine.setCombatModeActive(false);
                    if (preference.getSharedPreferences() != null) {
                        preference.getSharedPreferences().edit()
                                .putBoolean("pref_enable_funny_mode", false)
                                .putBoolean(org.dslul.openboard.inputmethod.latin.PremiumGate.PREF_FUNNY_MODE_ACTIVE,
                                        false)
                                .apply();
                    }
                    return true;
                }
                final Activity activity = getActivity();
                if (activity == null) {
                    return false;
                }
                return mMonetization.runUnlockedAction(activity, preference, new Runnable() {
                    @Override
                    public void run() {
                        org.dslul.openboard.inputmethod.latin.GhostEngine
                                .setCombatModeActive(true);
                        preference.getSharedPreferences().edit()
                                .putBoolean("pref_enable_funny_mode", true)
                                .putBoolean(org.dslul.openboard.inputmethod.latin.PremiumGate.PREF_FUNNY_MODE_ACTIVE,
                                        true)
                                .apply();
                    }
                });
            }
        });
        // Trạng thái ban đầu: thu gọn. (pref_translate_engine đã bỏ khỏi nhóm — xoay vòng
        // đa-engine là mặc định cố định, người dùng không cần chọn.)
        screen.removePreference(customChars);
        screen.removePreference(translation);
        screen.removePreference(funnyMode);
        mPremiumExpanded = false;
        refreshPremiumLockState(translation, customChars, funnyMode);
        header.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(final Preference preference) {
                if (mPremiumExpanded) {
                    screen.removePreference(customChars);
                    screen.removePreference(translation);
                    screen.removePreference(funnyMode);
                } else {
                    // Vừa mở nhóm Premium → cập nhật trạng thái quyền hiện tại.
                    refreshPremiumLockState(translation, customChars, funnyMode);
                    screen.addPreference(customChars);
                    screen.addPreference(translation);
                    screen.addPreference(funnyMode);
                }
                mPremiumExpanded = !mPremiumExpanded;
                refreshSettingsRows();
                return true;
            }
        });
    }

    /**
     * Đồng bộ UI nhóm Premium với cửa sổ entitlement. Khi hết hạn, chỉ tắt trạng thái
     * runtime của Funny Mode; giữ nguyên trạng thái 2 công tắc để chúng tiếp tục đồng
     * thời điều khiển việc hiển thị icon và làm điểm vào mở khóa lại.
     */
    private void refreshPremiumLockState(final Preference translation, final Preference customChars,
            final Preference funnyMode) {
        final boolean premium = org.dslul.openboard.inputmethod.latin.PremiumGate
                .isPremiumActive(getActivity());
        if (!premium) {
            // Không ép 2 công tắc về OFF: icon vẫn phải hiện kèm ổ khóa sau khi hết hạn.
            funnyMode.getSharedPreferences().edit()
                    .putBoolean(org.dslul.openboard.inputmethod.latin.PremiumGate.PREF_FUNNY_MODE_ACTIVE,
                            false)
                    .apply();
            org.dslul.openboard.inputmethod.latin.GhostEngine.setCombatModeActive(false);
        }
        // Custom-chars, Dịch và Funny Mode chỉ "sống" khi còn Premium; runUnlockedAction
        // đã tự xử lý việc hiện ad-gate khi user bật lại trong Settings.
    }

    private void setupTranslationPremiumPref() {
        final Preference pref = findPreference("pref_enable_translation");
        if (pref == null) {
            return;
        }
        pref.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(final Preference preference, final Object newValue) {
                final boolean enabled = Boolean.TRUE.equals(newValue);
                if (!enabled) {
                    preference.getSharedPreferences().edit()
                            .putBoolean(preference.getKey(), false).apply();
                    return true; // tắt thì cho tắt ngay
                }
                final Activity activity = getActivity();
                if (activity == null) {
                    return false;
                }
                return mMonetization.runUnlockedAction(activity, preference, new Runnable() {
                    @Override
                    public void run() {
                        // Dịch thuật dùng đa-engine cloud — không cần tải gói nào.
                        // Mở khoá xong là bật được ngay.
                        preference.getSharedPreferences().edit()
                                .putBoolean(preference.getKey(), true).apply();
                    }
                });
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        final ActionBar actionBar = getActivity().getActionBar();
        final CharSequence screenTitle = getPreferenceScreen().getTitle();
        if (actionBar != null && screenTitle != null) {
            actionBar.setTitle(screenTitle);
        }
    }

    @Override
    public View onCreateView(final android.view.LayoutInflater inflater, final ViewGroup container,
            final Bundle savedInstanceState) {
        final View view = super.onCreateView(inflater, container, savedInstanceState);
        if (view != null) {
            view.setBackgroundColor(getResources().getColor(R.color.cmkey_settings_canvas));
        }
        return view;
    }

    @Override
    public void onViewCreated(final View view, final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        final ListView list = view.findViewById(android.R.id.list);
        mSettingsList = list;
        if (list == null) {
            return;
        }
        final float density = getResources().getDisplayMetrics().density;
        final int horizontalPadding = Math.round(16 * density);
        list.setBackgroundColor(getResources().getColor(R.color.cmkey_settings_canvas));
        list.setDivider(null);
        list.setDividerHeight(Math.round(2 * density));
        list.setPadding(horizontalPadding, Math.round(8 * density), horizontalPadding,
                Math.round(16 * density));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.post(new Runnable() {
            @Override
            public void run() {
                styleVisiblePreferenceRows(list);
            }
        });
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(final android.widget.AbsListView view, final int state) {
                // Row backgrounds are refreshed below as recycled preference views appear.
            }

            @Override
            public void onScroll(final android.widget.AbsListView view, final int firstVisible,
                    final int visibleCount, final int totalCount) {
                styleVisiblePreferenceRows(list);
            }
        });
    }

    private void styleVisiblePreferenceRows(final ListView list) {
        final int first = list.getFirstVisiblePosition();
        for (int i = 0; i < list.getChildCount(); i++) {
            final View row = list.getChildAt(i);
            final Object item = list.getAdapter() == null ? null
                    : list.getAdapter().getItem(first + i);
            if (!(item instanceof Preference)) {
                continue;
            }
            // Every main Settings entry is an independent Gboard-style card.
            // Keep the 2dp ListView gap, but always round all four corners.
            row.setBackgroundResource(R.drawable.bg_settings_item_single);
        }
    }

    private void refreshSettingsRows() {
        if (mSettingsList != null) {
            mSettingsList.post(new Runnable() {
                @Override
                public void run() {
                    styleVisiblePreferenceRows(mSettingsList);
                }
            });
        }
    }

    @Override
    public void onCreateOptionsMenu(final Menu menu, final MenuInflater inflater) {
        if (FeedbackUtils.isHelpAndFeedbackFormSupported()) {
            menu.add(NO_MENU_GROUP, MENU_HELP_AND_FEEDBACK /* itemId */,
                    MENU_HELP_AND_FEEDBACK /* order */, R.string.help_and_feedback);
        }
        final int aboutResId = FeedbackUtils.getAboutKeyboardTitleResId();
        if (aboutResId != 0) {
            menu.add(NO_MENU_GROUP, MENU_ABOUT /* itemId */, MENU_ABOUT /* order */, aboutResId);
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final Activity activity = getActivity();
        if (!isUserSetupComplete(activity)) {
            // If setup is not complete, it's not safe to launch Help or other activities
            // because they might go to the Play Store.  See b/19866981.
            return true;
        }
        final int itemId = item.getItemId();
        if (itemId == MENU_HELP_AND_FEEDBACK) {
            FeedbackUtils.showHelpAndFeedbackForm(activity);
            return true;
        }
        if (itemId == MENU_ABOUT) {
            final Intent aboutIntent = FeedbackUtils.getAboutKeyboardIntent(activity);
            if (aboutIntent != null) {
                startActivity(aboutIntent);
                return true;
            }
        }
        return super.onOptionsItemSelected(item);
    }

    private static boolean isUserSetupComplete(final Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return true;
        }
        return Secure.getInt(activity.getContentResolver(), "user_setup_complete", 0) != 0;
    }
}
