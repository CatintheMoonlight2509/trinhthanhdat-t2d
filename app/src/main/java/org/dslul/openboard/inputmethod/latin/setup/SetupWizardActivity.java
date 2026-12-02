/*
 * Copyright (C) 2013 The Android Open Source Project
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

package org.dslul.openboard.inputmethod.latin.setup;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.res.Resources;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.VideoView;

import org.dslul.openboard.inputmethod.latin.BuildConfig;
import org.dslul.openboard.inputmethod.latin.R;
import org.dslul.openboard.inputmethod.latin.settings.SettingsActivity;
import org.dslul.openboard.inputmethod.latin.utils.LeakGuardHandlerWrapper;
import org.dslul.openboard.inputmethod.latin.utils.UncachedInputMethodManagerUtils;

import java.util.ArrayList;

import javax.annotation.Nonnull;

// TODO: Use Fragment to implement welcome screen and setup steps.
public final class SetupWizardActivity extends Activity implements View.OnClickListener {
    static final String TAG = SetupWizardActivity.class.getSimpleName();

    // For debugging purpose.
    private static final boolean FORCE_TO_SHOW_WELCOME_SCREEN = false;
    private static final boolean ENABLE_WELCOME_VIDEO = false;

    private InputMethodManager mImm;

    private View mSetupWizard;
    private View mWelcomeScreen;
    private View mSetupScreen;
    private Uri mWelcomeVideoUri;
    private VideoView mWelcomeVideoView;
    private ImageView mWelcomeImageView;
    private View mActionStart;
    private View mActionNext;
    private TextView mStep1Bullet;
    private TextView mActionFinish;
    private SetupStepGroup mSetupStepGroup;
    private static final String STATE_STEP = "step";
    private int mStepNumber;
    private boolean mNeedsToAdjustStepNumberToSystemState;
    private static final int STEP_WELCOME = 0;
    private static final int STEP_1 = 1;
    private static final int STEP_2 = 2;
    private static final int STEP_3 = 3;
    private static final int STEP_4 = 4;
    private static final int STEP_LAUNCHING_IME_SETTINGS = 5;
    private static final int STEP_BACK_FROM_IME_SETTINGS = 6;

    private SettingsPoolingHandler mHandler;

    private static final class SettingsPoolingHandler
            extends LeakGuardHandlerWrapper<SetupWizardActivity> {
        private static final int MSG_POLLING_IME_SETTINGS = 0;
        private static final long IME_SETTINGS_POLLING_INTERVAL = 200;

        private final InputMethodManager mImmInHandler;

        public SettingsPoolingHandler(@Nonnull final SetupWizardActivity ownerInstance,
                final InputMethodManager imm) {
            super(ownerInstance);
            mImmInHandler = imm;
        }

        @Override
        public void handleMessage(final Message msg) {
            final SetupWizardActivity setupWizardActivity = getOwnerInstance();
            if (setupWizardActivity == null) {
                return;
            }
            switch (msg.what) {
            case MSG_POLLING_IME_SETTINGS:
                if (UncachedInputMethodManagerUtils.isThisImeEnabled(setupWizardActivity,
                        mImmInHandler)) {
                    setupWizardActivity.invokeSetupWizardOfThisIme();
                    return;
                }
                startPollingImeSettings();
                break;
            }
        }

        public void startPollingImeSettings() {
            sendMessageDelayed(obtainMessage(MSG_POLLING_IME_SETTINGS),
                    IME_SETTINGS_POLLING_INTERVAL);
        }

        public void cancelPollingImeSettings() {
            removeMessages(MSG_POLLING_IME_SETTINGS);
        }
    }

    static final String PREF_APP_UI_LANGUAGE = "pref_app_ui_language";

    @Override
    protected void attachBaseContext(final android.content.Context newBase) {
        final android.content.SharedPreferences prefs =
                org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils.getSharedPreferences(newBase);
        final String lang = prefs.getString(PREF_APP_UI_LANGUAGE, "system");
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
            locale = new java.util.Locale(lang);
        }
        java.util.Locale.setDefault(locale);
        final android.content.res.Configuration configuration = context.getResources().getConfiguration();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            configuration.setLocales(new android.os.LocaleList(locale));
        } else {
            configuration.locale = locale;
        }
        return context.createConfigurationContext(configuration);
    }

    private void setUiLanguage(final String lang) {
        final android.content.SharedPreferences prefs =
                org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils.getSharedPreferences(this);
        prefs.edit().putString(PREF_APP_UI_LANGUAGE, lang).apply();
        recreate();
    }

    private void highlightSelectedLanguage(final TextView langVi, final TextView langEn) {
        final int selected = 0xFFD32F2F; // đỏ cho ngôn ngữ đang dùng
        final int unselected = 0xFF000000; // đen cho ngôn ngữ còn lại
        // Dựa vào locale thực tế đang áp dụng (đã set ở attachBaseContext) để đúng cả khi lựa chọn là "system".
        final boolean isVietnamese = "vi".equals(java.util.Locale.getDefault().getLanguage());
        if (langVi != null) {
            langVi.setTextColor(isVietnamese ? selected : unselected);
        }
        if (langEn != null) {
            langEn.setTextColor(isVietnamese ? unselected : selected);
        }
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        setTheme(android.R.style.Theme_Translucent_NoTitleBar);
        super.onCreate(savedInstanceState);

        mImm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        mHandler = new SettingsPoolingHandler(this, mImm);

        setContentView(R.layout.setup_wizard);
        mSetupWizard = findViewById(R.id.setup_wizard);

        final TextView langVi = findViewById(R.id.setup_lang_vi);
        final TextView langEn = findViewById(R.id.setup_lang_en);
        if (langVi != null) {
            langVi.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(final View view) { setUiLanguage("vi"); }
            });
        }
        if (langEn != null) {
            langEn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(final View view) { setUiLanguage("en"); }
            });
        }
        highlightSelectedLanguage(langVi, langEn);

        if (savedInstanceState == null) {
            mStepNumber = determineSetupStepNumberFromLauncher();
        } else {
            mStepNumber = savedInstanceState.getInt(STATE_STEP);
        }

        final String applicationName = getResources().getString(getApplicationInfo().labelRes);
        mWelcomeScreen = findViewById(R.id.setup_welcome_screen);
        final TextView welcomeTitle = findViewById(R.id.setup_welcome_title);
        welcomeTitle.setText(getString(R.string.setup_welcome_title, applicationName));

        mSetupScreen = findViewById(R.id.setup_steps_screen);
        final TextView stepsTitle = findViewById(R.id.setup_title);
        stepsTitle.setText(getString(R.string.setup_steps_title, applicationName));

        final SetupStepIndicatorView indicatorView =
                findViewById(R.id.setup_step_indicator);
        mSetupStepGroup = new SetupStepGroup(indicatorView);

        mStep1Bullet = findViewById(R.id.setup_step1_bullet);
        mStep1Bullet.setOnClickListener(this);
        final SetupStep step1 = new SetupStep(STEP_1, applicationName,
                mStep1Bullet, findViewById(R.id.setup_step1),
                R.string.setup_step1_title, R.string.setup_step1_instruction,
                R.string.setup_step1_finished_instruction, R.drawable.ic_setup_step1,
                R.string.setup_step1_action);
        final SettingsPoolingHandler handler = mHandler;
        step1.setAction(new Runnable() {
            @Override
            public void run() {
                invokeLanguageAndInputSettings();
                handler.startPollingImeSettings();
            }
        });
        mSetupStepGroup.addStep(step1);

        final SetupStep step2 = new SetupStep(STEP_2, applicationName,
                (TextView)findViewById(R.id.setup_step2_bullet), findViewById(R.id.setup_step2),
                R.string.setup_step2_title, R.string.setup_step2_instruction,
                0 /* finishedInstruction */, R.drawable.ic_setup_step2,
                R.string.setup_step2_action);
        step2.setAction(new Runnable() {
            @Override
            public void run() {
                invokeInputMethodPicker();
            }
        });
        mSetupStepGroup.addStep(step2);

        final SetupStep step3 = new SetupStep(STEP_3, applicationName,
                (TextView)findViewById(R.id.setup_step3_bullet), findViewById(R.id.setup_step3),
                R.string.setup_step3_title, R.string.setup_step3_instruction,
                0 /* finishedInstruction */, R.drawable.ic_setup_step3,
                0 /* actionLabel — đã xóa mục "Cấu hình ngôn ngữ khác" vì gây crash */);
        // step3.setAction() đã bị xóa: không có hành động nào được gán cho bước 3.
        mSetupStepGroup.addStep(step3);

        // Bước 4: hướng dẫn tắt Kiểm tra chính tả của Android (bỏ gạch chân đỏ + popup).
        final SetupStep step4 = new SetupStep(STEP_4, applicationName,
                (TextView)findViewById(R.id.setup_step4_bullet), findViewById(R.id.setup_step4),
                R.string.setup_step4_title, R.string.setup_step4_instruction,
                0 /* finishedInstruction */, R.drawable.ic_setup_step1,
                R.string.setup_step4_action);
        step4.setAction(new Runnable() {
            @Override
            public void run() {
                invokeSpellCheckerSettings();
            }
        });
        mSetupStepGroup.addStep(step4);

        mWelcomeVideoUri = null;
        final VideoView welcomeVideoView = findViewById(R.id.setup_welcome_video);
        welcomeVideoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(final MediaPlayer mp) {
                // Now VideoView has been laid-out and ready to play, remove background of it to
                // reveal the video.
                welcomeVideoView.setBackgroundResource(0);
                mp.setLooping(true);
            }
        });
        welcomeVideoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(final MediaPlayer mp, final int what, final int extra) {
                Log.e(TAG, "Playing welcome video causes error: what=" + what + " extra=" + extra);
                hideWelcomeVideoAndShowWelcomeImage();
                return true;
            }
        });
        mWelcomeVideoView = welcomeVideoView;
        mWelcomeImageView = findViewById(R.id.setup_welcome_image);

        mActionStart = findViewById(R.id.setup_start_label);
        mActionStart.setOnClickListener(this);
        mActionNext = findViewById(R.id.setup_next);
        mActionNext.setOnClickListener(this);
        mActionFinish = findViewById(R.id.setup_finish);
        mActionFinish.setCompoundDrawablesRelativeWithIntrinsicBounds(getResources().getDrawable(R.drawable.ic_setup_finish),
                                                        null, null, null);
        mActionFinish.setOnClickListener(this);

        // Vùng "extra" của từng card (id lặp trong 3 include → dùng scoped findViewById).
        final View step1View = findViewById(R.id.setup_step1);
        final View step2View = findViewById(R.id.setup_step2);
        final View step3View = findViewById(R.id.setup_step3);
        if (step1View != null) {
            final View extra = step1View.findViewById(R.id.setup_extra_disclaimer);
            if (extra != null) extra.setVisibility(View.VISIBLE);
        }
        if (step2View != null) {
            final View extra = step2View.findViewById(R.id.setup_extra_ylite);
            if (extra != null) extra.setVisibility(View.VISIBLE);
        }
        if (step3View != null) {
            final View extra = step3View.findViewById(R.id.setup_extra_translate_hint);
            if (extra != null) extra.setVisibility(View.VISIBLE);
        }
        // Bước 4 ("QUAN TRỌNG"): căn giữa riêng tiêu đề của bước này (style chung căn trái cho
        // các bước 1-3), không đụng style dùng chung.
        final View step4View = findViewById(R.id.setup_step4);
        if (step4View != null) {
            final TextView step4Title = step4View.findViewById(R.id.setup_step_title);
            if (step4Title != null) step4Title.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            // Dòng hướng dẫn bước 4 to hơn chút so với các bước khác (14sp -> 16sp) cho dễ đọc.
            final TextView step4Instruction = step4View.findViewById(R.id.setup_step_instruction);
            if (step4Instruction != null) {
                step4Instruction.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
            }
            // Khung "Sắp ra mắt" là bề mặt quảng bá, không hiện ở APK share không quảng cáo.
            if (!BuildConfig.BUILD_TYPE.equals("share")) {
                final View extra = step4View.findViewById(R.id.setup_extra_update);
                if (extra != null) extra.setVisibility(View.VISIBLE);
            }
        }
    }

    @Override
    public void onClick(final View v) {
        if (v == mActionFinish) {
            finish();
            return;
        }
        final int currentStep = determineSetupStepNumber();
        final int nextStep;
        if (v == mActionStart) {
            nextStep = STEP_1;
        } else if (v == mActionNext) {
            nextStep = mStepNumber + 1;
        } else if (v == mStep1Bullet && currentStep == STEP_2) {
            nextStep = STEP_1;
        } else {
            nextStep = mStepNumber;
        }
        if (mStepNumber != nextStep) {
            mStepNumber = nextStep;
            updateSetupStepView();
        }
    }

    void invokeSetupWizardOfThisIme() {
        final Intent intent = new Intent();
        intent.setClass(this, SetupWizardActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
        mNeedsToAdjustStepNumberToSystemState = true;
    }

    private void invokeSettingsOfThisIme() {
        final Intent intent = new Intent();
        intent.setClass(this, SettingsActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.putExtra(SettingsActivity.EXTRA_ENTRY_KEY,
                SettingsActivity.EXTRA_ENTRY_VALUE_APP_ICON);
        startActivity(intent);
    }

    void invokeLanguageAndInputSettings() {
        final Intent intent = new Intent();
        intent.setAction(Settings.ACTION_INPUT_METHOD_SETTINGS);
        intent.addCategory(Intent.CATEGORY_DEFAULT);
        startActivity(intent);
        mNeedsToAdjustStepNumberToSystemState = true;
    }

    void invokeInputMethodPicker() {
        // Invoke input method picker.
        mImm.showInputMethodPicker();
        mNeedsToAdjustStepNumberToSystemState = true;
    }

    void invokeSubtypeEnablerOfThisIme() {
        final InputMethodInfo imi =
                UncachedInputMethodManagerUtils.getInputMethodInfoOf(getPackageName(), mImm);
        if (imi == null) {
            return;
        }
        final Intent intent = new Intent();
        intent.setAction(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS);
        intent.addCategory(Intent.CATEGORY_DEFAULT);
        intent.putExtra(Settings.EXTRA_INPUT_METHOD_ID, imi.getId());
        startActivity(intent);
    }

    // Mở màn Cài đặt để người dùng tự tắt Kiểm tra chính tả. Thử màn spell-check trực tiếp trước
    // (một số máy hỗ trợ), nếu không resolve thì mở thẳng màn Cài đặt chính để người dùng tự tìm
    // "Kiểm tra chính tả". Không dùng ACTION_INPUT_METHOD_SETTINGS vì nó mở "Bàn phím ảo có sẵn" —
    // màn đã thiết lập ở bước trước, không liên quan tới spell-check.
    void invokeSpellCheckerSettings() {
        final String[] actions = {
                "android.settings.SPELL_CHECKERS_SETTINGS",
                Settings.ACTION_SETTINGS
        };
        for (final String action : actions) {
            final Intent intent = new Intent(action);
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            if (intent.resolveActivity(getPackageManager()) != null) {
                try {
                    startActivity(intent);
                    return;
                } catch (final Exception e) {
                    // Thử action kế tiếp.
                }
            }
        }
    }

    private int determineSetupStepNumberFromLauncher() {
        final int stepNumber = determineSetupStepNumber();
        if (stepNumber == STEP_1) {
            return STEP_WELCOME;
        }
        if (stepNumber == STEP_3) {
            return STEP_LAUNCHING_IME_SETTINGS;
        }
        return stepNumber;
    }

    private int determineSetupStepNumber() {
        mHandler.cancelPollingImeSettings();
        if (FORCE_TO_SHOW_WELCOME_SCREEN) {
            return STEP_1;
        }
        if (!UncachedInputMethodManagerUtils.isThisImeEnabled(this, mImm)) {
            return STEP_1;
        }
        if (!UncachedInputMethodManagerUtils.isThisImeCurrent(this, mImm)) {
            return STEP_2;
        }
        return STEP_3;
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_STEP, mStepNumber);
    }

    @Override
    protected void onRestoreInstanceState(final Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        mStepNumber = savedInstanceState.getInt(STATE_STEP);
    }

    private static boolean isInSetupSteps(final int stepNumber) {
        return stepNumber >= STEP_1 && stepNumber <= STEP_4;
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Probably the setup wizard has been invoked from "Recent" menu. The setup step number
        // needs to be adjusted to system state, because the state (IME is enabled and/or current)
        // may have been changed.
        // Ngoại lệ STEP_4: bước này là mẹo thủ công (mở Cài đặt tắt spell-check), determineSetup
        // StepNumber() tối đa chỉ trả STEP_3 → nếu reset sẽ đá người dùng ngược về bước 3 khi họ
        // quay lại từ màn Cài đặt. Giữ nguyên STEP_4.
        if (isInSetupSteps(mStepNumber) && mStepNumber != STEP_4) {
            mStepNumber = determineSetupStepNumber();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mStepNumber == STEP_LAUNCHING_IME_SETTINGS) {
            // Prevent white screen flashing while launching settings activity.
            mSetupWizard.setVisibility(View.INVISIBLE);
            invokeSettingsOfThisIme();
            mStepNumber = STEP_BACK_FROM_IME_SETTINGS;
            return;
        }
        if (mStepNumber == STEP_BACK_FROM_IME_SETTINGS) {
            finish();
            return;
        }
        updateSetupStepView();
    }

    @Override
    public void onBackPressed() {
        if (mStepNumber == STEP_1) {
            mStepNumber = STEP_WELCOME;
            updateSetupStepView();
            return;
        }
        super.onBackPressed();
    }

    void hideWelcomeVideoAndShowWelcomeImage() {
        mWelcomeVideoView.setVisibility(View.GONE);
        mWelcomeImageView.setImageResource(R.raw.setup_welcome_image);
        mWelcomeImageView.setVisibility(View.VISIBLE);
    }

    private void showAndStartWelcomeVideo() {
        mWelcomeVideoView.setVisibility(View.VISIBLE);
        mWelcomeVideoView.setVideoURI(mWelcomeVideoUri);
        mWelcomeVideoView.start();
    }

    private void hideAndStopWelcomeVideo() {
        mWelcomeVideoView.stopPlayback();
        mWelcomeVideoView.setVisibility(View.GONE);
    }

    @Override
    protected void onPause() {
        hideAndStopWelcomeVideo();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(final boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && mNeedsToAdjustStepNumberToSystemState) {
            mNeedsToAdjustStepNumberToSystemState = false;
            mStepNumber = determineSetupStepNumber();
            updateSetupStepView();
        }
    }

    private void updateSetupStepView() {
        mSetupWizard.setVisibility(View.VISIBLE);
        final boolean welcomeScreen = (mStepNumber == STEP_WELCOME);
        mWelcomeScreen.setVisibility(welcomeScreen ? View.VISIBLE : View.GONE);
        mSetupScreen.setVisibility(welcomeScreen ? View.GONE : View.VISIBLE);
        if (welcomeScreen) {
            if (ENABLE_WELCOME_VIDEO) {
                showAndStartWelcomeVideo();
            } else {
                hideWelcomeVideoAndShowWelcomeImage();
            }
            return;
        }
        hideAndStopWelcomeVideo();
        final boolean isStepActionAlreadyDone = mStepNumber < determineSetupStepNumber();
        mSetupStepGroup.enableStep(mStepNumber, isStepActionAlreadyDone);
        // Nút "Next": hiện khi action bước hiện tại đã xong (bước 1/2), HOẶC đang ở bước 3 để sang
        // bước 4 (mẹo tắt spell-check). Bước 3 không có action nên phải mở đường sang bước 4 ở đây.
        final boolean showNext = isStepActionAlreadyDone || (mStepNumber == STEP_3);
        mActionNext.setVisibility(showNext ? View.VISIBLE : View.GONE);
        // Nút "Finished": chỉ ở bước cuối (STEP_4).
        mActionFinish.setVisibility((mStepNumber == STEP_4) ? View.VISIBLE : View.GONE);
    }

    static final class SetupStep implements View.OnClickListener {
        public final int mStepNo;
        private final View mStepView;
        private final TextView mBulletView;
        private final int mActivatedColor;
        private final int mDeactivatedColor;
        private final String mInstruction;
        private final String mFinishedInstruction;
        private final TextView mActionLabel;
        private Runnable mAction;
        private boolean mHasAction = false;  // true chỉ khi setAction() được gọi

        public SetupStep(final int stepNo, final String applicationName, final TextView bulletView,
                final View stepView, final int title, final int instruction,
                final int finishedInstruction, final int actionIcon, final int actionLabel) {
            mStepNo = stepNo;
            mStepView = stepView;
            mBulletView = bulletView;
            final Resources res = stepView.getResources();
            mActivatedColor = res.getColor(R.color.setup_text_action);
            mDeactivatedColor = res.getColor(R.color.setup_text_dark);

            final TextView titleView = mStepView.findViewById(R.id.setup_step_title);
            titleView.setText(res.getString(title, applicationName));
            mInstruction = (instruction == 0) ? null
                    : res.getString(instruction, applicationName);
            mFinishedInstruction = (finishedInstruction == 0) ? null
                    : res.getString(finishedInstruction, applicationName);

            mActionLabel = mStepView.findViewById(R.id.setup_step_action_label);
            if (actionLabel == 0) {
                // Không có action label cho step này — ẩn hẳn view để tránh NullPointerException.
                mActionLabel.setVisibility(View.GONE);
            } else {
                mActionLabel.setText(res.getString(actionLabel));
                if (actionIcon == 0) {
                    final int paddingEnd = mActionLabel.getPaddingEnd();
                    mActionLabel.setPaddingRelative(paddingEnd, 0, paddingEnd, 0);
                } else {
                    mActionLabel.setCompoundDrawablesRelativeWithIntrinsicBounds(
                            res.getDrawable(actionIcon), null, null, null);
                }
            }
        }

        public void setEnabled(final boolean enabled, final boolean isStepActionAlreadyDone) {
            mStepView.setVisibility(enabled ? View.VISIBLE : View.GONE);
            mBulletView.setTextColor(enabled ? mActivatedColor : mDeactivatedColor);
            final TextView instructionView = mStepView.findViewById(
                    R.id.setup_step_instruction);
            instructionView.setText(isStepActionAlreadyDone ? mFinishedInstruction : mInstruction);
            // Chỉ thay đổi visibility của mActionLabel nếu step này có action.
            // Nếu actionLabel = 0 (step3), mActionLabel đã được ẩn ở constructor — không override lại.
            if (mHasAction) {
                mActionLabel.setVisibility(isStepActionAlreadyDone ? View.GONE : View.VISIBLE);
            }
        }

        public void setAction(final Runnable action) {
            mHasAction = true;
            mActionLabel.setOnClickListener(this);
            mAction = action;
        }

        @Override
        public void onClick(final View v) {
            if (v == mActionLabel && mAction != null) {
                mAction.run();
                return;
            }
        }
    }

    static final class SetupStepGroup {
        private final SetupStepIndicatorView mIndicatorView;
        private final ArrayList<SetupStep> mGroup = new ArrayList<>();

        public SetupStepGroup(final SetupStepIndicatorView indicatorView) {
            mIndicatorView = indicatorView;
        }

        public void addStep(final SetupStep step) {
            mGroup.add(step);
        }

        public void enableStep(final int enableStepNo, final boolean isStepActionAlreadyDone) {
            for (final SetupStep step : mGroup) {
                step.setEnabled(step.mStepNo == enableStepNo, isStepActionAlreadyDone);
            }
            mIndicatorView.setIndicatorPosition(enableStepNo - STEP_1, mGroup.size());
        }
    }
}
