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

package org.dslul.openboard.inputmethod.latin;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build;
import android.os.Debug;
import android.os.IBinder;
import android.os.Message;
import android.os.Process;
import android.text.InputType;
import android.text.TextUtils;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.PrintWriterPrinter;
import android.util.Printer;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodSubtype;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.Manifest;
import android.content.pm.PackageManager;

import org.dslul.openboard.inputmethod.accessibility.AccessibilityUtils;
import org.dslul.openboard.inputmethod.annotations.UsedForTesting;
import org.dslul.openboard.inputmethod.compat.EditorInfoCompatUtils;
import org.dslul.openboard.inputmethod.compat.ViewOutlineProviderCompatUtils;
import org.dslul.openboard.inputmethod.compat.ViewOutlineProviderCompatUtils.InsetsUpdater;
import org.dslul.openboard.inputmethod.dictionarypack.DictionaryPackConstants;
import org.dslul.openboard.inputmethod.event.Event;
import org.dslul.openboard.inputmethod.event.HardwareEventDecoder;
import org.dslul.openboard.inputmethod.event.HardwareKeyboardEventDecoder;
import org.dslul.openboard.inputmethod.event.InputTransaction;
import org.dslul.openboard.inputmethod.keyboard.Keyboard;
import org.dslul.openboard.inputmethod.keyboard.KeyboardActionListener;
import org.dslul.openboard.inputmethod.keyboard.KeyboardId;
import org.dslul.openboard.inputmethod.keyboard.KeyboardLayoutSet;
import org.dslul.openboard.inputmethod.keyboard.KeyboardSwitcher;
import org.dslul.openboard.inputmethod.keyboard.MainKeyboardView;
import org.dslul.openboard.inputmethod.latin.Suggest.OnGetSuggestedWordsCallback;
import org.dslul.openboard.inputmethod.latin.SuggestedWords.SuggestedWordInfo;
import org.dslul.openboard.inputmethod.latin.common.Constants;
import org.dslul.openboard.inputmethod.latin.common.CoordinateUtils;
import org.dslul.openboard.inputmethod.latin.common.InputPointers;
import org.dslul.openboard.inputmethod.latin.define.DebugFlags;
import org.dslul.openboard.inputmethod.latin.define.ProductionFlags;
import org.dslul.openboard.inputmethod.latin.inputlogic.InputLogic;
import org.dslul.openboard.inputmethod.latin.permissions.PermissionsManager;
import org.dslul.openboard.inputmethod.latin.personalization.PersonalizationHelper;
import org.dslul.openboard.inputmethod.latin.settings.Settings;
import org.dslul.openboard.inputmethod.latin.telexengine.TelexRender;
import org.dslul.openboard.inputmethod.latin.settings.SettingsActivity;
import org.dslul.openboard.inputmethod.latin.settings.PremiumUnlockActivity;
import org.dslul.openboard.inputmethod.latin.settings.SettingsValues;
import org.dslul.openboard.inputmethod.latin.suggestions.SuggestionStripView;
import org.dslul.openboard.inputmethod.latin.suggestions.SuggestionStripViewAccessor;
import org.dslul.openboard.inputmethod.latin.touchinputconsumer.GestureConsumer;
import org.dslul.openboard.inputmethod.latin.utils.ApplicationUtils;
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils;
import org.dslul.openboard.inputmethod.latin.utils.DialogUtils;
import org.dslul.openboard.inputmethod.latin.utils.InputTypeUtils;
import org.dslul.openboard.inputmethod.latin.utils.IntentUtils;
import org.dslul.openboard.inputmethod.latin.utils.JniUtils;
import org.dslul.openboard.inputmethod.latin.utils.LeakGuardHandlerWrapper;
import org.dslul.openboard.inputmethod.latin.utils.StatsUtils;
import org.dslul.openboard.inputmethod.latin.utils.StatsUtilsManager;
import org.dslul.openboard.inputmethod.latin.utils.SubtypeLocaleUtils;
import org.dslul.openboard.inputmethod.latin.utils.ViewLayoutUtils;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;

import static org.dslul.openboard.inputmethod.latin.common.Constants.ImeOption.FORCE_ASCII;
import static org.dslul.openboard.inputmethod.latin.common.Constants.ImeOption.NO_MICROPHONE;
import static org.dslul.openboard.inputmethod.latin.common.Constants.ImeOption.NO_MICROPHONE_COMPAT;

/**
 * Input method implementation for Qwerty'ish keyboard.
 */
public class LatinIME extends InputMethodService implements KeyboardActionListener,
        SuggestionStripView.Listener, SuggestionStripViewAccessor,
        DictionaryFacilitator.DictionaryInitializationListener,
        PermissionsManager.PermissionsResultCallback,
        TranslationManager.TranslationResultListener {
    static final String TAG = LatinIME.class.getSimpleName();
    private static final boolean TRACE = false;

    private static final int EXTENDED_TOUCHABLE_REGION_HEIGHT = 100;
    private static final int PERIOD_FOR_AUDIO_AND_HAPTIC_FEEDBACK_IN_KEY_REPEAT = 2;
    private static final int PENDING_IMS_CALLBACK_DURATION_MILLIS = 800;
    static final long DELAY_WAIT_FOR_DICTIONARY_LOAD_MILLIS = TimeUnit.SECONDS.toMillis(2);
    static final long DELAY_DEALLOCATE_MEMORY_MILLIS = TimeUnit.SECONDS.toMillis(10);

    /**
     * Exact set of Euro/special characters supported by the Euro Pane layout.
     * Contains precisely the lowercase, uppercase, and punctuation forms.
     * NOTE: Uppercase of ß is ẞ (U+1E9E), NOT "SS" — using "SS" would cause
     * regular ASCII 'S' to bypass TelexEngine, corrupting Vietnamese input.
     */
    private static final String EURO_CHARS_EXACT =
            "äëïöüÿœæãõçñßåøáéíąęěůýćčďðłńňřśšșťțþ" +
            "ÄËÏÖÜŸŒÆÃÕÇÑẞÅØÁÉÍĄĘĚŮÝĆČĎÐŁŃŇŘŚŠȘŤȚÞ" +
            "¡¿";

    /**
     * A broadcast intent action to hide the software keyboard.
     */
    static final String ACTION_HIDE_SOFT_INPUT = BuildConfig.HIDE_SOFT_INPUT_ACTION;

    /**
     * A custom permission for external apps to send {@link #ACTION_HIDE_SOFT_INPUT}.
     */
    static final String PERMISSION_HIDE_SOFT_INPUT = BuildConfig.HIDE_SOFT_INPUT_ACTION;

    /**
     * The name of the scheme used by the Package Manager to warn of a new package installation,
     * replacement or removal.
     */
    private static final String SCHEME_PACKAGE = "package";

    final Settings mSettings;
    private final DictionaryFacilitator mDictionaryFacilitator =
            DictionaryFacilitatorProvider.getDictionaryFacilitator(
                    false /* isNeededForSpellChecking */);
    final InputLogic mInputLogic = new InputLogic(this /* LatinIME */,
            this /* SuggestionStripViewAccessor */, mDictionaryFacilitator);
    // We expect to have only one decoder in almost all cases, hence the default capacity of 1.
    // If it turns out we need several, it will get grown seamlessly.
    final SparseArray<HardwareEventDecoder> mHardwareEventDecoders = new SparseArray<>(1);

    // TODO: Move these {@link View}s to {@link KeyboardSwitcher}.
    private View mInputView;
    private InsetsUpdater mInsetsUpdater;
    private SuggestionStripView mSuggestionStripView;
    // Chiều cao vùng điều hướng do hệ thống sở hữu (navigation/caption bar), tính từ WindowInsets.
    // Được set trong setInputView, dùng một lần cho padding + onComputeInsets; = 0 trên máy
    // không báo vùng này (ví dụ một số MIUI), giữ nguyên hành vi cũ.
    private int mNavBarInset = 0;
    // Inset trái/phải khi xoay ngang: CHỈ nav bar (3 nút / gesture pill). Camera cutout
    // KHÔNG tính — nó ở giữa cạnh, bàn phím neo đáy không chạm; gộp vào chỉ làm hụt dải đó.
    private int mSideInsetLeft = 0;
    private int mSideInsetRight = 0;
    // Khoá cache safe-area của phiên hiện tại = package app đang nhập + chiều xoay.
    // Mỗi lần mở bàn phím lên (onStartInputView) khoá được tính lại, padding được mồi
    // từ cache để khung đầu tiên đã đúng, rồi insets thật về sẽ ghi đè + cập nhật cache.
    private String mSafeAreaKey = null;
    // Đã nhận ít nhất một lần dispatch insets cho khoá hiện tại hay chưa. Chỉ mồi từ
    // cache khi CHƯA nhận — insets thật (kể cả bằng 0, trường hợp app landscape ẩn hẳn
    // thanh điều hướng) luôn được ưu tiên.
    private boolean mSafeAreaInsetsDelivered = false;
    // Giá trị lớn nhất đã THẬT SỰ thấy trong phiên này, cho khoá này. Dùng để phân biệt
    // hai kiểu "inset = 0": app thật sự không có thanh điều hướng (chưa bao giờ thấy ≠ 0
    // → tôn trọng 0) và MIUI ngừng dispatch giữa phiên (đã từng thấy ≠ 0 → giữ giá trị cũ).
    private int mSessionMaxBottom = 0;
    private int mSessionMaxLeft = 0;
    private int mSessionMaxRight = 0;

    private RichInputMethodManager mRichImm;
    @UsedForTesting final KeyboardSwitcher mKeyboardSwitcher;
    private final SubtypeState mSubtypeState = new SubtypeState();
    private EmojiAltPhysicalKeyDetector mEmojiAltPhysicalKeyDetector;
    private StatsUtilsManager mStatsUtilsManager;
    // Working variable for {@link #startShowingInputView()} and
    // {@link #onEvaluateInputViewShown()}.
    private boolean mIsExecutingStartShowingInputView;

    // Set to true when pref_show_number_row or pref_show_hints changes while keyboard is hidden.
    // Forces a full keyboard reload the next time onStartInputViewInternal() is called.
    private volatile boolean mKeyboardLayoutNeedsReload = false;

    // Object for reacting to adding/removing a dictionary pack.
    private final BroadcastReceiver mDictionaryPackInstallReceiver =
            new DictionaryPackInstallBroadcastReceiver(this);

    private final BroadcastReceiver mDictionaryDumpBroadcastReceiver =
            new DictionaryDumpBroadcastReceiver(this);

    final static class HideSoftInputReceiver extends BroadcastReceiver {
        private final InputMethodService mIms;

        public HideSoftInputReceiver(InputMethodService ims) {
            mIms = ims;
        }

        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (ACTION_HIDE_SOFT_INPUT.equals(action)) {
                mIms.requestHideSelf(0 /* flags */);
            } else {
                Log.e(TAG, "Unexpected intent " + intent);
            }
        }
    }
    final HideSoftInputReceiver mHideSoftInputReceiver = new HideSoftInputReceiver(this);

    final static class RestartAfterDeviceUnlockReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            // Restart the keyboard if credential encrypted storage is unlocked. This reloads the
            // dictionary and other data from credential-encrypted storage (with the onCreate()
            // method).
            if (Intent.ACTION_USER_UNLOCKED.equals(action)) {
                final int myPid = Process.myPid();
                Log.i(TAG, "Killing my process: pid=" + myPid);
                Process.killProcess(myPid);
            } else {
                Log.e(TAG, "Unexpected intent " + intent);
            }
        }
    }
    final RestartAfterDeviceUnlockReceiver mRestartAfterDeviceUnlockReceiver = new RestartAfterDeviceUnlockReceiver();

    private AlertDialog mOptionsDialog;
    private AlertDialog mTranslationConsentDialog;
    private android.app.Dialog mFormattingDialog;
    private CharSequence mFormattingSelection;
    private int mFormattingSelectionStart = -1;
    private int mFormattingSelectionEnd = -1;
    private String mPendingPremiumFeature;
    private String mPendingPremiumPopupMode;

    private static final String PREF_ENABLE_TRANSLATION = "pref_enable_translation";
    private static final String PREF_TRANSLATION_ONLINE_CONSENT = "pref_translation_online_consent";
    /** User opt-in controlling whether the Funny Mode toolbar icon is shown. */
    private static final String PREF_ENABLE_FUNNY_MODE = "pref_enable_funny_mode";
    /** Runtime toggle controlling whether Funny Mode is currently active. */
    private static final String PREF_FUNNY_MODE_ACTIVE = PremiumGate.PREF_FUNNY_MODE_ACTIVE;

    private final Runnable mPremiumExpiryRunnable = new Runnable() {
        @Override
        public void run() {
            handlePremiumExpiry();
        }
    };

    private final boolean mIsHardwareAcceleratedDrawingEnabled;

    private GestureConsumer mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;

    private final ClipboardHistoryManager mClipboardHistoryManager = new ClipboardHistoryManager(this);

    // Voice input via SpeechRecognizer
    private SpeechRecognizer mSpeechRecognizer;
    private Intent mSpeechIntent;
    private boolean mIsVoiceInputForTranslation = false;
    // true khi đang thực sự thu âm (dùng để cancel đúng lúc và cập nhật UI)
    private boolean mIsListening = false;
    private static final long VOICE_INPUT_TIMEOUT_MS = 10_000L; // 10 giây tự ngắt
    // Push-to-Talk: SpeechRecognizer của Android cần một khoảng trễ để tổng hợp đuôi câu
    // sau khi ngừng nói. Nếu gọi stopListening() ngay lúc nhấc tay, engine "nuốt" luôn kết
    // quả (nhất là câu ngắn). Vì vậy khi nhả nút, ta đợi mốc này rồi mới dừng.
    private static final long VOICE_STOP_DELAY_MS = 800L;
    private static final int  MAX_VOICE_RETRY = 2;              // Số lần thử lại tối đa khi bị platform hủy mic

    /** Flash delay (ms) khi tap 1 chip ngôn ngữ trong picker — giữ chip sáng
     *  vừa đủ để user nhận biết "vừa chọn cái này" trước khi đóng dialog. */
    private static final long FLASH_PICK_DELAY_MS = 200L;
    private int mVoiceInputRetryCount = 0;
    // Push-to-Talk: true trong lúc ngón tay còn giữ nút mic. Mọi auto-retry sau lỗi
    // chỉ được phép chạy khi cờ này còn true — tránh việc engine báo lỗi sau khi tay
    // đã nhả rồi tự bật lại mic (gây "treo mic"/thu âm ngoài ý muốn).
    private boolean mVoiceButtonHeld = false;
    private String mLastPartialVoiceResult = null; // fallback for single-word ERROR_NO_MATCH
    private final Runnable mVoiceInputTimeoutRunnable = () -> {
        if (mIsListening) {
            mIsListening = false;
            if (mSpeechRecognizer != null) {
                Log.w(TAG, "Voice input timeout — calling stopListening()");
                mSpeechRecognizer.stopListening();
            }
        }
    };
    // Chạy sau VOICE_STOP_DELAY_MS kể từ khi nhấc tay: mới thực sự dừng recognizer,
    // để engine kịp trả về onResults() thay vì bị cắt ngang.
    private final Runnable mVoiceStopRunnable = () -> {
        mIsListening = false;
        if (mSpeechRecognizer != null) {
            mSpeechRecognizer.stopListening();
        }
        if (hasSuggestionStripView()) {
            mSuggestionStripView.resetMicState();
        }
    };

    public final UIHandler mHandler = new UIHandler(this);

    public static final class UIHandler extends LeakGuardHandlerWrapper<LatinIME> {
        private static final int MSG_UPDATE_SHIFT_STATE = 0;
        private static final int MSG_PENDING_IMS_CALLBACK = 1;
        private static final int MSG_UPDATE_SUGGESTION_STRIP = 2;
        private static final int MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP = 3;
        private static final int MSG_RESUME_SUGGESTIONS = 4;
        private static final int MSG_REOPEN_DICTIONARIES = 5;
        private static final int MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED = 6;
        private static final int MSG_RESET_CACHES = 7;
        private static final int MSG_WAIT_FOR_DICTIONARY_LOAD = 8;
        private static final int MSG_DEALLOCATE_MEMORY = 9;
        private static final int MSG_RESUME_SUGGESTIONS_FOR_START_INPUT = 10;
        private static final int MSG_SWITCH_LANGUAGE_AUTOMATICALLY = 11;
        private static final int MSG_UPDATE_CLIPBOARD_PINNED_CLIPS = 12;
        // Update this when adding new messages
        private static final int MSG_LAST = MSG_UPDATE_CLIPBOARD_PINNED_CLIPS;

        private static final int ARG1_NOT_GESTURE_INPUT = 0;
        private static final int ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT = 1;
        private static final int ARG1_SHOW_GESTURE_FLOATING_PREVIEW_TEXT = 2;
        private static final int ARG2_UNUSED = 0;
        private static final int ARG1_TRUE = 1;

        private int mDelayInMillisecondsToUpdateSuggestions;
        private int mDelayInMillisecondsToUpdateShiftState;

        public UIHandler(@Nonnull final LatinIME ownerInstance) {
            super(ownerInstance);
        }

        public void onCreate() {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            final Resources res = latinIme.getResources();
            mDelayInMillisecondsToUpdateSuggestions = res.getInteger(
                    R.integer.config_delay_in_milliseconds_to_update_suggestions);
            mDelayInMillisecondsToUpdateShiftState = res.getInteger(
                    R.integer.config_delay_in_milliseconds_to_update_shift_state);
        }

        @Override
        public void handleMessage(final Message msg) {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            final KeyboardSwitcher switcher = latinIme.mKeyboardSwitcher;
            switch (msg.what) {
                case MSG_UPDATE_SUGGESTION_STRIP:
                    cancelUpdateSuggestionStrip();
                    latinIme.mInputLogic.performUpdateSuggestionStripSync(
                            latinIme.mSettings.getCurrent(), msg.arg1 /* inputStyle */);
                    break;
                case MSG_UPDATE_SHIFT_STATE:
                    switcher.requestUpdatingShiftState(latinIme.getCurrentAutoCapsState(),
                            latinIme.getCurrentRecapitalizeState());
                    break;
                case MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP:
                    if (msg.arg1 == ARG1_NOT_GESTURE_INPUT) {
                        final SuggestedWords suggestedWords = (SuggestedWords) msg.obj;
                        latinIme.showSuggestionStrip(suggestedWords);
                    } else {
                        latinIme.showGesturePreviewAndSuggestionStrip((SuggestedWords) msg.obj,
                                msg.arg1 == ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT);
                    }
                    break;
                case MSG_RESUME_SUGGESTIONS:
                    latinIme.mInputLogic.restartSuggestionsOnWordTouchedByCursor(
                            latinIme.mSettings.getCurrent(), false /* forStartInput */,
                            latinIme.mKeyboardSwitcher.getCurrentKeyboardScriptId());
                    break;
                case MSG_RESUME_SUGGESTIONS_FOR_START_INPUT:
                    latinIme.mInputLogic.restartSuggestionsOnWordTouchedByCursor(
                            latinIme.mSettings.getCurrent(), true /* forStartInput */,
                            latinIme.mKeyboardSwitcher.getCurrentKeyboardScriptId());
                    break;
                case MSG_REOPEN_DICTIONARIES:
                    // We need to re-evaluate the currently composing word in case the script has
                    // changed.
                    postWaitForDictionaryLoad();
                    latinIme.resetDictionaryFacilitatorIfNecessary();
                    break;
                case MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED:
                    final SuggestedWords suggestedWords = (SuggestedWords) msg.obj;
                    latinIme.mInputLogic.onUpdateTailBatchInputCompleted(
                            latinIme.mSettings.getCurrent(),
                            suggestedWords, latinIme.mKeyboardSwitcher);
                    latinIme.onTailBatchInputResultShown(suggestedWords);
                    break;
                case MSG_RESET_CACHES:
                    final SettingsValues settingsValues = latinIme.mSettings.getCurrent();
                    if (latinIme.mInputLogic.retryResetCachesAndReturnSuccess(
                            msg.arg1 == ARG1_TRUE /* tryResumeSuggestions */,
                            msg.arg2 /* remainingTries */, this /* handler */)) {
                        // If we were able to reset the caches, then we can reload the keyboard.
                        // Otherwise, we'll do it when we can.
                        latinIme.mKeyboardSwitcher.loadKeyboard(latinIme.getCurrentInputEditorInfo(),
                                settingsValues, latinIme.getCurrentAutoCapsState(),
                                latinIme.getCurrentRecapitalizeState());
                    }
                    break;
                case MSG_WAIT_FOR_DICTIONARY_LOAD:
                    Log.i(TAG, "Timeout waiting for dictionary load");
                    break;
                case MSG_DEALLOCATE_MEMORY:
                    latinIme.deallocateMemory();
                    break;
                case MSG_SWITCH_LANGUAGE_AUTOMATICALLY:
                    latinIme.switchLanguage((InputMethodSubtype)msg.obj);
                    break;
                case MSG_UPDATE_CLIPBOARD_PINNED_CLIPS:
                    @SuppressWarnings("unchecked")
                    List<ClipboardHistoryEntry> entries = (List<ClipboardHistoryEntry>) msg.obj;
                    latinIme.mClipboardHistoryManager.onPinnedClipsAvailable(entries);
                    break;
            }
        }

        public void postUpdateSuggestionStrip(final int inputStyle) {
            sendMessageDelayed(obtainMessage(MSG_UPDATE_SUGGESTION_STRIP, inputStyle,
                    0 /* ignored */), mDelayInMillisecondsToUpdateSuggestions);
        }

        public void postReopenDictionaries() {
            sendMessage(obtainMessage(MSG_REOPEN_DICTIONARIES));
        }

        private void postResumeSuggestionsInternal(final boolean shouldDelay,
                                                   final boolean forStartInput) {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            if (!latinIme.mSettings.getCurrent().isSuggestionsEnabledPerUserSettings()) {
                return;
            }
            removeMessages(MSG_RESUME_SUGGESTIONS);
            removeMessages(MSG_RESUME_SUGGESTIONS_FOR_START_INPUT);
            final int message = forStartInput ? MSG_RESUME_SUGGESTIONS_FOR_START_INPUT
                    : MSG_RESUME_SUGGESTIONS;
            if (shouldDelay) {
                sendMessageDelayed(obtainMessage(message),
                        mDelayInMillisecondsToUpdateSuggestions);
            } else {
                sendMessage(obtainMessage(message));
            }
        }

        public void postResumeSuggestions(final boolean shouldDelay) {
            postResumeSuggestionsInternal(shouldDelay, false /* forStartInput */);
        }

        public void postResumeSuggestionsForStartInput(final boolean shouldDelay) {
            postResumeSuggestionsInternal(shouldDelay, true /* forStartInput */);
        }

        public void postResetCaches(final boolean tryResumeSuggestions, final int remainingTries) {
            removeMessages(MSG_RESET_CACHES);
            sendMessage(obtainMessage(MSG_RESET_CACHES, tryResumeSuggestions ? 1 : 0,
                    remainingTries, null));
        }

        public void postWaitForDictionaryLoad() {
            sendMessageDelayed(obtainMessage(MSG_WAIT_FOR_DICTIONARY_LOAD),
                    DELAY_WAIT_FOR_DICTIONARY_LOAD_MILLIS);
        }

        public void cancelWaitForDictionaryLoad() {
            removeMessages(MSG_WAIT_FOR_DICTIONARY_LOAD);
        }

        public boolean hasPendingWaitForDictionaryLoad() {
            return hasMessages(MSG_WAIT_FOR_DICTIONARY_LOAD);
        }

        public void cancelUpdateSuggestionStrip() {
            removeMessages(MSG_UPDATE_SUGGESTION_STRIP);
        }

        public boolean hasPendingUpdateSuggestions() {
            return hasMessages(MSG_UPDATE_SUGGESTION_STRIP);
        }

        public boolean hasPendingReopenDictionaries() {
            return hasMessages(MSG_REOPEN_DICTIONARIES);
        }

        public void postUpdateShiftState() {
            removeMessages(MSG_UPDATE_SHIFT_STATE);
            sendMessageDelayed(obtainMessage(MSG_UPDATE_SHIFT_STATE),
                    mDelayInMillisecondsToUpdateShiftState);
        }

        public void postDeallocateMemory() {
            sendMessageDelayed(obtainMessage(MSG_DEALLOCATE_MEMORY),
                    DELAY_DEALLOCATE_MEMORY_MILLIS);
        }

        public void cancelDeallocateMemory() {
            removeMessages(MSG_DEALLOCATE_MEMORY);
        }

        public boolean hasPendingDeallocateMemory() {
            return hasMessages(MSG_DEALLOCATE_MEMORY);
        }

        @UsedForTesting
        public void removeAllMessages() {
            for (int i = 0; i <= MSG_LAST; ++i) {
                removeMessages(i);
            }
        }

        public void showGesturePreviewAndSuggestionStrip(final SuggestedWords suggestedWords,
                                                         final boolean dismissGestureFloatingPreviewText) {
            removeMessages(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP);
            final int arg1 = dismissGestureFloatingPreviewText
                    ? ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT
                    : ARG1_SHOW_GESTURE_FLOATING_PREVIEW_TEXT;
            obtainMessage(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP, arg1,
                    ARG2_UNUSED, suggestedWords).sendToTarget();
        }

        public void showSuggestionStrip(final SuggestedWords suggestedWords) {
            removeMessages(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP);
            obtainMessage(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP,
                    ARG1_NOT_GESTURE_INPUT, ARG2_UNUSED, suggestedWords).sendToTarget();
        }

        public void showTailBatchInputResult(final SuggestedWords suggestedWords) {
            obtainMessage(MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED, suggestedWords).sendToTarget();
        }

        public void postSwitchLanguage(final InputMethodSubtype subtype) {
            obtainMessage(MSG_SWITCH_LANGUAGE_AUTOMATICALLY, subtype).sendToTarget();
        }

        public void postUpdateClipboardPinnedClips(final List<ClipboardHistoryEntry> clips) {
            obtainMessage(MSG_UPDATE_CLIPBOARD_PINNED_CLIPS, clips).sendToTarget();
        }

        // Working variables for the following methods.
        private boolean mIsOrientationChanging;
        private boolean mPendingSuccessiveImsCallback;
        private boolean mHasPendingStartInput;
        private boolean mHasPendingFinishInputView;
        private boolean mHasPendingFinishInput;
        private EditorInfo mAppliedEditorInfo;

        public void startOrientationChanging() {
            removeMessages(MSG_PENDING_IMS_CALLBACK);
            resetPendingImsCallback();
            mIsOrientationChanging = true;
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            if (latinIme.isInputViewShown()) {
                latinIme.mKeyboardSwitcher.saveKeyboardState();
            }
        }

        private void resetPendingImsCallback() {
            mHasPendingFinishInputView = false;
            mHasPendingFinishInput = false;
            mHasPendingStartInput = false;
        }

        private void executePendingImsCallback(final LatinIME latinIme, final EditorInfo editorInfo,
                                               boolean restarting) {
            if (mHasPendingFinishInputView) {
                latinIme.onFinishInputViewInternal(mHasPendingFinishInput);
            }
            if (mHasPendingFinishInput) {
                latinIme.onFinishInputInternal();
            }
            if (mHasPendingStartInput) {
                latinIme.onStartInputInternal(editorInfo, restarting);
            }
            resetPendingImsCallback();
        }

        public void onStartInput(final EditorInfo editorInfo, final boolean restarting) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the second onStartInput after orientation changed.
                mHasPendingStartInput = true;
            } else {
                if (mIsOrientationChanging && restarting) {
                    // This is the first onStartInput after orientation changed.
                    mIsOrientationChanging = false;
                    mPendingSuccessiveImsCallback = true;
                }
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, editorInfo, restarting);
                    latinIme.onStartInputInternal(editorInfo, restarting);
                }
            }
        }

        public void onStartInputView(final EditorInfo editorInfo, final boolean restarting) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)
                    && KeyboardId.equivalentEditorInfoForKeyboard(editorInfo, mAppliedEditorInfo)) {
                // Typically this is the second onStartInputView after orientation changed.
                resetPendingImsCallback();
            } else {
                if (mPendingSuccessiveImsCallback) {
                    // This is the first onStartInputView after orientation changed.
                    mPendingSuccessiveImsCallback = false;
                    resetPendingImsCallback();
                    sendMessageDelayed(obtainMessage(MSG_PENDING_IMS_CALLBACK),
                            PENDING_IMS_CALLBACK_DURATION_MILLIS);
                }
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, editorInfo, restarting);
                    latinIme.onStartInputViewInternal(editorInfo, restarting);
                    mAppliedEditorInfo = editorInfo;
                }
                cancelDeallocateMemory();
            }
        }

        public void onFinishInputView(final boolean finishingInput) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the first onFinishInputView after orientation changed.
                mHasPendingFinishInputView = true;
            } else {
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    latinIme.onFinishInputViewInternal(finishingInput);
                    mAppliedEditorInfo = null;
                }
                if (!hasPendingDeallocateMemory()) {
                    postDeallocateMemory();
                }
            }
        }

        public void onFinishInput() {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the first onFinishInput after orientation changed.
                mHasPendingFinishInput = true;
            } else {
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, null, false);
                    latinIme.onFinishInputInternal();
                }
            }
        }
    }

    static final class SubtypeState {
        private InputMethodSubtype mLastActiveSubtype;
        private boolean mCurrentSubtypeHasBeenUsed;

        public void setCurrentSubtypeHasBeenUsed() {
            mCurrentSubtypeHasBeenUsed = true;
        }

        public void switchSubtype(final IBinder token, final RichInputMethodManager richImm) {
            final InputMethodSubtype currentSubtype = richImm.getInputMethodManager()
                    .getCurrentInputMethodSubtype();
            final InputMethodSubtype lastActiveSubtype = mLastActiveSubtype;
            final boolean currentSubtypeHasBeenUsed = mCurrentSubtypeHasBeenUsed;
            if (currentSubtypeHasBeenUsed) {
                mLastActiveSubtype = currentSubtype;
                mCurrentSubtypeHasBeenUsed = false;
            }
            if (currentSubtypeHasBeenUsed
                    && richImm.checkIfSubtypeBelongsToThisImeAndEnabled(lastActiveSubtype)
                    && !currentSubtype.equals(lastActiveSubtype)) {
                richImm.setInputMethodAndSubtype(token, lastActiveSubtype);
                return;
            }
            richImm.switchToNextInputMethod(token, true /* onlyCurrentIme */);
        }
    }

    // Loading the native library eagerly to avoid unexpected UnsatisfiedLinkError at the initial
    // JNI call as much as possible.
    static {
        JniUtils.loadNativeLibrary();
    }

    public LatinIME() {
        super();
        mSettings = Settings.getInstance();
        mKeyboardSwitcher = KeyboardSwitcher.getInstance();
        mStatsUtilsManager = StatsUtilsManager.getInstance();
        mIsHardwareAcceleratedDrawingEnabled = this.enableHardwareAcceleration();
        Log.i(TAG, "Hardware accelerated drawing: " + mIsHardwareAcceleratedDrawingEnabled);
    }

    @Override
    public void onCreate() {
        Settings.init(this);
        PremiumGate.initializeFeatureDefaultsIfNeeded(this);
        schedulePremiumExpiry();
        DebugFlags.init(DeviceProtectedUtils.getSharedPreferences(this));
        RichInputMethodManager.init(this);
        mRichImm = RichInputMethodManager.getInstance();
        KeyboardSwitcher.init(this);
        AudioAndHapticFeedbackManager.init(this);
        AccessibilityUtils.init(this);
        mStatsUtilsManager.onCreate(this /* context */, mDictionaryFacilitator);
        TranslationManager.init(this);
        TranslationManager.setResultListener(this);
        TypingModeResolver.appContext = this; // context for isEnglishMode() SharedPrefs read
        // Funny Mode is controlled from Premium settings and restored for this IME process.
        // Keep the toolbar opt-in separate from the momentary on/off state: tapping the
        // toolbar icon to turn Funny Mode off must not hide the icon itself.
        final SharedPreferences startupPrefs = DeviceProtectedUtils.getSharedPreferences(this);
        final boolean funnyOptIn = startupPrefs.getBoolean(PREF_ENABLE_FUNNY_MODE, true);
        // Migrate installations created before the separate runtime-toggle preference existed.
        final boolean funnyActive = startupPrefs.contains(PREF_FUNNY_MODE_ACTIVE)
                ? startupPrefs.getBoolean(PREF_FUNNY_MODE_ACTIVE, false) : funnyOptIn;
        if (funnyOptIn && !startupPrefs.contains(PREF_FUNNY_MODE_ACTIVE)) {
            startupPrefs.edit().putBoolean(PREF_FUNNY_MODE_ACTIVE, funnyActive).apply();
        }
        GhostEngine.setCombatModeActive(
                funnyOptIn && funnyActive && PremiumGate.isPremiumActive(this));
        // Nạp lựa chọn "Cá nhân hóa ký tự" (Premium) vào GhostEngine — chỉ khi còn hạn Premium.
        org.dslul.openboard.inputmethod.latin.settings.CharacterCustomizationDialog
                .loadIntoEngine(this, PremiumGate.isPremiumActive(this));
        super.onCreate();

        final SharedPreferences prefs = DeviceProtectedUtils.getSharedPreferences(this);
        if (!prefs.contains("pref_custom_app_language")) {
            final String defaultLang = Locale.getDefault().getLanguage();
            final String appLang = "vi".equals(defaultLang) ? "Tiếng Việt" : "Tiếng Anh";
            prefs.edit().putString("pref_custom_app_language", appLang).apply();
        }
        // Premium feature defaults are initialized by PremiumGate above. Do not
        // overwrite the fresh-install toolbar defaults here.
        prefs.registerOnSharedPreferenceChangeListener(new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(final SharedPreferences sharedPreferences, final String key) {
                if ("pref_custom_app_language".equals(key)) {
                    forceSwitchSubtypeIfNeeded();
                } else if ("pref_app_ui_language".equals(key)) {
                    // Đổi ngôn ngữ app → SettingsActivity recreate; keyboard may be
                    // reopened with a fresh view before the pref-change callback
                    // runs, leaving toolbar icons in a stale GONE state.
                    if (hasSuggestionStripView()) {
                        mSuggestionStripView.updatePremiumFeatureVisibility();
                    }
                } else if ("pref_enable_funny_mode".equals(key)) {
                    final boolean funnyOptIn = sharedPreferences
                            .getBoolean(PREF_ENABLE_FUNNY_MODE, true);
                    if (!funnyOptIn) {
                        sharedPreferences.edit().putBoolean(PREF_FUNNY_MODE_ACTIVE, false).apply();
                    } else if (!sharedPreferences.contains(PREF_FUNNY_MODE_ACTIVE)) {
                        // Migrate old installs where the same key represented both concepts.
                        sharedPreferences.edit().putBoolean(PREF_FUNNY_MODE_ACTIVE, true).apply();
                    }
                    GhostEngine.setCombatModeActive(funnyOptIn
                            && sharedPreferences.getBoolean(PREF_FUNNY_MODE_ACTIVE, false)
                            && PremiumGate.isPremiumActive(LatinIME.this));
                    if (hasSuggestionStripView()) {
                        mSuggestionStripView.updatePremiumFeatureVisibility();
                    }
                } else if (PremiumGate.PREF_FUNNY_MODE_ACTIVE.equals(key)) {
                    GhostEngine.setCombatModeActive(sharedPreferences
                            .getBoolean(PREF_ENABLE_FUNNY_MODE, false)
                            && sharedPreferences.getBoolean(PREF_FUNNY_MODE_ACTIVE, false)
                            && PremiumGate.isPremiumActive(LatinIME.this));
                    if (hasSuggestionStripView()) {
                        mSuggestionStripView.updateCombatModeIconColor();
                    }
                } else if ("pref_enable_translation".equals(key)) {
                    if (hasSuggestionStripView()) {
                        mSuggestionStripView.updatePremiumFeatureVisibility();
                    }
                } else if (PremiumGate.PREF_PREMIUM_UNLOCK_EVENT.equals(key)) {
                    consumePremiumFeatureEvent(sharedPreferences);
                } else if ("pref_show_number_row".equals(key)) {
                    // If keyboard is currently visible, reload immediately.
                    // Otherwise set flag so the next onStartInputViewInternal will force reload.
                    loadSettings();
                    final org.dslul.openboard.inputmethod.keyboard.MainKeyboardView kbView =
                            mKeyboardSwitcher.getMainKeyboardView();
                    if (kbView != null && kbView.getKeyboard() != null && isInputViewShown()) {
                        final SettingsValues sv = mSettings.getCurrent();
                        if (sv != null) {
                            mKeyboardSwitcher.loadKeyboard(getCurrentInputEditorInfo(), sv,
                                    getCurrentAutoCapsState(), getCurrentRecapitalizeState());
                        }
                    } else {
                        // Keyboard hidden (user is in Settings); reload when it reappears.
                        org.dslul.openboard.inputmethod.keyboard.KeyboardLayoutSet.clearCache();
                        mKeyboardLayoutNeedsReload = true;
                    }
                } else if ("pref_show_more_keys".equals(key)) {
                    loadSettings();
                    final org.dslul.openboard.inputmethod.keyboard.MainKeyboardView kbView =
                            mKeyboardSwitcher.getMainKeyboardView();
                    if (kbView != null && kbView.getKeyboard() != null && isInputViewShown()) {
                        final SettingsValues sv = mSettings.getCurrent();
                        if (sv != null) {
                            mKeyboardSwitcher.loadKeyboard(getCurrentInputEditorInfo(), sv,
                                    getCurrentAutoCapsState(), getCurrentRecapitalizeState());
                        }
                    } else {
                        org.dslul.openboard.inputmethod.keyboard.KeyboardLayoutSet.clearCache();
                        mKeyboardLayoutNeedsReload = true;
                    }
                } else if ("pref_show_hints".equals(key)) {
                    loadSettings();
                    final org.dslul.openboard.inputmethod.keyboard.MainKeyboardView kbView =
                            mKeyboardSwitcher.getMainKeyboardView();
                    final SettingsValues sv = mSettings.getCurrent();
                    if (kbView != null && sv != null && isInputViewShown()) {
                        // Keyboard visible: update hints immediately.
                        kbView.setShowsHints(sv.mShowsHints);
                    } else {
                        // Keyboard hidden: flag for reload on next show.
                        mKeyboardLayoutNeedsReload = true;
                    }
                }
            }
        });
        consumePremiumFeatureEvent(prefs);

        mClipboardHistoryManager.onCreate();
        mHandler.onCreate();

        // TODO: Resolve mutual dependencies of {@link #loadSettings()} and
        // {@link #resetDictionaryFacilitatorIfNecessary()}.
        loadSettings();
        resetDictionaryFacilitatorIfNecessary();

        final int receiverFlags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Context.RECEIVER_NOT_EXPORTED : 0;
        final int exportedReceiverFlags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Context.RECEIVER_EXPORTED : 0;

        // Register to receive ringer mode change.
        final IntentFilter filter = new IntentFilter();
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        registerReceiver(mRingerModeChangeReceiver, filter, receiverFlags);

        // Register to receive installation and removal of a dictionary pack.
        final IntentFilter packageFilter = new IntentFilter();
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addDataScheme(SCHEME_PACKAGE);
        registerReceiver(mDictionaryPackInstallReceiver, packageFilter, receiverFlags);

        final IntentFilter newDictFilter = new IntentFilter();
        newDictFilter.addAction(DictionaryPackConstants.NEW_DICTIONARY_INTENT_ACTION);
        registerReceiver(mDictionaryPackInstallReceiver, newDictFilter, receiverFlags);

        final IntentFilter dictDumpFilter = new IntentFilter();
        dictDumpFilter.addAction(DictionaryDumpBroadcastReceiver.DICTIONARY_DUMP_INTENT_ACTION);
        registerReceiver(mDictionaryDumpBroadcastReceiver, dictDumpFilter, receiverFlags);

        final IntentFilter hideSoftInputFilter = new IntentFilter();
        hideSoftInputFilter.addAction(ACTION_HIDE_SOFT_INPUT);
        registerReceiver(mHideSoftInputReceiver, hideSoftInputFilter, PERMISSION_HIDE_SOFT_INPUT,
                null /* scheduler */, exportedReceiverFlags);

        final IntentFilter restartAfterUnlockFilter = new IntentFilter();
        restartAfterUnlockFilter.addAction(Intent.ACTION_USER_UNLOCKED);
        registerReceiver(mRestartAfterDeviceUnlockReceiver, restartAfterUnlockFilter, receiverFlags);

        StatsUtils.onCreate(mSettings.getCurrent(), mRichImm);

        // Initialize SpeechRecognizer for voice input
        initSpeechRecognizer();
    }

    // Has to be package-visible for unit tests
    @UsedForTesting
    void loadSettings() {
        final Locale locale = mRichImm.getCurrentSubtypeLocale();
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        final InputAttributes inputAttributes = new InputAttributes(
                editorInfo, isFullscreenMode(), getPackageName());
        mSettings.loadSettings(this, locale, inputAttributes);
        final SettingsValues currentSettingsValues = mSettings.getCurrent();
        AudioAndHapticFeedbackManager.getInstance().onSettingsChanged(currentSettingsValues);
        // This method is called on startup and language switch, before the new layout has
        // been displayed. Opening dictionaries never affects responsivity as dictionaries are
        // asynchronously loaded.
        if (!mHandler.hasPendingReopenDictionaries()) {
            resetDictionaryFacilitator(locale);
        }
        refreshPersonalizationDictionarySession(currentSettingsValues);
        resetDictionaryFacilitatorIfNecessary();
        mStatsUtilsManager.onLoadSettings(this /* context */, currentSettingsValues);
    }

    private void refreshPersonalizationDictionarySession(
            final SettingsValues currentSettingsValues) {
        if (!currentSettingsValues.mUsePersonalizedDicts) {
            // Remove user history dictionaries.
            PersonalizationHelper.removeAllUserHistoryDictionaries(this);
            mDictionaryFacilitator.clearUserHistoryDictionary(this);
        }
    }

    // Note that this method is called from a non-UI thread.
    @Override
    public void onUpdateMainDictionaryAvailability(final boolean isMainDictionaryAvailable) {
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.setMainDictionaryAvailability(isMainDictionaryAvailable);
        }
        if (mHandler.hasPendingWaitForDictionaryLoad()) {
            mHandler.cancelWaitForDictionaryLoad();
            mHandler.postResumeSuggestions(false /* shouldDelay */);
        }
    }

    void resetDictionaryFacilitatorIfNecessary() {
        final Locale subtypeSwitcherLocale = mRichImm.getCurrentSubtypeLocale();
        final Locale subtypeLocale;
        if (subtypeSwitcherLocale == null) {
            // This happens in very rare corner cases - for example, immediately after a switch
            // to LatinIME has been requested, about a frame later another switch happens. In this
            // case, we are about to go down but we still don't know it, however the system tells
            // us there is no current subtype.
            Log.e(TAG, "System is reporting no current subtype.");
            subtypeLocale = getResources().getConfiguration().locale;
        } else {
            subtypeLocale = subtypeSwitcherLocale;
        }
        if (mDictionaryFacilitator.isForLocale(subtypeLocale)
                && mDictionaryFacilitator.isForAccount(mSettings.getCurrent().mAccount)) {
            return;
        }
        resetDictionaryFacilitator(subtypeLocale);
    }

    /**
     * Reset the facilitator by loading dictionaries for the given locale and
     * the current settings values.
     *
     * @param locale the locale
     */
    // TODO: make sure the current settings always have the right locales, and read from them.
    private void resetDictionaryFacilitator(final Locale locale) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this /* context */, locale,
                false, settingsValues.mUsePersonalizedDicts,
                false /* forceReloadMainDictionary */,
                settingsValues.mAccount, "" /* dictNamePrefix */,
                this /* DictionaryInitializationListener */);
        if (settingsValues.mAutoCorrectionEnabledPerUserSettings) {
            mInputLogic.mSuggest.setAutoCorrectionThreshold(
                    settingsValues.mAutoCorrectionThreshold);
        }
        mInputLogic.mSuggest.setPlausibilityThreshold(settingsValues.mPlausibilityThreshold);
    }

    /**
     * Reset suggest by loading the main dictionary of the current locale.
     */
    /* package private */ void resetSuggestMainDict() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this /* context */,
                mDictionaryFacilitator.getLocale(), false,
                settingsValues.mUsePersonalizedDicts,
                true /* forceReloadMainDictionary */,
                settingsValues.mAccount, "" /* dictNamePrefix */,
                this /* DictionaryInitializationListener */);
    }

    private void schedulePremiumExpiry() {
        mHandler.removeCallbacks(mPremiumExpiryRunnable);
        final SharedPreferences prefs = DeviceProtectedUtils.getSharedPreferences(this);
        long nextExpiry = 0L;
        final long trialStart = prefs.getLong(PremiumGate.PREF_PREMIUM_TRIAL_START_TS, 0L);
        if (trialStart > 0L) {
            nextExpiry = Math.max(nextExpiry, trialStart + PremiumGate.TRIAL_WINDOW_MS);
        }
        final long adExpiry = PremiumGate.adUnlockExpireTime(this);
        if (adExpiry > 0L) {
            nextExpiry = Math.max(nextExpiry, adExpiry);
        }
        if (nextExpiry > 0L) {
            mHandler.postDelayed(mPremiumExpiryRunnable,
                    Math.max(0L, nextExpiry - PremiumGate.effectiveNow(this)));
        }
    }

    private void handlePremiumExpiry() {
        if (PremiumGate.isPremiumActive(this)) {
            schedulePremiumExpiry();
            return;
        }
        GhostEngine.setCombatModeActive(false);
        final SharedPreferences prefs = DeviceProtectedUtils.getSharedPreferences(this);
        prefs.edit().putBoolean(PREF_FUNNY_MODE_ACTIVE, false).apply();
        if (hasSuggestionStripView()) {
            mSuggestionStripView.toggleTranslationUI(false);
            mSuggestionStripView.updatePremiumFeatureVisibility();
            mSuggestionStripView.updatePremiumLockBadges();
            mSuggestionStripView.updateCombatModeIconColor();
        }
    }

    @Override
    public void onDestroy() {
        mHandler.removeCallbacks(mPremiumExpiryRunnable);
        if (mFormattingDialog != null && mFormattingDialog.isShowing()) {
            mFormattingDialog.dismiss();
            mFormattingDialog = null;
        }
        if (mTranslationConsentDialog != null && mTranslationConsentDialog.isShowing()) {
            mTranslationConsentDialog.dismiss();
            mTranslationConsentDialog = null;
        }
        if (isShowingOptionDialog()) {
            mOptionsDialog.dismiss();
            mOptionsDialog = null;
        }
        mClipboardHistoryManager.onDestroy();
        mDictionaryFacilitator.closeDictionaries();
        mSettings.onDestroy();
        destroySpeechRecognizer();
        unregisterReceiver(mHideSoftInputReceiver);
        unregisterReceiver(mRingerModeChangeReceiver);
        unregisterReceiver(mDictionaryPackInstallReceiver);
        unregisterReceiver(mDictionaryDumpBroadcastReceiver);
        unregisterReceiver(mRestartAfterDeviceUnlockReceiver);
        mStatsUtilsManager.onDestroy(this /* context */);
        super.onDestroy();
    }

    @UsedForTesting
    public void recycle() {
        unregisterReceiver(mDictionaryPackInstallReceiver);
        unregisterReceiver(mDictionaryDumpBroadcastReceiver);
        unregisterReceiver(mRingerModeChangeReceiver);
        unregisterReceiver(mRestartAfterDeviceUnlockReceiver);
        mInputLogic.recycle();
    }

    private boolean isImeSuppressedByHardwareKeyboard() {
        final KeyboardSwitcher switcher = KeyboardSwitcher.getInstance();
        return !onEvaluateInputViewShown() && switcher.isImeSuppressedByHardwareKeyboard(
                mSettings.getCurrent(), switcher.getKeyboardSwitchState());
    }

    @Override
    public void onConfigurationChanged(final Configuration conf) {
        SettingsValues settingsValues = mSettings.getCurrent();
        if (settingsValues.mDisplayOrientation != conf.orientation) {
            mKeyboardLayoutNeedsReload = true;
            KeyboardLayoutSet.clearCache();
            // Geometry cache của switcher đo theo chiều CŨ — reset để lần rebuild kế
            // tiếp dùng số đo thật của chiều mới. Không loadKeyboard ngay tại đây:
            // giữa chừng xoay resource chưa đáng tin, AOSP cũng defer reload.
            mKeyboardSwitcher.invalidateKeyboardGeometry();
            mHandler.startOrientationChanging();
            mInputLogic.onOrientationChange(mSettings.getCurrent());
        }
        if (settingsValues.mHasHardwareKeyboard != Settings.readHasHardwareKeyboard(conf)) {
            // If the state of having a hardware keyboard changed, then we want to reload the
            // settings to adjust for that.
            // TODO: we should probably do this unconditionally here, rather than only when we
            // have a change in hardware keyboard configuration.
            loadSettings();
            settingsValues = mSettings.getCurrent();
            if (isImeSuppressedByHardwareKeyboard()) {
                // We call cleanupInternalStateForFinishInput() because it's the right thing to do;
                // however, it seems at the moment the framework is passing us a seemingly valid
                // but actually non-functional InputConnection object. So if this bug ever gets
                // fixed we'll be able to remove the composition, but until it is this code is
                // actually not doing much.
                cleanupInternalStateForFinishInput();
            }
        }
        // KeyboardSwitcher will check by itself if theme update is necessary
        mKeyboardSwitcher.updateKeyboardTheme();
        super.onConfigurationChanged(conf);
        // Chiều xoay đổi (đặc biệt portrait↔landscape) → khoá cache safe-area đổi,
        // side insets cần re-evaluate. Mồi padding từ cache rồi xin insets mới.
        if (mInputView != null) {
            refreshSafeAreaInsets();
        }
    }

    @Override
    public View onCreateInputView() {
        StatsUtils.onCreateInputView();
        return mKeyboardSwitcher.onCreateInputView(mIsHardwareAcceleratedDrawingEnabled);
    }

    // Landscape: nav bar (3 nút / gesture pill) hoặc camera cutout nằm ở cạnh màn hình
    // bất kể IME có fullscreen hay không. Gate fullscreen cũ bỏ — CMkey luôn non-fullscreen
    // nên gate đó khiến side insets không bao giờ được áp (code chết).
    private boolean shouldApplySideInsets() {
        return getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Khoá cache safe-area: app đang nhập + chiều xoay hiện tại. */
    private String currentSafeAreaKey() {
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        return ImeSafeAreaCache.keyFor(editorInfo == null ? null : editorInfo.packageName,
                getResources().getConfiguration().orientation);
    }

    /**
     * Gọi mỗi lần bàn phím hiện lên / app hoặc chiều xoay đổi: chốt lại khoá cache,
     * mồi padding từ giá trị đã nhớ cho đúng app đó, và xin framework dispatch insets
     * mới. Nếu không có cache (lần đầu với app này) thì chỉ đơn giản là tính lại từ đầu.
     */
    private void refreshSafeAreaInsets() {
        final String key = currentSafeAreaKey();
        if (!key.equals(mSafeAreaKey)) {
            mSafeAreaKey = key;
            mSafeAreaInsetsDelivered = false;
            mSessionMaxBottom = 0;
            mSessionMaxLeft = 0;
            mSessionMaxRight = 0;
        }
        if (mInputView == null) {
            return;
        }
        if (!mSafeAreaInsetsDelivered && ImeSafeAreaCache.hasData(this, key)) {
            final boolean applySideInsets = shouldApplySideInsets();
            final int bottom = ImeSafeAreaCache.getBottom(this, key);
            final int left = applySideInsets ? ImeSafeAreaCache.getLeft(this, key) : 0;
            final int right = applySideInsets ? ImeSafeAreaCache.getRight(this, key) : 0;
            if (mInputView.getPaddingBottom() != bottom
                    || mInputView.getPaddingLeft() != left
                    || mInputView.getPaddingRight() != right) {
                mNavBarInset = bottom;
                mSideInsetLeft = left;
                mSideInsetRight = right;
                mInputView.setPadding(left, 0, right, bottom);
            }
        }
        androidx.core.view.ViewCompat.requestApplyInsets(mInputView);
    }

    @Override
    public void setInputView(final View view) {
        super.setInputView(view);
        mInputView = view;
        mInsetsUpdater = ViewOutlineProviderCompatUtils.setInsetsOutlineProvider(view);
        updateSoftInputWindowLayoutParameters();
        mSuggestionStripView = view.findViewById(R.id.suggestion_strip_view);
        if (hasSuggestionStripView()) {
            mSuggestionStripView.setListener(this, view);
        }

        if (view != null) {
            if (view instanceof InputView) {
                final View keyboardWrapper = view.findViewById(R.id.keyboard_view_wrapper);
                ((InputView) view).setSafeAreaBackground(
                        keyboardWrapper == null ? null : keyboardWrapper.getBackground());
            }
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(view,
                    new androidx.core.view.OnApplyWindowInsetsListener() {
                        @Override
                        public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                                final View v, final androidx.core.view.WindowInsetsCompat insets) {
                            final int navBarBottom = ImeSafeAreaInsets.resolve(insets).bottom;
                            // CHỈ nav bar — KHÔNG gộp displayCutout(). Gộp cutout làm bàn phím
                            // landscape bị hụt đúng dải camera trước: cutout nằm giữa cạnh, bàn
                            // phím thì neo đáy nên không hề chạm vào nó. Bàn phím chỉ cần né
                            // thanh điều hướng.
                            final androidx.core.graphics.Insets sideInsets = insets.getInsets(
                                    androidx.core.view.WindowInsetsCompat.Type.navigationBars());
                            final boolean applySideInsets = shouldApplySideInsets();
                            int bottom = navBarBottom;
                            int sideLeft = applySideInsets ? sideInsets.left : 0;
                            int sideRight = applySideInsets ? sideInsets.right : 0;
                            final String key = currentSafeAreaKey();
                            // MIUI có thể ngừng dispatch insets ≠ 0 vào cửa sổ IME giữa phiên
                            // → giá trị live rơi về 0 và nav bar đè lại layout. Giữ mốc lớn
                            // nhất đã THẬT SỰ thấy trong phiên để không tụt ngược về 0; app
                            // immersive thật (chưa bao giờ báo ≠ 0) vẫn được tôn trọng 0.
                            mSessionMaxBottom = Math.max(mSessionMaxBottom, bottom);
                            mSessionMaxLeft = Math.max(mSessionMaxLeft, sideLeft);
                            mSessionMaxRight = Math.max(mSessionMaxRight, sideRight);
                            bottom = mSessionMaxBottom;
                            sideLeft = mSessionMaxLeft;
                            sideRight = mSessionMaxRight;
                            // Khung đầu tiên của một app thường về 0 trước khi hệ thống báo
                            // giá trị thật → mồi từ cache của đúng app+chiều này để không
                            // nháy một khung bị nav bar đè.
                            if (!mSafeAreaInsetsDelivered
                                    && ImeSafeAreaCache.hasData(v.getContext(), key)) {
                                bottom = Math.max(bottom,
                                        ImeSafeAreaCache.getBottom(v.getContext(), key));
                                if (applySideInsets) {
                                    sideLeft = Math.max(sideLeft,
                                            ImeSafeAreaCache.getLeft(v.getContext(), key));
                                    sideRight = Math.max(sideRight,
                                            ImeSafeAreaCache.getRight(v.getContext(), key));
                                }
                            }
                            // Guard giá trị cũ sai: nếu view mới KHÔNG có padding nhưng
                            // giá trị "đổi thành" giống hệt lần trước thì vẫn phải setPadding —
                            // view này chưa hề nhận padding. Dùng đúng bộ nhớ view này.
                            final boolean paddingMissing =
                                    v.getPaddingBottom() != bottom
                                    || v.getPaddingLeft() != sideLeft
                                    || v.getPaddingRight() != sideRight;
                            if (paddingMissing) {
                                mNavBarInset = bottom;
                                mSideInsetLeft = sideLeft;
                                mSideInsetRight = sideRight;
                                v.setPadding(sideLeft, 0, sideRight, bottom);
                                // Khi insets đổi, framework re-layout DecorView và tự re-gọi
                                // onComputeInsets — lúc đó các giá trị inset đã là mới nên
                                // vùng chạm + vùng chừa ô nhập tính lại đúng.
                            }
                            mSafeAreaInsetsDelivered = true;
                            ImeSafeAreaCache.put(v.getContext(), key, sideLeft, sideRight, bottom);
                            return insets;
                        }
                    });
            androidx.core.view.ViewCompat.requestApplyInsets(view);
        }
    }

    @Override
    public void setCandidatesView(final View view) {
        // To ensure that CandidatesView will never be set.
    }

    @Override
    public void onStartInput(final EditorInfo editorInfo, final boolean restarting) {
        mHandler.onStartInput(editorInfo, restarting);
    }

    @Override
    public void onStartInputView(final EditorInfo editorInfo, final boolean restarting) {
        mHandler.onStartInputView(editorInfo, restarting);
        mStatsUtilsManager.onStartInputView();
    }

    @Override
    public void onFinishInputView(final boolean finishingInput) {
        StatsUtils.onFinishInputView();
        mHandler.onFinishInputView(finishingInput);
        mStatsUtilsManager.onFinishInputView();
        mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;
    }

    @Override
    public void onFinishInput() {
        mHandler.onFinishInput();
    }

    @Override
    public void onCurrentInputMethodSubtypeChanged(final InputMethodSubtype subtype) {
        // Note that the calling sequence of onCreate() and onCurrentInputMethodSubtypeChanged()
        // is not guaranteed. It may even be called at the same time on a different thread.
        InputMethodSubtype oldSubtype = mRichImm.getCurrentSubtype().getRawSubtype();
        StatsUtils.onSubtypeChanged(oldSubtype, subtype);
        mRichImm.onSubtypeChanged(subtype);
        mInputLogic.onSubtypeChanged(SubtypeLocaleUtils.getCombiningRulesExtraValue(subtype),
                mSettings.getCurrent());
        loadKeyboard();
    }

    void onStartInputInternal(final EditorInfo editorInfo, final boolean restarting) {
        super.onStartInput(editorInfo, restarting);

        // If the primary hint language does not match the current subtype language, then try
        // to switch to the primary hint language.
        // TODO: Support all the locales in EditorInfo#hintLocales.
        final Locale primaryHintLocale = EditorInfoCompatUtils.getPrimaryHintLocale(editorInfo);
        if (primaryHintLocale == null) {
            return;
        }
        final InputMethodSubtype newSubtype = mRichImm.findSubtypeByLocale(primaryHintLocale);
        if (newSubtype == null || newSubtype.equals(mRichImm.getCurrentSubtype().getRawSubtype())) {
            return;
        }
        mHandler.postSwitchLanguage(newSubtype);
    }

    @SuppressWarnings("deprecation")
    void onStartInputViewInternal(final EditorInfo editorInfo, final boolean restarting) {
        // forceSwitchSubtypeIfNeeded() KHÔNG gọi ở đây nữa: nó ép subtype về vi/en_US
        // theo ngôn ngữ GIAO DIỆN app (pref_custom_app_language — ListPreference đã bị
        // xoá khỏi Settings, chỉ còn là rác khởi tạo một lần) trên MỌI lần mở keyboard,
        // nên layout tiếng nước (Lào, Pháp…) chọn xong bị lật ngược về vi ngay khi
        // bàn phím mở lại sau khi gửi tin. Lang giao diện KHÔNG phải lựa chọn layout;
        // listener onSharedPreferenceChanged (pref_custom_app_language) là nơi duy nhất
        // cần force-switch, và nó vẫn giữ nguyên.
        super.onStartInputView(editorInfo, restarting);

        // Re-evaluate the entitlement on every keyboard open. The expiry handler also
        // closes active premium UI and restores the lock badges without clearing opt-in.
        handlePremiumExpiry();
        schedulePremiumExpiry();
        consumePendingPremiumFeature();
        final boolean premiumActive = PremiumGate.isPremiumActive(this);
        final SharedPreferences premiumPrefs = DeviceProtectedUtils.getSharedPreferences(this);
        if (!premiumActive && (PremiumGate.hasStartedTrial(this)
                || premiumPrefs.getLong(PremiumGate.PREF_PREMIUM_UNLOCK_TS, 0L) > 0L)) {
            premiumPrefs.edit()
                    .putBoolean(PREF_FUNNY_MODE_ACTIVE, false)
                    .apply();
            GhostEngine.setCombatModeActive(false);
            if (hasSuggestionStripView()) {
                mSuggestionStripView.toggleTranslationUI(false);
                mSuggestionStripView.updatePremiumFeatureVisibility();
                mSuggestionStripView.updateCombatModeIconColor();
            }
        } else if (premiumActive && hasSuggestionStripView()) {
            // Entitlement just came back (purchase / rewarded ad) — drop the lock badges.
            mSuggestionStripView.updatePremiumLockBadges();
        }
        org.dslul.openboard.inputmethod.latin.settings.CharacterCustomizationDialog
                .loadIntoEngine(this, premiumActive);

        mDictionaryFacilitator.onStartInput();
        // Switch to the null consumer to handle cases leading to early exit below, for which we
        // also wouldn't be consuming gesture data.
        mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;
        mRichImm.refreshSubtypeCaches();
        final KeyboardSwitcher switcher = mKeyboardSwitcher;
        switcher.updateKeyboardTheme();
        final MainKeyboardView mainKeyboardView = switcher.getMainKeyboardView();
        // If we are starting input in a different text field from before, we'll have to reload
        // settings, so currentSettingsValues can't be final.
        SettingsValues currentSettingsValues = mSettings.getCurrent();

        if (editorInfo == null) {
            Log.e(TAG, "Null EditorInfo in onStartInputView()");
            if (DebugFlags.DEBUG_ENABLED) {
                throw new NullPointerException("Null EditorInfo in onStartInputView()");
            }
            return;
        }
        if (DebugFlags.DEBUG_ENABLED) {
            Log.d(TAG, "onStartInputView: editorInfo:"
                    + String.format("inputType=0x%08x imeOptions=0x%08x",
                    editorInfo.inputType, editorInfo.imeOptions));
            Log.d(TAG, "All caps = "
                    + ((editorInfo.inputType & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0)
                    + ", sentence caps = "
                    + ((editorInfo.inputType & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0)
                    + ", word caps = "
                    + ((editorInfo.inputType & InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0));
        }
        Log.i(TAG, "Starting input. Cursor position = "
                + editorInfo.initialSelStart + "," + editorInfo.initialSelEnd);
        // TODO: Consolidate these checks with {@link InputAttributes}.
        if (InputAttributes.inPrivateImeOptions(null, NO_MICROPHONE_COMPAT, editorInfo)) {
            Log.w(TAG, "Deprecated private IME option specified: " + editorInfo.privateImeOptions);
            Log.w(TAG, "Use " + getPackageName() + "." + NO_MICROPHONE + " instead");
        }
        if (InputAttributes.inPrivateImeOptions(getPackageName(), FORCE_ASCII, editorInfo)) {
            Log.w(TAG, "Deprecated private IME option specified: " + editorInfo.privateImeOptions);
            Log.w(TAG, "Use EditorInfo.IME_FLAG_FORCE_ASCII flag instead");
        }

        // Ô mật khẩu / email: tạm buộc gõ tiếng Anh (bỏ qua Telex) mà không đổi
        // lựa chọn Việt/Anh của người dùng. Cờ được xóa trong onFinishInputViewInternal.
        // - Password: nhận diện gần như 100% (app buộc phải khai báo để ẩn ký tự).
        // - Email: an toàn tuyệt đối vì địa chỉ email không bao giờ gõ dấu tiếng Việt,
        //   và bao phủ nhiều form đăng nhập dùng email làm tài khoản.
        final int inputTypeVariation =
                editorInfo.inputType & InputType.TYPE_MASK_VARIATION;
        final boolean isEmailField =
                (editorInfo.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
                && InputTypeUtils.isEmailVariation(inputTypeVariation);
        TypingModeResolver.forceEnglishForField =
                InputTypeUtils.isPasswordInputType(editorInfo.inputType)
                || InputTypeUtils.isVisiblePasswordInputType(editorInfo.inputType)
                || isEmailField;

        // In landscape mode, this method gets called without the input view being created.
        if (mainKeyboardView == null) {
            return;
        }

        // Update to a gesture consumer with the current editor and IME state.
        mGestureConsumer = GestureConsumer.newInstance(editorInfo,
                mInputLogic.getPrivateCommandPerformer(),
                mRichImm.getCurrentSubtypeLocale(),
                switcher.getKeyboard());

        // Forward this event to the accessibility utilities, if enabled.
        final AccessibilityUtils accessUtils = AccessibilityUtils.Companion.getInstance();
        if (accessUtils.isTouchExplorationEnabled()) {
            accessUtils.onStartInputViewInternal(mainKeyboardView, editorInfo, restarting);
        }

        final boolean inputTypeChanged = !currentSettingsValues.isSameInputType(editorInfo);
        final boolean isDifferentTextField = !restarting || inputTypeChanged;

        StatsUtils.onStartInputView(editorInfo.inputType,
                Settings.getInstance().getCurrent().mDisplayOrientation,
                !isDifferentTextField);

        // The EditorInfo might have a flag that affects fullscreen mode.
        // Note: This call should be done by InputMethodService?
        updateFullscreenMode();

        // ALERT: settings have not been reloaded and there is a chance they may be stale.
        // In the practice, if it is, we should have gotten onConfigurationChanged so it should
        // be fine, but this is horribly confusing and must be fixed AS SOON AS POSSIBLE.

        // In some cases the input connection has not been reset yet and we can't access it. In
        // this case we will need to call loadKeyboard() later, when it's accessible, so that we
        // can go into the correct mode, so we need to do some housekeeping here.
        final boolean needToCallLoadKeyboardLater;
        final Suggest suggest = mInputLogic.mSuggest;
        if (!isImeSuppressedByHardwareKeyboard()) {
            // The app calling setText() has the effect of clearing the composing
            // span, so we should reset our state unconditionally, even if restarting is true.
            // We also tell the input logic about the combining rules for the current subtype, so
            // it can adjust its combiners if needed.
            mInputLogic.startInput(mRichImm.getCombiningRulesExtraValueOfCurrentSubtype(),
                    currentSettingsValues);

            resetDictionaryFacilitatorIfNecessary();

            // TODO[IL]: Can the following be moved to InputLogic#startInput?
            if (!mInputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(
                    editorInfo.initialSelStart, editorInfo.initialSelEnd,
                    false /* shouldFinishComposition */)) {
                // Sometimes, while rotating, for some reason the framework tells the app we are not
                // connected to it and that means we can't refresh the cache. In this case, schedule
                // a refresh later.
                // We try resetting the caches up to 5 times before giving up.
                mHandler.postResetCaches(isDifferentTextField, 5 /* remainingTries */);
                // mLastSelection{Start,End} are reset later in this method, no need to do it here
                needToCallLoadKeyboardLater = true;
            } else {
                // When rotating, and when input is starting again in a field from where the focus
                // didn't move (the keyboard having been closed with the back key),
                // initialSelStart and initialSelEnd sometimes are lying. Make a best effort to
                // work around this bug.
                mInputLogic.mConnection.tryFixLyingCursorPosition();
                mHandler.postResumeSuggestionsForStartInput(true /* shouldDelay */);
                needToCallLoadKeyboardLater = false;
            }
        } else {
            // If we have a hardware keyboard we don't need to call loadKeyboard later anyway.
            needToCallLoadKeyboardLater = false;
        }

        // If layout-affecting preferences changed while keyboard was hidden, force a reload.
        final boolean forceReload;
        if (mKeyboardLayoutNeedsReload) {
            mKeyboardLayoutNeedsReload = false;
            forceReload = true;
        } else {
            forceReload = false;
        }

        if (isDifferentTextField || forceReload ||
                !currentSettingsValues.hasSameOrientation(getResources().getConfiguration())) {
            loadSettings();
        }
        if (isDifferentTextField || forceReload) {
            mainKeyboardView.closing();
            currentSettingsValues = mSettings.getCurrent();

            if (currentSettingsValues.mAutoCorrectionEnabledPerUserSettings) {
                suggest.setAutoCorrectionThreshold(
                        currentSettingsValues.mAutoCorrectionThreshold);
            }
            suggest.setPlausibilityThreshold(currentSettingsValues.mPlausibilityThreshold);

            switcher.loadKeyboard(editorInfo, currentSettingsValues, getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
            if (needToCallLoadKeyboardLater) {
                // If we need to call loadKeyboard again later, we need to save its state now. The
                // later call will be done in #retryResetCaches.
                switcher.saveKeyboardState();
            }
        } else if (restarting) {
            // TODO: Come up with a more comprehensive way to reset the keyboard layout when
            // a keyboard layout set doesn't get reloaded in this method.
            switcher.resetKeyboardStateToAlphabet(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
            // In apps like Talk, we come here when the text is sent and the field gets emptied and
            // we need to re-evaluate the shift state, but not the whole layout which would be
            // disruptive.
            // Space state must be updated before calling updateShiftState
            switcher.requestUpdatingShiftState(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        }
        // This will set the punctuation suggestions if next word suggestion is off;
        // otherwise it will clear the suggestion strip.
        if (hasSuggestionStripView()) {
            mSuggestionStripView.toggleTranslationUI(false);
            mSuggestionStripView.updateTranslationButtonVisibility();
        }
        // A Premium feature may have been unlocked while this window was gone (the
        // unlock Activity runs on top of the keyboard). Consume the pending event
        // here so the feature the user asked for opens by itself on return.
        consumePendingPremiumFeature();
        if (mPendingPremiumFeature != null
                && PremiumGate.FEATURE_TRANSLATION.equals(mPendingPremiumFeature)
                && PremiumGate.isPremiumActive(this)
                && hasSuggestionStripView()) {
            mPendingPremiumFeature = null;
            mSuggestionStripView.toggleTranslationUI(true);
        }
        setNeutralSuggestionStrip();

        mHandler.cancelUpdateSuggestionStrip();

        mainKeyboardView.setMainDictionaryAvailability(
                mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary());
        mainKeyboardView.setKeyPreviewPopupEnabled(currentSettingsValues.mKeyPreviewPopupOn);
        mainKeyboardView.setSlidingKeyInputPreviewEnabled(
                currentSettingsValues.mSlidingKeyInputPreviewEnabled);
        mainKeyboardView.setGestureHandlingEnabledByUser(
                currentSettingsValues.mGestureInputEnabled,
                currentSettingsValues.mGestureTrailEnabled,
                currentSettingsValues.mGestureFloatingPreviewTextEnabled);

        if (TRACE) Debug.startMethodTracing("/data/trace/latinime");
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        // Mỗi lần bàn phím hiện lên (hoặc app/chiều xoay đổi) → chốt lại safe-area:
        // mồi padding từ cache theo app + chiều xoay, rồi xin insets mới ghi đè.
        refreshSafeAreaInsets();
        handlePremiumExpiry();
        schedulePremiumExpiry();
        // Re-apply toolbar feature visibility when returning from an external
        // permission dialog. The IME window may be recreated without another
        // preference change, which could otherwise leave Funny Mode hidden.
        if (hasSuggestionStripView()) {
            mSuggestionStripView.updatePremiumFeatureVisibility();
            mSuggestionStripView.updateCombatModeIconColor();
        }
        // Purchases/ad rewards that landed while the keyboard was hidden get applied
        // as soon as the IME window is back (onStartInputView may not fire for it).
        consumePendingPremiumFeature();
        setNavigationBarVisibility(isInputViewShown());
    }

    @Override
    public void onWindowHidden() {
        if (mFormattingDialog != null && mFormattingDialog.isShowing()) {
            mFormattingDialog.dismiss();
            mFormattingDialog = null;
        }
        if (isShowingOptionDialog()) {
            mOptionsDialog.dismiss();
            mOptionsDialog = null;
        }
        super.onWindowHidden();
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        setNavigationBarVisibility(false);
    }

    void onFinishInputInternal() {
        super.onFinishInput();

        mDictionaryFacilitator.onFinishInput(this);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
    }

    void onFinishInputViewInternal(final boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        // Fix Bug #3: Dừng micro khi người dùng ẩn bàn phím,
        // tránh tình trạng thu âm ngoài ý muốn.
        if (mIsListening && mSpeechRecognizer != null) {
            mSpeechRecognizer.cancel();
            mIsListening = false;
            mHandler.removeCallbacks(mVoiceInputTimeoutRunnable);
            Log.d(TAG, "Voice input cancelled — keyboard hidden");
        }
        cleanupInternalStateForFinishInput();
    }

    private void cleanupInternalStateForFinishInput() {
        // Rời ô nhập: bỏ trạng thái tạm buộc tiếng Anh của ô mật khẩu, trả lại
        // đúng lựa chọn Việt/Anh của người dùng cho ô kế tiếp.
        TypingModeResolver.forceEnglishForField = false;
        // Remove pending messages related to update suggestions
        mHandler.cancelUpdateSuggestionStrip();
        // Should do the following in onFinishInputInternal but until JB MR2 it's not called :(
        mInputLogic.finishInput();
    }

    protected void deallocateMemory() {
        mKeyboardSwitcher.deallocateMemory();
    }

    /**
     * The editor app can end our composition on its own — e.g. MIUI Notes' EditText calls
     * InputConnection.finishComposingText() after ~5s of inactivity, which makes the
     * underline disappear (InputMethodService.onFinishComposingText only exists from
     * API 35, so the reliable signal on every version is the onUpdateSelection below
     * reporting composingSpanStart == -1 while our composer still holds a word).
     * When that happens we must drop the IME-side composing buffers (VietTelexCombiner
     * still holds the raw keystrokes); otherwise the next keypress — for example
     * Backspace — re-sends the stale buffer as a fresh composing region and the editor
     * inserts it after the already-committed text, yielding "Busi"→"BusiBus".
     */
    @Override
    public void onUpdateSelection(final int oldSelStart, final int oldSelEnd,
                                  final int newSelStart, final int newSelEnd,
                                  final int composingSpanStart, final int composingSpanEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                composingSpanStart, composingSpanEnd);
        if (composingSpanStart == -1) {
            mInputLogic.onFinishComposing(mSettings.getCurrent());
        }
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (isInputViewShown()
                && mInputLogic.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, settingsValues)) {
            mKeyboardSwitcher.requestUpdatingShiftState(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        }
    }

    public CharSequence getSelection() {
        return mInputLogic.mConnection.getSelectedText(0);
    }

    /**
     * This is called when the user has clicked on the extracted text view,
     * when running in fullscreen mode.  The default implementation hides
     * the suggestions view when this happens, but only if the extracted text
     * editor has a vertical scroll bar because its text doesn't fit.
     * Here we override the behavior due to the possibility that a re-correction could
     * cause the suggestions strip to disappear and re-appear.
     */
    @Override
    public void onExtractedTextClicked() {
        if (mSettings.getCurrent().needsToLookupSuggestions()) {
            return;
        }

        super.onExtractedTextClicked();
    }

    /**
     * This is called when the user has performed a cursor movement in the
     * extracted text view, when it is running in fullscreen mode.  The default
     * implementation hides the suggestions view when a vertical movement
     * happens, but only if the extracted text editor has a vertical scroll bar
     * because its text doesn't fit.
     * Here we override the behavior due to the possibility that a re-correction could
     * cause the suggestions strip to disappear and re-appear.
     */
    @Override
    public void onExtractedCursorMovement(final int dx, final int dy) {
        if (mSettings.getCurrent().needsToLookupSuggestions()) {
            return;
        }

        super.onExtractedCursorMovement(dx, dy);
    }

    @Override
    public void hideWindow() {
        mKeyboardSwitcher.onHideWindow();

        if (TRACE) Debug.stopMethodTracing();
        if (mFormattingDialog != null && mFormattingDialog.isShowing()) {
            mFormattingDialog.dismiss();
            mFormattingDialog = null;
        }
        if (isShowingOptionDialog()) {
            mOptionsDialog.dismiss();
            mOptionsDialog = null;
        }
        super.hideWindow();
    }

    @Override
    public void onDisplayCompletions(final CompletionInfo[] applicationSpecifiedCompletions) {
        if (DebugFlags.DEBUG_ENABLED) {
            Log.i(TAG, "Received completions:");
            if (applicationSpecifiedCompletions != null) {
                for (int i = 0; i < applicationSpecifiedCompletions.length; i++) {
                    Log.i(TAG, "  #" + i + ": " + applicationSpecifiedCompletions[i]);
                }
            }
        }
        if (!mSettings.getCurrent().isApplicationSpecifiedCompletionsOn()) {
            return;
        }
        // If we have an update request in flight, we need to cancel it so it does not override
        // these completions.
        mHandler.cancelUpdateSuggestionStrip();
        if (applicationSpecifiedCompletions == null) {
            setNeutralSuggestionStrip();
            return;
        }

        final ArrayList<SuggestedWords.SuggestedWordInfo> applicationSuggestedWords =
                SuggestedWords.getFromApplicationSpecifiedCompletions(
                        applicationSpecifiedCompletions);
        final SuggestedWords suggestedWords = new SuggestedWords(applicationSuggestedWords,
                null /* rawSuggestions */,
                null /* typedWord */,
                false /* typedWordValid */,
                false /* willAutoCorrect */,
                false /* isObsoleteSuggestions */,
                SuggestedWords.INPUT_STYLE_APPLICATION_SPECIFIED /* inputStyle */,
                SuggestedWords.NOT_A_SEQUENCE_NUMBER);
        // When in fullscreen mode, show completions generated by the application forcibly
        setSuggestedWords(suggestedWords);
    }

    @Override
    public void onComputeInsets(final InputMethodService.Insets outInsets) {
        super.onComputeInsets(outInsets);
        // This method may be called before {@link #setInputView(View)}.
        if (mInputView == null) {
            return;
        }
        final SettingsValues settingsValues = mSettings.getCurrent();
        final View visibleKeyboardView = mKeyboardSwitcher.getVisibleKeyboardView();
        if (visibleKeyboardView == null || !hasSuggestionStripView()) {
            return;
        }
        final int inputHeight = mInputView.getHeight();
        if (isImeSuppressedByHardwareKeyboard() && !visibleKeyboardView.isShown()) {
            // If there is a hardware keyboard and a visible software keyboard view has been hidden,
            // no visual element will be shown on the screen.
            outInsets.contentTopInsets = inputHeight;
            outInsets.visibleTopInsets = inputHeight;
            mInsetsUpdater.setInsets(outInsets);
            return;
        }
        final int suggestionsHeight = (!mKeyboardSwitcher.isShowingEmojiPalettes()
                && !mKeyboardSwitcher.isShowingClipboardHistory()
                && mSuggestionStripView.getVisibility() == View.VISIBLE)
                ? mSuggestionStripView.getHeight() : 0;
        // The bottom padding moves the keyboard content above the system-owned area without
        // changing InputView.getHeight(). Use the actual content bottom here; subtracting
        // mNavBarInset from the outer height as well would reserve the safe area twice and can
        // make the hosting editor disappear.
        final int inputBottom = inputHeight - mInputView.getPaddingBottom();
        final int visibleTopY = inputBottom
                - visibleKeyboardView.getHeight() - suggestionsHeight;
        mSuggestionStripView.setMoreSuggestionsHeight(visibleTopY);
        // Need to set expanded touchable region only if a keyboard view is being shown.
        if (visibleKeyboardView.isShown()) {
            // Chỉ thu vùng chạm cạnh khi IME fullscreen ở landscape.
            final boolean applySideInsets = shouldApplySideInsets();
            final int touchLeft = applySideInsets ? mSideInsetLeft : 0;
            final int touchTop = mKeyboardSwitcher.isShowingMoreKeysPanel() ? 0 : visibleTopY;
            final int touchRight = visibleKeyboardView.getWidth()
                    - (applySideInsets ? mSideInsetRight : 0);
            // The system-owned row is outside the keyboard content. Keep the touch region at the
            // content edge when it is reported, and retain the historical extension otherwise.
            final int touchBottom = mNavBarInset > 0
                    ? inputBottom
                    : inputHeight + EXTENDED_TOUCHABLE_REGION_HEIGHT;
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
            outInsets.touchableRegion.set(touchLeft, touchTop, touchRight, touchBottom);
        }
        outInsets.contentTopInsets = visibleTopY;
        outInsets.visibleTopInsets = visibleTopY;
        mInsetsUpdater.setInsets(outInsets);
    }

    public void startShowingInputView(final boolean needsToLoadKeyboard) {
        mIsExecutingStartShowingInputView = true;
        // This {@link #showWindow(boolean)} will eventually call back
        // {@link #onEvaluateInputViewShown()}.
        showWindow(true /* showInput */);
        mIsExecutingStartShowingInputView = false;
        if (needsToLoadKeyboard) {
            loadKeyboard();
        }
    }

    public void stopShowingInputView() {
        showWindow(false /* showInput */);
    }

    @Override
    public boolean onShowInputRequested(final int flags, final boolean configChange) {
        if (isImeSuppressedByHardwareKeyboard()) {
            return true;
        }
        return super.onShowInputRequested(flags, configChange);
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        if (mIsExecutingStartShowingInputView) {
            return true;
        }
        return super.onEvaluateInputViewShown();
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (isImeSuppressedByHardwareKeyboard()) {
            // If there is a hardware keyboard, disable full screen mode.
            return false;
        }
        // Reread resource value here, because this method is called by the framework as needed.
        final boolean isFullscreenModeAllowed = Settings.readUseFullscreenMode(getResources());
        if (super.onEvaluateFullscreenMode() && isFullscreenModeAllowed) {
            // TODO: Remove this hack. Actually we should not really assume NO_EXTRACT_UI
            // implies NO_FULLSCREEN. However, the framework mistakenly does.  i.e. NO_EXTRACT_UI
            // without NO_FULLSCREEN doesn't work as expected. Because of this we need this
            // hack for now.  Let's get rid of this once the framework gets fixed.
            final EditorInfo ei = getCurrentInputEditorInfo();
            return !(ei != null && ((ei.imeOptions & EditorInfo.IME_FLAG_NO_EXTRACT_UI) != 0));
        }
        return false;
    }

    @Override
    public void updateFullscreenMode() {
        super.updateFullscreenMode();
        updateSoftInputWindowLayoutParameters();
        if (mInputView != null) {
            // Re-evaluate side insets after the framework updates fullscreen state,
            // including when rotation changes the IME between portrait and landscape.
            androidx.core.view.ViewCompat.requestApplyInsets(mInputView);
        }
    }

    private void updateSoftInputWindowLayoutParameters() {
        // Override layout parameters to expand {@link SoftInputWindow} to the entire screen.
        // See {@link InputMethodService#setinputView(View)} and
        // {@link SoftInputWindow#updateWidthHeight(WindowManager.LayoutParams)}.
        final Window window = getWindow().getWindow();
        ViewLayoutUtils.updateLayoutHeightOf(window, LayoutParams.MATCH_PARENT);
        // This method may be called before {@link #setInputView(View)}.
        if (mInputView != null) {
            // In non-fullscreen mode, {@link InputView} and its parent inputArea should expand to
            // the entire screen and be placed at the bottom of {@link SoftInputWindow}.
            // In fullscreen mode, these shouldn't expand to the entire screen and should be
            // coexistent with {@link #mExtractedArea} above.
            // See {@link InputMethodService#setInputView(View) and
            // com.android.internal.R.layout.input_method.xml.
            final int layoutHeight = isFullscreenMode()
                    ? LayoutParams.WRAP_CONTENT : LayoutParams.MATCH_PARENT;
            final View inputArea = window.findViewById(android.R.id.inputArea);
            ViewLayoutUtils.updateLayoutHeightOf(inputArea, layoutHeight);
            ViewLayoutUtils.updateLayoutGravityOf(inputArea, Gravity.BOTTOM);
            ViewLayoutUtils.updateLayoutHeightOf(mInputView, layoutHeight);
            // Landscape trên MIUI/Motorola: inputArea bị giới hạn ở safe-area
            // (nhỏ hơn screen width), mInputView match_parent theo inputArea.
            // Không ép width — để framework/Motorola tự quyết định.
        }
    }

    public int getCurrentAutoCapsState() {
        return mInputLogic.getCurrentAutoCapsState(mSettings.getCurrent());
    }

    public int getCurrentRecapitalizeState() {
        return mInputLogic.getCurrentRecapitalizeState();
    }

    /**
     * @param codePoints code points to get coordinates for.
     * @return x,y coordinates for this keyboard, as a flattened array.
     */
    public int[] getCoordinatesForCurrentKeyboard(final int[] codePoints) {
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        if (null == keyboard) {
            return CoordinateUtils.newCoordinateArray(codePoints.length,
                    Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE);
        }
        return keyboard.getCoordinates(codePoints);
    }

    @Override
    public void onRequestPermissionsResult(boolean allGranted) {
        setNeutralSuggestionStrip();
    }

    public void displaySettingsDialog() {
        launchSettings();
    }

    @Override
    public boolean onCustomRequest(final int requestCode) {
        if (isShowingOptionDialog()) return false;
        switch (requestCode) {
            case Constants.CUSTOM_CODE_SHOW_INPUT_METHOD_PICKER:
                if (mRichImm.hasMultipleEnabledIMEsOrSubtypes(true /* include aux subtypes */)) {
                    mRichImm.getInputMethodManager().showInputMethodPicker();
                    return true;
                }
                return false;
            case Constants.CUSTOM_CODE_SHOW_SOURCE_PICKER:
                // Space long-press → CMkey SOURCE picker (⚙ languages).
                onLanguageMenuRequested();
                return true;
        }
        return false;
    }

    @Override
    public void onMovePointer(int steps) {
        // Translate Mode: space-swipe di chuyển caret của Ô PHỤ dịch, KHÔNG đụng
        // con trỏ ô chính (vốn đang nháy ở đó và không liên quan khi panel mở).
        if (TranslationManager.isTranslateModeActive()) {
            TranslationManager.moveCaretInInput(steps);
            return;
        }
        // for RTL languages we want to invert pointer movement
        if (mRichImm.getCurrentSubtype().isRtlSubtype())
            steps = -steps;

        mInputLogic.finishInput();
        if (steps < 0) {
            int availableCharacters = mInputLogic.mConnection.getTextBeforeCursor(64, 0).length();
            steps = availableCharacters < -steps ? -availableCharacters : steps;
        }
        else if (steps > 0) {
            int availableCharacters = mInputLogic.mConnection.getTextAfterCursor(64, 0).length();
            steps = Math.min(availableCharacters, steps);
        } else
            return;

        int newPosition = mInputLogic.mConnection.mExpectedSelStart + steps;
        mInputLogic.mConnection.setSelection(newPosition, newPosition);
        mInputLogic.restartSuggestionsOnWordTouchedByCursor(mSettings.getCurrent(),
                false, mKeyboardSwitcher.getCurrentKeyboardScriptId());
    }

    private boolean isShowingOptionDialog() {
        return mOptionsDialog != null && mOptionsDialog.isShowing();
    }

    /**
     * Gắn nút X đóng, căn giữa-dọc theo dòng TITLE của popup (không phải góc decor),
     * nên nó nằm ngang hàng với chữ tiêu đề thay vì lệch lên trên.
     */
    private void addDialogCloseButton(final AlertDialog dialog) {
        final Window w = dialog.getWindow();
        if (w == null) return;
        final View decor = w.getDecorView();
        if (!(decor instanceof android.widget.FrameLayout)) return;
        final android.widget.FrameLayout root = (android.widget.FrameLayout) decor;
        final float d = getResources().getDisplayMetrics().density;
        final int size = (int) (32 * d);
        final int m = (int) (8 * d);

        final android.widget.TextView close = new android.widget.TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(16);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> dialog.dismiss());

        // Căn theo title nếu tìm được; không thì rơi về góc phải-trên như cũ.
        final int titleId = getResources().getIdentifier("alertTitle", "id", "android");
        final View title = titleId != 0 ? dialog.findViewById(titleId) : null;
        final android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.END);
        lp.rightMargin = m;
        if (title != null) {
            // Đặt sau khi layout xong: top = tâm title − nửa nút.
            root.post(() -> {
                final int titleCenter = title.getTop() + title.getHeight() / 2;
                lp.topMargin = Math.max(m, titleCenter - size / 2);
                close.setLayoutParams(lp);
            });
        } else {
            lp.topMargin = m;
        }
        close.setLayoutParams(lp);
        root.addView(close);
    }

    /**
     * AlertDialog's contentPanel has weight>0 so it always fills remaining space —
     * capping only lv.height leaves the window full-size with a gap below.
     * Fix: cap lv.height to ~10 rows, then re-set window height to WRAP_CONTENT
     * so the dialog shrinks around the capped list (longer lists scroll inside).
     */
    private static final int DIALOG_LIST_MAX_ROWS = 10;

    private void fitDialogListHeight(final AlertDialog dialog) {
        fitDialogListHeight(dialog, -1);
    }

    /**
     * Overload cho phép cap chiều cao list bằng một giới hạn pixel cứng (ví dụ
     * nửa màn hình). Khi [maxListHeightPx] <= 0 thì rơi về cap theo
     * {@link #DIALOG_LIST_MAX_ROWS} như cũ.
     */
    private void fitDialogListHeight(final AlertDialog dialog, final int maxListHeightPx) {
        final Window w = dialog.getWindow();
        final View list = dialog.findViewById(android.R.id.list);
        if (w == null || !(list instanceof android.widget.ListView)) return;
        final android.widget.ListView lv = (android.widget.ListView) list;
        lv.post(() -> {
            final android.widget.ListAdapter ad = lv.getAdapter();
            if (ad == null) return;
            final int width = View.MeasureSpec.makeMeasureSpec(Math.max(lv.getWidth(), 1),
                    View.MeasureSpec.AT_MOST);
            int rowHeight = 0;
            for (int i = 0; i < ad.getCount(); i++) {
                final View row = ad.getView(i, null, lv);
                row.measure(width,
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                rowHeight = Math.max(rowHeight, row.getMeasuredHeight());
            }
            if (rowHeight <= 0) return;
            final int rowsTotal = ad.getCount();
            final int full = rowHeight * rowsTotal
                    + lv.getDividerHeight() * Math.max(0, rowsTotal - 1)
                    + lv.getPaddingTop() + lv.getPaddingBottom();
            final int cap = maxListHeightPx > 0
                    ? Math.min(maxListHeightPx,
                            rowHeight * DIALOG_LIST_MAX_ROWS
                                    + lv.getDividerHeight() * DIALOG_LIST_MAX_ROWS
                                    + lv.getPaddingTop() + lv.getPaddingBottom())
                    : rowHeight * DIALOG_LIST_MAX_ROWS
                            + lv.getDividerHeight() * DIALOG_LIST_MAX_ROWS
                            + lv.getPaddingTop() + lv.getPaddingBottom();
            final android.view.ViewGroup.LayoutParams lvLp = lv.getLayoutParams();
            if (lvLp != null) {
                lvLp.height = Math.min(full, cap);
                lv.setLayoutParams(lvLp);
            }
            // Window re-wraps around the now-capped list instead of staying full.
            w.setLayout(w.getAttributes().width,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        });
    }

    /**
     * Cap TỔNG chiều cao cửa sổ dialog (gồm title + list + padding + nút X)
     * ở một giới hạn pixel. Set NGAY khi onShow thay vì post — tránh dialog
     * bung full rồi mới co lại (giật UI).
     */
    private void capDialogWindowHeight(final AlertDialog dialog, final int maxWindowPx) {
        final Window w = dialog.getWindow();
        if (w == null) return;
        final WindowManager.LayoutParams lp = w.getAttributes();
        lp.height = Math.min(lp.height > 0 ? lp.height : Integer.MAX_VALUE, maxWindowPx);
        w.setAttributes(lp);
    }

    /**
     * Tăng độ nổi của thanh cuộn ListView trong dialog (nền tím #8470FF):
     * bề ngang +50% so với mặc định theme, thumb sáng tương phản, không fade —
     * người dùng nhìn thấy ngay đây là list cuộn được.
     */
    private void enhanceDialogScrollbar(final android.widget.ListView lv) {
        final float d = getResources().getDisplayMetrics().density;
        // Default scrollbar ~4dp → 6dp ≈ +50%.
        lv.setScrollBarSize((int) (6 * d));
        lv.setScrollbarFadingEnabled(false);
        lv.setVerticalScrollBarEnabled(true);
        // API 29+: custom thumb trắng 75% trên nền tím #8470FF để dễ nhìn.
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            final GradientDrawable thumb = new GradientDrawable();
            thumb.setColor(Color.argb(0xC0, 0xFF, 0xFF, 0xFF));
            thumb.setCornerRadius(3 * d);
            lv.setVerticalScrollbarThumbDrawable(thumb);
        }
    }

    private void forceSwitchSubtypeIfNeeded() {
        final SharedPreferences prefs = DeviceProtectedUtils.getSharedPreferences(this);
        final String customLanguage = prefs.getString("pref_custom_app_language", null);
        if (customLanguage != null) {
            final String currentLocale = mRichImm.getCurrentSubtype().getLocale().toString();
            final String targetLocale = customLanguage.equals("Tiếng Việt") ? "vi" : "en_US";
            if (!currentLocale.equals(targetLocale)) {
                InputMethodSubtype targetSubtype = null;
                final InputMethodInfo myImi = mRichImm.getInputMethodInfoOfThisIme();
                final int count = myImi.getSubtypeCount();
                for (int i = 0; i < count; i++) {
                    final InputMethodSubtype subtype = myImi.getSubtypeAt(i);
                    if (targetLocale.equals(subtype.getLocale())) {
                        targetSubtype = subtype;
                        break;
                    }
                }
                if (targetSubtype != null) {
                    if (getWindow() != null && getWindow().getWindow() != null) {
                        final IBinder token = getWindow().getWindow().getAttributes().token;
                        if (token != null) {
                            mRichImm.setInputMethodAndSubtype(token, targetSubtype);
                        }
                    }
                }
            }
        }
    }

    /**
     * Tra subtype trong TẤT CẢ subtypes mà IME khai báo trong method.xml —
     * KHÔNG chỉ enabled list (user có thể chưa bật lang đó trong hệ thống).
     * Trả subtype khớp locale chính xác, hoặc fallback theo language-part
     * ("fr_CA" → "fr") khi locale đầy đủ không có.
     */
    private InputMethodSubtype findSubtypeByLocaleString(final String localeString) {
        final InputMethodInfo myImi = mRichImm.getInputMethodInfoOfThisIme();
        if (myImi == null) return null;
        InputMethodSubtype fallback = null;
        final int count = myImi.getSubtypeCount();
        for (int i = 0; i < count; i++) {
            final InputMethodSubtype s = myImi.getSubtypeAt(i);
            final String loc = s.getLocale();
            if (localeString.equals(loc)) {
                return s;
            }
            // language-part fallback ("fr" matches "fr", "fr_CA", "fr_CH", "fr_BE")
            final String wantedLang = localeString.split("[_-]")[0];
            if (fallback == null && wantedLang.equals(loc.split("[_-]")[0])) {
                fallback = s;
            }
        }
        return fallback;
    }

    public void switchLanguage(final InputMethodSubtype subtype) {
        final IBinder token = getWindow().getWindow().getAttributes().token;
        mRichImm.setInputMethodAndSubtype(token, subtype);
    }

    // TODO: Revise the language switch key behavior to make it much smarter and more reasonable.
    public void switchToNextSubtype() {
        final IBinder token = getWindow().getWindow().getAttributes().token;
        if (shouldSwitchToOtherInputMethods()) {
            mRichImm.switchToNextInputMethod(token, true /* onlyCurrentIme */);
            return;
        }
        mSubtypeState.switchSubtype(token, mRichImm);
    }

    // TODO: Instead of checking for alphabetic keyboard here, separate keycodes for
    // alphabetic shift and shift while in symbol layout and get rid of this method.
    private int getCodePointForKeyboard(final int codePoint) {
        if (Constants.CODE_SHIFT == codePoint) {
            final Keyboard currentKeyboard = mKeyboardSwitcher.getKeyboard();
            if (null != currentKeyboard && currentKeyboard.mId.isAlphabetKeyboard()) {
                return codePoint;
            }
            return Constants.CODE_SYMBOL_SHIFT;
        }
        return codePoint;
    }

    // Implementation of {@link KeyboardActionListener}.
    private void switchQuickTypingMode(final String mode) {
        mInputLogic.switchTypingMode(mode, mSettings.getCurrent());
        // Đồng bộ sourceId với typing-mode để label "VI ➔ EN" phản ánh đúng.
        TranslateSourceState.setSource(
                TypingModeResolver.VNI.equals(mode) ? "vni"
                        : TypingModeResolver.ENGLISH.equals(mode) ? "en"
                        : "telex");
        if (mSuggestionStripView != null) mSuggestionStripView.updateTargetLangLabel();
        android.widget.Toast.makeText(this, mode.equals(TypingModeResolver.VNI)
                ? getString(R.string.quick_typing_enabled_vni)
                : mode.equals(TypingModeResolver.ENGLISH)
                ? getString(R.string.quick_typing_enabled_english)
                : getString(R.string.quick_typing_enabled_telex),
                android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onCodeInput(final int codePoint, final int x, final int y,
                            final boolean isKeyRepeat) {
        // Custom keycode handling for the language switch menu (ấn giữ icon ⚙️)
        if (codePoint == -1001) {
            launchSettings();
            return;
        } else if (codePoint == -1002) {
            switchQuickTypingMode(TypingModeResolver.TELEX);
            return;
        } else if (codePoint == -1003) {
            switchQuickTypingMode(TypingModeResolver.ENGLISH);
            return;
        } else if (codePoint == -1004) {
            switchQuickTypingMode(TypingModeResolver.VNI);
            return;
        }

        // Translate mode: route keystrokes into the TranslationManager buffer (bypasses combiner).
        if (TranslationManager.isTranslateModeActive()) {
            if (handleTranslateModeInput(codePoint)) return;
        }



        // Everything else (Telex via VietTelexCombiner, Funny Mode, normal typing) flows through
        // the native pipeline. Telex is no longer a hand-rolled buffer here.
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        final int keyX = mainKeyboardView.getKeyX(x);
        final int keyY = mainKeyboardView.getKeyY(y);
        final Event event = createSoftwareKeypressEvent(getCodePointForKeyboard(codePoint),
                keyX, keyY, isKeyRepeat);
        onEvent(event);


    }



    /**
     * Handles a keystroke while AI translate mode is active. Returns true if consumed.
     * Uses TranslationManager's own buffer + preview field, independent of the combiner.
     */
    private boolean handleTranslateModeInput(final int codePoint) {
        final RichInputConnection ic = mInputLogic.mConnection;
        if (codePoint == Constants.CODE_DELETE) {
            TranslationManager.handleBackspace();
            return true;
        } else if (codePoint == Constants.CODE_ENTER) {
            // Enter = chốt câu + dịch luôn, đẩy ra ô chính, rồi XÓA sạch lịch sử
            // ô phụ (raw + engine buffer) — đó là chu kỳ duy nhất hiển thị kết quả.
            final String textToTranslate = TranslationManager.getEngineProcessed();
            android.util.Log.d("CMkeyTranslation", "ENTER processed=\"" + textToTranslate + "\"");
            if (!textToTranslate.isEmpty()) {
                if (hasTranslationOnlineConsent()) {
                    runTranslateEnterCommit();
                } else {
                    showTranslationOnlineConsentDialog();
                }
            } else if (ic != null) {
                ic.commitText("\n", 1);
            }
            return true;
        } else if (codePoint < 0) {
            return false; // modifier/layout key — let it fall through to the native path
        } else {
            char c = (char) codePoint;
            if (Character.isLetter(c)) {
                final int shiftMode = mKeyboardSwitcher.getKeyboardShiftMode();
                if (shiftMode == WordComposer.CAPS_MODE_MANUAL_SHIFTED
                        || shiftMode == WordComposer.CAPS_MODE_AUTO_SHIFTED
                        || shiftMode == WordComposer.CAPS_MODE_MANUAL_SHIFT_LOCKED) {
                    c = Character.toUpperCase(c);
                }
            }
            // Mọi ký tự (chữ, số, space, . ? ! , ; : ...) đều gom vào buffer —
            // chỉ Enter mới flush. Space cũng vào buffer để giữ ngữ cảnh câu.
            TranslationManager.handleTextInput(c);
            // Auto-caps trong ô phụ: giống luồng cũ, hạ shift sau mỗi chữ cái.
            if (Character.isLetter(c)
                    && mKeyboardSwitcher.getKeyboardShiftMode()
                            != WordComposer.CAPS_MODE_MANUAL_SHIFT_LOCKED) {
                mKeyboardSwitcher.setShifted(false);
            }
            return true;
        }
    }

    private boolean hasTranslationOnlineConsent() {
        return DeviceProtectedUtils.getSharedPreferences(this)
                .getBoolean(PREF_TRANSLATION_ONLINE_CONSENT, false);
    }

    /**
     * Ask once immediately before the first online translation request. Cancel keeps the
     * translation field untouched, so the next Enter can ask again for the same text.
     */
    private void showTranslationOnlineConsentDialog() {
        if (mTranslationConsentDialog != null && mTranslationConsentDialog.isShowing()) {
            return;
        }
        final android.view.View keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView == null || keyboardView.getWindowToken() == null) {
            return;
        }
        final Context dialogContext = DialogUtils.applyAppLocale(
                DialogUtils.getPlatformDialogThemeContext(this));
        final AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                .setMessage(R.string.translate_online_consent_message)
                .setNegativeButton(R.string.translate_online_consent_cancel, null)
                .setPositiveButton(R.string.translate_online_consent_accept, (ignored, which) -> {
                    DeviceProtectedUtils.getSharedPreferences(this).edit()
                            .putBoolean(PREF_TRANSLATION_ONLINE_CONSENT, true).apply();
                    mTranslationConsentDialog = null;
                    runTranslateEnterCommit();
                })
                .create();
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnShowListener(ignored -> {
            final Window dialogWindow = dialog.getWindow();
            if (dialogWindow != null) {
                final GradientDrawable background = new GradientDrawable();
                background.setColor(Color.WHITE);
                background.setCornerRadius(getResources().getDisplayMetrics().density * 20.0f);
                dialogWindow.setBackgroundDrawable(background);
                final int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
                dialogWindow.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            }
            final TextView message = dialog.findViewById(android.R.id.message);
            if (message != null) {
                message.setTextColor(Color.rgb(132, 112, 255));
            }
            final TextView cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (cancel != null) {
                cancel.setTextColor(Color.rgb(132, 112, 255));
            }
            final TextView accept = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (accept != null) {
                accept.setTextColor(Color.rgb(132, 112, 255));
            }
        });
        dialog.setOnDismissListener(ignored -> {
            if (mTranslationConsentDialog == dialog) {
                mTranslationConsentDialog = null;
            }
        });
        mTranslationConsentDialog = dialog;
        showOptionDialog(dialog);
    }

    /**
     * Enter-translate: đọc text hiện có trong ô phụ (getEngineProcessed), bắn
     * translateText async → commit kết quả vào ô chính → xóa buffer ô phụ.
     */
    private void runTranslateEnterCommit() {
        final boolean isCombat = GhostEngine.isCombatModeActive();
        final String textToTranslate = TranslationManager.getEngineProcessed();
        if (textToTranslate.isEmpty()) return;
        TranslationManager.translateText(textToTranslate, new kotlin.jvm.functions.Function1<String, kotlin.Unit>() {
            @Override
            public kotlin.Unit invoke(String translatedText) {
                String finalText = TranslationManager.applySourceCasing(textToTranslate, translatedText);
                if (isCombat) finalText = GhostEngine.applyGhostFilter(finalText);
                // Lấy connection LIVE lúc callback về — nếu null (field đổi/keyboard
                // hide giữa chờ mạng) thì retry một nhịp ngắn thay vì nuốt kết quả.
                commitTranslationWhenReady(finalText, 0);
                return kotlin.Unit.INSTANCE;
            }
        });
        // Wipe lịch sử ô phụ cho lượt sau — cancelInFlight=false để không hủy
        // request translate vừa bắn (nuốt callback → "không có kết quả").
        TranslationManager.clearInput(false);
        TranslationManager.updateInputViewText();
    }

    /**
     * Commit bản dịch vào ô chính. Nếu InputConnection hiện null (field đổi /
     * keyboard ẩn ngay khi chờ mạng), retry một nhịp nhỏ trên main thread thay
     * vì nuốt kết quả — trường hợp editor thật sự chết thì bỏ sau vài lần thử.
     */
    private void commitTranslationWhenReady(final String finalText, final int attempt) {
        if (attempt > 6) {
            android.util.Log.w("CMkeyTranslation", "drop result — no input connection after retries: \"" + finalText + "\"");
            return;
        }
        final android.view.inputmethod.InputConnection liveIc = getCurrentInputConnection();
        if (liveIc != null) {
            android.util.Log.d("CMkeyTranslation", "result=\"" + finalText + "\" attempt=" + attempt);
            liveIc.commitText(finalText, 1);
            liveIc.finishComposingText();
        } else {
            android.util.Log.w("CMkeyTranslation", "no IC yet, retry " + attempt);
            mHandler.postDelayed(() -> commitTranslationWhenReady(finalText, attempt + 1), 350);
        }
    }


    // This method is public for testability of LatinIME, but also in the future it should
    // completely replace #onCodeInput.
    public void onEvent(@Nonnull final Event event) {
        if (Constants.CODE_SHORTCUT == event.getMKeyCode()) {
            onVoiceInputStarted(false);
            return;
        }
        final InputTransaction completeInputTransaction =
                mInputLogic.onCodeInput(mSettings.getCurrent(), event,
                        mKeyboardSwitcher.getKeyboardShiftMode(),
                        mKeyboardSwitcher.getCurrentKeyboardScriptId(), mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        mKeyboardSwitcher.onEvent(event, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
    }

    // A helper method to split the code point and the key code. Ultimately, they should not be
    // squashed into the same variable, and this method should be removed.
    // public for testing, as we don't want to copy the same logic into test code
    @Nonnull
    public static Event createSoftwareKeypressEvent(final int keyCodeOrCodePoint, final int keyX,
                                                    final int keyY, final boolean isKeyRepeat) {
        final int keyCode;
        final int codePoint;
        if (keyCodeOrCodePoint <= 0) {
            keyCode = keyCodeOrCodePoint;
            codePoint = Event.NOT_A_CODE_POINT;
        } else {
            keyCode = Event.NOT_A_KEY_CODE;
            codePoint = keyCodeOrCodePoint;
        }
        return Event.createSoftwareKeypressEvent(codePoint, keyCode, keyX, keyY, isKeyRepeat);
    }

    // Called from PointerTracker through the KeyboardActionListener interface
    @Override
    public void onTextInput(final String rawText) {
        // Translate mode: a text-output key (e.g. punctuation emitted as keyOutputText) must
        // NOT go through the normal InputLogic path — that inserts the char into the field
        // AND TranslationManager's own commit also writes it → "dấu kết câu bị nhân 2".
        // Route the char into the translate buffer/commit path instead so it is handled once.
        if (TranslationManager.isTranslateModeActive() && rawText != null && rawText.length() == 1) {
            final char c = rawText.charAt(0);
            if (handleTranslateModeInput((int) c)) {
                return;
            }
        }
        if (rawText != null && isEmojiString(rawText)) {
            // finish any in-progress combiner composing word, then commit the emoji
            mInputLogic.finishInput();
            final RichInputConnection ic = mInputLogic.mConnection;
            if (ic != null) {
                ic.commitText(rawText, 1);
            }
            return;
        }
        // TODO: have the keyboard pass the correct key code when we need it.
        final Event event = Event.createSoftwareTextEvent(rawText, Constants.CODE_OUTPUT_TEXT);
        final InputTransaction completeInputTransaction =
                mInputLogic.onTextInput(mSettings.getCurrent(), event,
                        mKeyboardSwitcher.getKeyboardShiftMode(), mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        mKeyboardSwitcher.onEvent(event, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
    }

    private boolean isEmojiString(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            if (codePoint > 0xFFFF || Character.getType(codePoint) == Character.OTHER_SYMBOL) {
                return true;
            }
            i += Character.charCount(codePoint);
        }
        return false;
    }

    @Override
    public void onStartBatchInput() {
        mInputLogic.onStartBatchInput(mSettings.getCurrent(), mKeyboardSwitcher, mHandler);
        mGestureConsumer.onGestureStarted(
                mRichImm.getCurrentSubtypeLocale(),
                mKeyboardSwitcher.getKeyboard());
    }

    @Override
    public void onUpdateBatchInput(final InputPointers batchPointers) {
        mInputLogic.onUpdateBatchInput(batchPointers);
    }

    @Override
    public void onEndBatchInput(final InputPointers batchPointers) {
        mInputLogic.onEndBatchInput(batchPointers);
        mGestureConsumer.onGestureCompleted(batchPointers);
    }

    @Override
    public void onCancelBatchInput() {
        mInputLogic.onCancelBatchInput(mHandler);
        mGestureConsumer.onGestureCanceled();
    }

    /**
     * To be called after the InputLogic has gotten a chance to act on the suggested words by the
     * IME for the full gesture, possibly updating the TextView to reflect the first suggestion.
     * <p>
     * This method must be run on the UI Thread.
     * @param suggestedWords suggested words by the IME for the full gesture.
     */
    public void onTailBatchInputResultShown(final SuggestedWords suggestedWords) {
        mGestureConsumer.onImeSuggestionsProcessed(suggestedWords,
                mInputLogic.getComposingStart(), mInputLogic.getComposingLength(),
                mDictionaryFacilitator);
    }

    // This method must run on the UI Thread.
    void showGesturePreviewAndSuggestionStrip(@Nonnull final SuggestedWords suggestedWords,
                                              final boolean dismissGestureFloatingPreviewText) {
        showSuggestionStrip(suggestedWords);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        mainKeyboardView.showGestureFloatingPreviewText(suggestedWords,
                dismissGestureFloatingPreviewText /* dismissDelayed */);
    }

    // Called from PointerTracker through the KeyboardActionListener interface
    @Override
    public void onFinishSlidingInput() {
        // User finished sliding input.
        mKeyboardSwitcher.onFinishSlidingInput(getCurrentAutoCapsState(),
                getCurrentRecapitalizeState());
    }

    // Called from PointerTracker through the KeyboardActionListener interface
    @Override
    public void onCancelInput() {
        // User released a finger outside any key
        // Nothing to do so far.
    }

    public boolean hasSuggestionStripView() {
        return null != mSuggestionStripView;
    }

    private void setSuggestedWords(final SuggestedWords suggestedWords) {
        mInputLogic.setSuggestedWords(suggestedWords);
        // Không bỏ qua khi translate mode — strip vẫn hiển thị gợi ý cuối của
        // ô chính (hoặc trống) cho consistent UI.
        final SettingsValues currentSettingsValues = mSettings.getCurrent();
        // TODO: Modify this when we support suggestions with hard keyboard
        if (!hasSuggestionStripView()) {
            return;
        }
        if (!onEvaluateInputViewShown()) {
            return;
        }

        final boolean shouldShowSuggestionCandidates =
                currentSettingsValues.mInputAttributes.mShouldShowSuggestions
                        && currentSettingsValues.isSuggestionsEnabledPerUserSettings();
        final boolean shouldShowSuggestionsStripUnlessPassword = currentSettingsValues.mShowsVoiceInputKey
                || currentSettingsValues.mShowsClipboardKey
                || shouldShowSuggestionCandidates
                || currentSettingsValues.isApplicationSpecifiedCompletionsOn();
        final boolean shouldShowSuggestionsStrip = shouldShowSuggestionsStripUnlessPassword
                && (!currentSettingsValues.mInputAttributes.mIsPasswordField || currentSettingsValues.mShowsClipboardKey);
        mSuggestionStripView.updateVisibility(shouldShowSuggestionsStrip, isFullscreenMode());
        if (!shouldShowSuggestionsStrip) {
            return;
        }

        final boolean isEmptyApplicationSpecifiedCompletions =
                currentSettingsValues.isApplicationSpecifiedCompletionsOn()
                        && suggestedWords.isEmpty();
        final boolean noSuggestionsFromDictionaries = suggestedWords.isEmpty()
                || suggestedWords.isPunctuationSuggestions()
                || isEmptyApplicationSpecifiedCompletions;
        final boolean isBeginningOfSentencePrediction = (suggestedWords.mInputStyle
                == SuggestedWords.INPUT_STYLE_BEGINNING_OF_SENTENCE_PREDICTION);
        final boolean noSuggestionsToOverrideImportantNotice = noSuggestionsFromDictionaries
                || isBeginningOfSentencePrediction;

        if (currentSettingsValues.isSuggestionsEnabledPerUserSettings()
                || currentSettingsValues.isApplicationSpecifiedCompletionsOn()
                // We should clear the contextual strip if there is no suggestion from dictionaries.
                || noSuggestionsFromDictionaries) {
            mSuggestionStripView.setSuggestions(suggestedWords,
                    mRichImm.getCurrentSubtype().isRtlSubtype());
        }
    }

    // TODO[IL]: Move this out of LatinIME.
    public void getSuggestedWords(final int inputStyle, final int sequenceNumber,
                                  final OnGetSuggestedWordsCallback callback) {
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        if (keyboard == null) {
            callback.onGetSuggestedWords(SuggestedWords.getEmptyInstance());
            return;
        }
        mInputLogic.getSuggestedWords(mSettings.getCurrent(), keyboard,
                mKeyboardSwitcher.getKeyboardShiftMode(), inputStyle, sequenceNumber, callback);
    }

    @Override
    public void showSuggestionStrip(final SuggestedWords suggestedWords) {
        if (suggestedWords.isEmpty()) {
            setNeutralSuggestionStrip();
        } else {
            setSuggestedWords(suggestedWords);
        }
        // Cache the auto-correction in accessibility code so we can speak it if the user
        // touches a key that will insert it.
        AccessibilityUtils.Companion.getInstance().setAutoCorrection(suggestedWords);
    }

    @Override
    public void onTranslationResult(String translatedText, boolean shouldCommit) {
        final RichInputConnection ic = mInputLogic.mConnection;
        if (ic == null) return;

        String result = translatedText;
        if (GhostEngine.isCombatModeActive() && !result.isEmpty()) {
            result = GhostEngine.applyGhostFilter(result);
        }

        if (shouldCommit) {
            // Commit: commitText(result) thay thế span composing (preview) nếu còn, chèn mới
            // nếu không — KHÔNG bao giờ gọi finishComposingText() trước vì nó sẽ commit luôn
            // preview rồi commitText thêm lần nữa → nhân đôi (bug cũ).
            // Sau đó finishComposingText() ĐÓNG sạch span còn treo để con trỏ không bị neo về
            // đầu trường — lỗi "con trỏ nhảy đầu câu" / "vế sau gõ vào vị trí 0".
            final android.view.inputmethod.InputConnection rawIc = getCurrentInputConnection();
            if (rawIc != null) {
                rawIc.commitText(result, 1);      // chèn bản dịch, con trỏ đứng sau nó
                rawIc.finishComposingText();      // đóng mọi composing span còn sót
            }
        } else {
            // Live preview while typing: show underlined composing text
            ic.setComposingText(result, 1);
        }
    }

    /** True nếu editor hiện còn một vùng composing đang treo (preview dịch chưa commit). */

    // Called from {@link SuggestionStripView} through the {@link SuggestionStripView#Listener}
    // interface
    @Override
    public void pickSuggestionManually(final SuggestedWordInfo suggestionInfo) {
        final InputTransaction completeInputTransaction = mInputLogic.onPickSuggestionManually(
                mSettings.getCurrent(), suggestionInfo,
                mKeyboardSwitcher.getKeyboardShiftMode(),
                mKeyboardSwitcher.getCurrentKeyboardScriptId(),
                mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
    }
 
    @Override
    public void setImeWindowFocusable(boolean focusable) {
        // CỐ Ý KHÔNG clear FLAG_NOT_FOCUSABLE khi bật chế độ dịch.
        // Trước đây clearFlags(FLAG_NOT_FOCUSABLE) làm cửa sổ bàn phím giành window focus
        // để ô nhập phụ có con trỏ + menu dán. Nhưng khi đó Shopee chat (và một số app khác)
        // coi như editor của app mất focus → hệ thống gọi hideWindow() → bàn phím tụt xuống
        // ngay khi vừa bấm icon Dịch (đã xác nhận qua logcat: hasWindowFocus true → hideWindow).
        // Ô nhập phụ KHÔNG cần window focus để gõ vì mọi phím đã được route qua bàn phím
        // (handleTranslateModeInput). Bỏ hẳn để bàn phím không bao giờ tự giành focus.
        // Đánh đổi: ô dịch mất con trỏ nhấp nháy + không chạm-giữ để dán (gõ + dịch vẫn OK).
    }

    /**
     * YÊU CẦU II — nút Đóng (X) ô dịch: chốt cứng mọi văn bản đang soạn ở ứng dụng ngoài.
     * finishComposingText() kết thúc trạng thái composing (xóa gạch chân) để bản dịch trước
     * đó được đóng băng trên màn hình chính, rồi trả luồng nhập về bàn phím bình thường.
     */
    @Override
    public void onTranslationClosed() {
        final android.view.inputmethod.InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            ic.finishComposingText();
        }
    }

    /**
     * Ấn giữ icon ⚙️ trên thanh công cụ → menu đổi ngôn ngữ gõ nhanh.
     * Dùng AlertDialog qua {@link #showOptionDialog} (TYPE_APPLICATION_ATTACHED_DIALOG +
     * FLAG_ALT_FOCUSABLE_IM) nên KHÔNG giật focus khỏi IME → bàn phím không bị tụt.
     */
    /**
     * Tap vào nhãn "VI ➔ XX" trên thanh dịch → hoán đổi THẬT source ↔ target.
     *
     * Khác với cờ "forward" cũ (chỉ lật nhãn mà source/layout giữ nguyên), hàm
     * này resolve cặp mới rồi đổi cùng lúc:
     *   - TranslateSourceState source  ← target cũ (fold vùng + nhớ telex/vni)
     *   - TranslationManager target    ← source cũ
     *   - subtype/layout bàn phím      ← layoutLocale của source mới (voice/paste
     *                                   only giữ layout cũ)
     *   - typing-mode Telex/VNI/English ← chỉ đồng bộ khi source mới là một trong 3
     *   - hint ô phụ + nhãn strip + nhãn Space + voice locale
     *
     * Buffer đang gõ được GIỮ và dịch lại theo cặp mới — không clear.
     */
    @Override
    public void onSwapDirectionRequested() {
        final String oldTargetCode = TranslationManager.getCurrentTargetLanguage().getCode();
        final String oldSourceCode = TranslationManager.sourceLangCode();

        final String newSourceId;
        final String newTargetCode;
        if (TranslateSourceState.LANG_AUTO.equals(oldSourceCode)) {
            // auto is input-only: swap the old target into the input picker and
            // use the nearest detected language as the new output.
            newSourceId = TranslateSourceState.resolveTargetCodeToSourceId(oldTargetCode);
            String detected = TranslationManager.getLastDetectedSourceLang();
            if (detected == null || detected.isEmpty() || "auto".equals(detected)) {
                detected = "vi".equals(oldTargetCode) ? "en" : "vi";
            }
            newTargetCode = detected;
        } else {
            // Source mới = target cũ (fold vùng, nhớ telex/vni, alias iw/zh/sr).
            newSourceId = TranslateSourceState.resolveTargetCodeToSourceId(oldTargetCode);
            String resolvedSourceCode = "en";
            for (final TranslateSourceState.SourceChoice s : TranslateSourceState.getSOURCES()) {
                if (s.getId().equals(newSourceId)) {
                    resolvedSourceCode = s.getSourceCode();
                    break;
                }
            }
            // Target mới = source cũ (BCP-47 gốc — engine dịch dùng mã này).
            String target = oldSourceCode;
            if (resolvedSourceCode.equals(target)) {
                target = "en".equals(resolvedSourceCode) ? "vi" : "en";
            }
            newTargetCode = target;
        }

        // 3) Áp dụng cả hai phía qua TranslationManager (persist + identity guard
        //    + giữ buffer + dịch lại preview).
        TranslationManager.applySourceTargetPair(newSourceId, newTargetCode);

        // 4) Layout/subtype theo source mới — tái dùng luồng source-picker.
        final TranslateSourceState.SourceChoice newChoice = TranslateSourceState.current();
        final String layoutLocale = newChoice.getLayoutLocale();
        if (layoutLocale != null) {
            final InputMethodSubtype subtype = findSubtypeByLocaleString(layoutLocale);
            if (subtype != null) {
                switchLanguage(subtype);
            } else {
                android.util.Log.w(TAG, "No subtype found for locale=" + layoutLocale);
            }
        }
        // layoutLocale == null (JA/KO/zh-CN/zh-TW voice/paste-only): giữ layout hiện
        // tại — không có subtype phù hợp, gõ Latin/paste/voice vẫn hoạt động.

        // 5) Typing-mode chỉ đồng bộ khi source mới là Telex/VNI/English — các
        //    nguồn khác (FR/DE/…, JA/KO/ZH) không thuộc hệ typing-mode, không
        //    được gọi switchQuickTypingMode vì nó sẽ ghi đè sourceId.
        final String nid = newChoice.getId();
        if ("telex".equals(nid)) {
            mInputLogic.switchTypingMode(TypingModeResolver.TELEX, mSettings.getCurrent());
        } else if ("vni".equals(nid)) {
            mInputLogic.switchTypingMode(TypingModeResolver.VNI, mSettings.getCurrent());
        } else if ("en".equals(nid)) {
            mInputLogic.switchTypingMode(TypingModeResolver.ENGLISH, mSettings.getCurrent());
        }

        // 6) Refresh mọi label/hint/nhãn Space — không cần đóng-mở panel.
        if (hasSuggestionStripView()) {
            mSuggestionStripView.updateTargetLangLabel();   // arrow row + picker chip + style chip
            mSuggestionStripView.invalidateSpacebarSource(); // repaint nhãn source trên Space
        }
    }

    /**
     * Ấn giữ icon ⚙️ trên thanh công cụ → menu chọn NGUỒN DỊCH.
     * 3 mục đầu (Telex/VNI/English) couple với TypingModeResolver — đổi luôn
     * typing-mode của bàn phím chính. Các mục còn lại chỉ đổi nguồn dịch và
     * (nếu có layout sẵn) đổi subtype bàn phím.
     */
    @Override
    public void onLanguageMenuRequested() {
        if (isShowingOptionDialog()) {
            return;
        }
        final java.util.List<TranslateSourceState.SourceChoice> sources =
                TranslateSourceState.getSOURCES();
        final java.util.Map<String, TranslateSourceState.SourceChoice> byId =
                new java.util.HashMap<>();
        final java.util.List<String> allIds = new java.util.ArrayList<>();
        for (final TranslateSourceState.SourceChoice s : sources) {
            byId.put(s.getId(), s);
            allIds.add(s.getId());
        }

        final StringLabeler labeler = id -> {
            final TranslateSourceState.SourceChoice s = byId.get(id);
            if (s == null) return null;
            final String label = TranslateSourceState.LANG_AUTO.equals(s.getId())
                    ? getString(R.string.translate_source_auto) : s.getLabel();
            return s.getFlag() + " " + label
                    + (s.getVoicePasteOnly() ? "  (Voice/Paste)" : "");
        };

        final java.util.function.BiConsumer<String, Boolean> onStar = (id, starredFlag) -> {
            if (starredFlag) RecentLanguages.removeSource(this, id);
            else RecentLanguages.pushSource(this, id);
        };
        final java.util.function.Consumer<String> onPick = id -> {
            final TranslateSourceState.SourceChoice choice = byId.get(id);
            if (choice == null) return;
            // 3 mục đầu couple với typing-mode bàn phím chính —
            // switchQuickTypingMode() đã tự gọi TranslateSourceState.setSource().
            if ("telex".equals(id)) switchQuickTypingMode(TypingModeResolver.TELEX);
            else if ("vni".equals(id)) switchQuickTypingMode(TypingModeResolver.VNI);
            else if ("en".equals(id)) switchQuickTypingMode(TypingModeResolver.ENGLISH);
            else TranslateSourceState.setSource(id);
            TranslationManager.onSourceChanged();
            final String layoutLocale = choice.getLayoutLocale();
            if (layoutLocale != null) {
                final InputMethodSubtype subtype = findSubtypeByLocaleString(layoutLocale);
                if (subtype != null) {
                    switchLanguage(subtype);
                } else {
                    android.util.Log.w(TAG, "No subtype found for locale=" + layoutLocale);
                }
            }
            if (hasSuggestionStripView()) {
                mSuggestionStripView.updateTargetLangLabel();
            }
        };

        showLangPickerDialog(getString(R.string.quick_typing_title),
                allIds, labeler, () -> RecentLanguages.recentSources(this), onPick, onStar);
    }

    /**
     * Ấn-giữ icon 🌐 Dịch (hoặc chip phong cách) → popup chọn phong cách dịch.
     * Tính năng Premium: chỉ mở khi còn hạn 3 ngày kể từ rewarded-ad unlock.
     * Dùng {@link #showOptionDialog} (attached-dialog) để không giật focus IME.
     */
    @Override
    public void onTranslateStyleMenuRequested() {
        if (!PremiumGate.isPremiumActive(this)) {
            // Hết hạn / chưa mở Premium — báo cho user biết phải xem ad để mở lại.
            android.widget.Toast.makeText(this,
                    getString(R.string.premium_ad_gate_message,
                            PremiumGate.adRewardWindowDays(this)),
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        if (isShowingOptionDialog()) {
            return;
        }
        final CharSequence[] items = new CharSequence[] {
                getString(R.string.translate_style_natural),
                getString(R.string.translate_style_formal) };
        final int checkedItem = TranslationManager.getCurrentStyle().ordinal();
        final DialogInterface.OnClickListener listener = new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface di, int position) {
                final org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateStyles.Style s =
                        position == 1 ? org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateStyles.Style.FORMAL
                        : org.dslul.openboard.inputmethod.latin.cloudtranslate.TranslateStyles.Style.NATURAL;
                TranslationManager.setStyle(s);
                if (hasSuggestionStripView()) {
                    mSuggestionStripView.updateTargetLangLabel();
                }
                di.dismiss();
            }
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(
                DialogUtils.getPlatformDialogThemeContext(this));
        builder.setSingleChoiceItems(items, checkedItem, listener)
                .setTitle(R.string.translate_style_menu_title);
        final AlertDialog dialog = builder.create();
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnShowListener(ignored -> {
            final Window dialogWindow = dialog.getWindow();
            if (dialogWindow != null) {
                final GradientDrawable background = new GradientDrawable();
                background.setColor(Color.rgb(132, 112, 255));
                background.setCornerRadius(getResources().getDisplayMetrics().density * 22.0f);
                dialogWindow.setBackgroundDrawable(background);
            }
            final int padding = (int) (getResources().getDisplayMetrics().density * 4.0f);
            final View list = dialog.findViewById(android.R.id.list);
            if (list != null) {
                list.setPadding(padding, 0, padding, padding);
                if (list instanceof android.widget.ListView) {
                    ((android.widget.ListView) list).setDivider(null);
                    ((android.widget.ListView) list).setDividerHeight(0);
                }
            }
            addDialogCloseButton(dialog);
            fitDialogListHeight(dialog);
        });
        showOptionDialog(dialog);
    }

    /** Cho một id ngôn ngữ → nhãn dòng (flag + tên, có thể kèm chú thích). */
    private interface StringLabeler {
        String labelOf(String id);
    }

    /**
     * Bảng chọn ngôn ngữ chung (source hoặc target) — một dòng:
     *   [flag + tên]  <flex>  [⭐ nhạt = thêm / ⭐ vàng → X = gỡ]
     * `starredIds` = tập id đang trong nhóm "thường dùng"; `onStar(id)` bấm sao.
     * `onPick(id)` chọn ngôn ngữ (đóng dialog).
     */
    private android.widget.ListAdapter langRowAdapter(
            final java.util.List<String> labels,
            final java.util.List<String> ids,
            final java.util.Set<String> starredIds,
            final java.util.List<Integer> recentRows,
            final java.util.function.BiConsumer<String, Boolean> onStarToggle,
            final java.util.function.Consumer<String> onPick) {
        final android.content.Context ctx = this;
        return new android.widget.BaseAdapter() {
            @Override public int getCount() { return labels.size(); }
            @Override public Object getItem(int i) { return labels.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public boolean isEnabled(int position) {
                // divider rows (id null) are not selectable
                return ids.get(position) != null;
            }
            @Override public android.view.View getView(int position, android.view.View convertView,
                    android.view.ViewGroup parent) {
                android.view.View row = convertView;
                if (row == null) {
                    row = android.view.LayoutInflater.from(ctx).inflate(
                            R.layout.translation_lang_row, parent, false);
                }
                final android.widget.TextView label = row.findViewById(R.id.tv_lang_label);
                final android.widget.TextView star = row.findViewById(R.id.tv_lang_star);
                final String id = ids.get(position);
                if (id == null) {
                    // divider row (group header) — trong suốt, KHÔNG chip, không
                    // click được. Xóa background chip mà layout mặc định gán.
                    row.setBackground(null);
                    row.setClickable(false);
                    // Header không cần padding chip — thu nhỏ cho gọn.
                    row.setPadding(row.getPaddingLeft(), 0, row.getPaddingRight(), 0);
                    label.setText(labels.get(position));
                    label.setTextColor(0xFFB8AEF8);
                    label.setTextSize(11f);
                    star.setVisibility(android.view.View.GONE);
                    return row;
                }
                // Row ngôn ngữ thật → khôi phục chip bg + clickable + padding
                // (convertView có thể là một header-row đã bị tắt ở lần reuse trước).
                row.setBackgroundResource(R.drawable.lang_row_chip_bg);
                row.setClickable(true);
                final int pv = (int) (11 * getResources().getDisplayMetrics().density);
                final int ph = (int) (12 * getResources().getDisplayMetrics().density);
                row.setPadding(ph, pv, ph, pv);
                label.setText(labels.get(position));
                label.setTextColor(0xFFFFFFFF);
                label.setTextSize(15f);
                final boolean starred = starredIds.contains(id);
                final boolean inRecent = recentRows != null && recentRows.contains(position);
                star.setVisibility(android.view.View.VISIBLE);
                // Nhóm Thường dùng → ✕ gỡ; trong "Tất cả" đã-star → ⭐ vàng (tap
                // cũng gỡ); chưa-star → ☆ nhạt (tap thêm).
                star.setText(inRecent ? "✕" : (starred ? "⭐" : "☆"));
                star.setTextColor((inRecent || starred) ? 0xFFFFD54F : 0xFFB8AEF8);
                star.setOnClickListener(v -> onStarToggle.accept(id, starred));
                // Tap chip → flash sáng để user thấy rõ ngôn ngữ vừa chọn, rồi mới
                // gọi onPick (đóng dialog). Flash chỉ chạy trên chính row đó — không
                // animate cả dialog/ListView, nên chỉ ngôn ngữ được chọn mới nháy.
                final android.view.View chipRow = row;
                row.setOnClickListener(v -> {
                    chipRow.setPressed(true);                // kích state pressed → chip sáng lên
                    chipRow.postOnAnimationDelayed(() ->
                            onPick.accept(id), FLASH_PICK_DELAY_MS);
                });
                return row;
            }
        };
    }

    /**
     * Dựng dialog chọn ngôn ngữ có nhóm "thường dùng" trên đầu.
     * `allIds` = toàn bộ id theo thứ tự gốc; `labeler` biến id → nhãn dòng;
     * `recentSupplier` = list thường-dùng mới nhất (đọc lại mỗi toggle để
     * item nhảy nhóm trực quan ngay trong dialog); `onStar(id,starred)` toggle;
     * `onPick(id)` chọn; title = tiêu đề dialog.
     */
    private void showLangPickerDialog(
            final String title,
            final java.util.List<String> allIds,
            final StringLabeler labeler,
            final java.util.function.Supplier<java.util.List<String>> recentSupplier,
            final java.util.function.Consumer<String> onPick,
            final java.util.function.BiConsumer<String, Boolean> onStarToggle) {
        if (isShowingOptionDialog()) return;
        final java.util.List<String> labels = new java.util.ArrayList<>();
        final java.util.List<String> ids = new java.util.ArrayList<>();
        final java.util.Set<String> starredIds = new java.util.HashSet<>();
        final java.util.List<Integer> recentRows = new java.util.ArrayList<>();
        final android.widget.ListAdapter[] adapterRef = new android.widget.ListAdapter[1];
        final java.util.function.BiConsumer<String, Boolean> rebuildToggle =
                (toggledId, starredFlag) -> {
                    onStarToggle.accept(toggledId, starredFlag);
                    rebuildLangRows(allIds, labeler, recentSupplier, labels, ids,
                            starredIds, recentRows);
                    ((android.widget.BaseAdapter) adapterRef[0]).notifyDataSetChanged();
                };
        rebuildLangRows(allIds, labeler, recentSupplier, labels, ids, starredIds,
                recentRows);
        final android.widget.ListAdapter adapter =
                langRowAdapter(labels, ids, starredIds, recentRows, rebuildToggle, onPick);
        adapterRef[0] = adapter;
        final AlertDialog.Builder builder = new AlertDialog.Builder(
                DialogUtils.getPlatformDialogThemeContext(this));
        final android.widget.ListView lv = new android.widget.ListView(this);
        lv.setAdapter(adapter);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        // Padding dọc để chip đầu/cuối không dính mép bo góc của popup tím —
        // chip ngang đã có margin riêng trong translation_lang_row.
        final int padV = (int) (8 * getResources().getDisplayMetrics().density);
        lv.setPadding(0, padV, 0, padV);
        lv.setClipToPadding(false);
        builder.setView(lv).setTitle(title);
        final AlertDialog dialog = builder.create();
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnShowListener(ignored -> {
            final Window dialogWindow = dialog.getWindow();
            if (dialogWindow != null) {
                final GradientDrawable background = new GradientDrawable();
                background.setColor(Color.rgb(132, 112, 255));
                background.setCornerRadius(getResources().getDisplayMetrics().density * 22.0f);
                dialogWindow.setBackgroundDrawable(background);
                // Width rõ → star/X bám mép phải dialog, không cuốn theo nhãn.
                final int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
                dialogWindow.setLayout(w, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            addDialogCloseButton(dialog);
            final int halfScreenPx = getResources().getDisplayMetrics().heightPixels / 2;
            capDialogWindowHeight(dialog, halfScreenPx);
        });
        showOptionDialog(dialog);
    }

    /**
     * Xây lại [header "Thường dùng"][recents][header "Tất cả"][rest] cho
     * `labels`/`ids`/`starredIds` — gọi lại sau mỗi toggle để item nhảy nhóm.
     */
    private void rebuildLangRows(
            final java.util.List<String> allIds,
            final StringLabeler labeler,
            final java.util.function.Supplier<java.util.List<String>> recentSupplier,
            final java.util.List<String> labels,
            final java.util.List<String> ids,
            final java.util.Set<String> starredIds,
            final java.util.List<Integer> recentRows) {
        labels.clear(); ids.clear(); starredIds.clear(); recentRows.clear();
        final java.util.List<String> recents = recentSupplier.get();
        starredIds.addAll(recents);
        labels.add("Thường dùng"); ids.add(null);
        for (final String id : recents) {
            if (labeler.labelOf(id) == null) continue;
            labels.add(labeler.labelOf(id));
            ids.add(id);
            recentRows.add(labels.size() - 1);
        }
        labels.add("Tất cả"); ids.add(null);
        for (final String id : allIds) {
            final String lb = labeler.labelOf(id);
            if (lb == null) continue;
            labels.add(lb);
            ids.add(id);
        }
    }

    /**
     * Tap nhãn nguồn → bảng chọn ngôn ngữ NGUỒN (nhóm thường-dùng + đầy đủ).
     * Mỗi dòng: flag+tên  <flex>  ⭐ (vàng=nhóm thường-dùng→X gỡ, nhạt=thêm).
     */
    @Override
    public void onSourceLanguageMenuRequested() {
        if (isShowingOptionDialog()) return;
        final java.util.List<TranslateSourceState.SourceChoice> sources =
                TranslateSourceState.getSOURCES();
        final java.util.Map<String, TranslateSourceState.SourceChoice> byId = new java.util.HashMap<>();
        final java.util.List<String> allIds = new java.util.ArrayList<>();
        for (final TranslateSourceState.SourceChoice s : sources) {
            byId.put(s.getId(), s);
            allIds.add(s.getId());
        }

        final StringLabeler labeler = id -> {
            final TranslateSourceState.SourceChoice s = byId.get(id);
            if (s == null) return null;
            final String label = TranslateSourceState.LANG_AUTO.equals(s.getId())
                    ? getString(R.string.translate_source_auto) : s.getLabel();
            return s.getFlag() + " " + label
                    + (s.getVoicePasteOnly() ? "  (Voice/Paste)" : "");
        };

        final java.util.function.BiConsumer<String, Boolean> onStar = (id, starredFlag) -> {
            if (starredFlag) RecentLanguages.removeSource(this, id);
            else RecentLanguages.pushSource(this, id);
        };
        final java.util.function.Consumer<String> onPick = id -> {
            final TranslateSourceState.SourceChoice choice = byId.get(id);
            if (choice == null) return;
            if ("telex".equals(id)) switchQuickTypingMode(TypingModeResolver.TELEX);
            else if ("vni".equals(id)) switchQuickTypingMode(TypingModeResolver.VNI);
            else if ("en".equals(id)) switchQuickTypingMode(TypingModeResolver.ENGLISH);
            else TranslateSourceState.setSource(id);
            TranslationManager.onSourceChanged();
            final String layoutLocale = choice.getLayoutLocale();
            if (layoutLocale != null) {
                final InputMethodSubtype subtype = findSubtypeByLocaleString(layoutLocale);
                if (subtype != null) switchLanguage(subtype);
            }
            if (hasSuggestionStripView()) mSuggestionStripView.updateTargetLangLabel();
        };

        showLangPickerDialog(getString(R.string.quick_typing_title),
                allIds, labeler, () -> RecentLanguages.recentSources(this), onPick, onStar);
    }

    /**
     * Ấn-giữ nhãn "VI ➔ XX" trên thanh dịch → popup chọn ngôn ngữ ĐÍCH.
     * Bậc 0 của multi-language: chỉ mở rộng đầu ra; nguồn vẫn VI ↔ EN, tap vẫn đảo chiều.
     * Không gate Premium — đích nhiều ngôn ngữ là tính năng cốt lõi, khác với phong cách.
     */
    @Override
    public void onTranslateTargetMenuRequested() {
        if (isShowingOptionDialog()) return;
        final java.util.List<TranslationManager.TargetLanguage> targets =
                TranslationManager.getSupportedLanguages();
        final java.util.Map<String, TranslationManager.TargetLanguage> byCode =
                new java.util.HashMap<>();
        final java.util.List<String> allIds = new java.util.ArrayList<>();
        for (final TranslationManager.TargetLanguage t : targets) {
            byCode.put(t.getCode(), t);
            allIds.add(t.getCode());
        }

        final StringLabeler labeler = code -> {
            final TranslationManager.TargetLanguage t = byCode.get(code);
            return t == null ? null : t.getFlag() + " " + t.getDisplayName();
        };

        final java.util.function.BiConsumer<String, Boolean> onStar = (code, starredFlag) -> {
            if (starredFlag) RecentLanguages.removeTarget(this, code);
            else RecentLanguages.pushTarget(this, code);
        };
        final java.util.function.Consumer<String> onPick = code -> {
            TranslationManager.setTargetLanguage(code);
            if (hasSuggestionStripView()) mSuggestionStripView.updateTargetLangLabel();
        };

        showLangPickerDialog(getString(R.string.translate_target_menu_title),
                allIds, labeler, () -> RecentLanguages.recentTargets(this), onPick, onStar);
    }

    // This will show either an empty suggestion strip (if prediction is enabled) or
    // punctuation suggestions (if it's disabled).
    @Override
    public void setNeutralSuggestionStrip() {
        final SettingsValues currentSettings = mSettings.getCurrent();
        final SuggestedWords neutralSuggestions = currentSettings.mBigramPredictionEnabled
                ? SuggestedWords.getEmptyInstance()
                : currentSettings.mSpacingAndPunctuations.mSuggestPuncList;
        setSuggestedWords(neutralSuggestions);
    }

    // Outside LatinIME, only used by the {@link InputTestsBase} test suite.
    @UsedForTesting
    void loadKeyboard() {
        // Since we are switching languages, the most urgent thing is to let the keyboard graphics
        // update. LoadKeyboard does that, but we need to wait for buffer flip for it to be on
        // the screen. Anything we do right now will delay this, so wait until the next frame
        // before we do the rest, like reopening dictionaries and updating suggestions. So we
        // post a message.
        mHandler.postReopenDictionaries();
        loadSettings();
        if (mKeyboardSwitcher.getMainKeyboardView() != null) {
            // Reload keyboard because the current language has been changed.
            mKeyboardSwitcher.loadKeyboard(getCurrentInputEditorInfo(), mSettings.getCurrent(),
                    getCurrentAutoCapsState(), getCurrentRecapitalizeState());
        }
    }

    /**
     * After an input transaction has been executed, some state must be updated. This includes
     * the shift state of the keyboard and suggestions. This method looks at the finished
     * inputTransaction to find out what is necessary and updates the state accordingly.
     * @param inputTransaction The transaction that has been executed.
     */
    private void updateStateAfterInputTransaction(final InputTransaction inputTransaction) {
        switch (inputTransaction.getRequiredShiftUpdate()) {
            case InputTransaction.SHIFT_UPDATE_LATER:
                mHandler.postUpdateShiftState();
                break;
            case InputTransaction.SHIFT_UPDATE_NOW:
                mKeyboardSwitcher.requestUpdatingShiftState(getCurrentAutoCapsState(),
                        getCurrentRecapitalizeState());
                break;
            default: // SHIFT_NO_UPDATE
        }
        if (inputTransaction.requiresUpdateSuggestions()) {
            final int inputStyle;
            if (inputTransaction.getMEvent().isSuggestionStripPress()) {
                // Suggestion strip press: no input.
                inputStyle = SuggestedWords.INPUT_STYLE_NONE;
            } else if (inputTransaction.getMEvent().isGesture()) {
                inputStyle = SuggestedWords.INPUT_STYLE_TAIL_BATCH;
            } else {
                inputStyle = SuggestedWords.INPUT_STYLE_TYPING;
            }
            mHandler.postUpdateSuggestionStrip(inputStyle);
        }
        if (inputTransaction.didAffectContents()) {
            mSubtypeState.setCurrentSubtypeHasBeenUsed();
        }
    }

    private void hapticAndAudioFeedback(final int code, final int repeatCount) {
        final MainKeyboardView keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView != null && keyboardView.isInDraggingFinger()) {
            // No need to feedback while finger is dragging.
            return;
        }
        if (repeatCount > 0) {
            if (code == Constants.CODE_DELETE && !mInputLogic.mConnection.canDeleteCharacters()) {
                // No need to feedback when repeat delete key will have no effect.
                return;
            }
            // TODO: Use event time that the last feedback has been generated instead of relying on
            // a repeat count to thin out feedback.
            if (repeatCount % PERIOD_FOR_AUDIO_AND_HAPTIC_FEEDBACK_IN_KEY_REPEAT == 0) {
                return;
            }
        }
        final AudioAndHapticFeedbackManager feedbackManager =
                AudioAndHapticFeedbackManager.getInstance();
        if (repeatCount == 0) {
            // TODO: Reconsider how to perform haptic feedback when repeating key.
            feedbackManager.performHapticFeedback(keyboardView);
        }
        feedbackManager.performAudioFeedback(code);
    }

    @Override
    public void onCombatModeToggled() {
        if (GhostEngine.isCombatModeActive()) {
            // Turning an already-unlocked feature off never needs a gate.
            mInputLogic.finishInput();
            GhostEngine.setCombatModeActive(false);
            DeviceProtectedUtils.getSharedPreferences(this).edit()
                    .putBoolean(PREF_FUNNY_MODE_ACTIVE, false).apply();
            if (hasSuggestionStripView()) {
                mSuggestionStripView.updateCombatModeIconColor();
            }
            return;
        }
        requestPremiumFeature(PremiumGate.FEATURE_FUNNY_MODE);
    }

    @Override
    public void onTranslationIconClicked() {
        if (TranslationManager.isTranslateModeActive()) {
            if (hasSuggestionStripView()) {
                mSuggestionStripView.toggleTranslationUI(false);
            }
            return;
        }
        requestPremiumFeature(PremiumGate.FEATURE_TRANSLATION);
    }

    private void requestPremiumFeature(final String feature) {
        if (PremiumGate.canUsePremiumFeature(this, feature)) {
            activatePremiumFeature(feature);
            return;
        }
        final String popupMode;
        final PremiumGate.EntitlementState state = PremiumGate.getState(
                this, System.currentTimeMillis());
        if (state == PremiumGate.EntitlementState.NOT_STARTED) {
            popupMode = PremiumUnlockActivity.POPUP_MODE_FREE_TRIAL;
        } else {
            popupMode = PremiumUnlockActivity.POPUP_MODE_EXPIRED_SUPPORT;
        }
        showPremiumAttachedDialog(feature, popupMode);
    }

    private void showPremiumAttachedDialog(final String feature, final String popupMode) {
        if (isShowingOptionDialog()) {
            return;
        }
        final Context dialogContext = DialogUtils.applyAppLocale(
                DialogUtils.getPaywallDialogThemeContext(this));
        try {
            final View content = android.view.LayoutInflater.from(dialogContext).inflate(
                    PremiumUnlockActivity.POPUP_MODE_FREE_TRIAL.equals(popupMode)
                            ? R.layout.premium_first_use_dialog : R.layout.premium_paywall_dialog,
                    null, false);
            final AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                    .setView(content)
                    .create();
            dialog.setCancelable(true);
            dialog.setCanceledOnTouchOutside(true);
            if (PremiumUnlockActivity.POPUP_MODE_FREE_TRIAL.equals(popupMode)) {
                bindAttachedTrialDialog(dialog, content, feature);
            } else {
                bindAttachedExpiredDialog(dialog, content, feature);
            }
            dialog.setOnShowListener(ignored -> clearPremiumDialogBackground(dialog, content));
            dialog.setOnDismissListener(ignored -> {
                if (mOptionsDialog == dialog) {
                    mOptionsDialog = null;
                }
            });
            showPremiumOptionDialog(dialog);
            clearPremiumDialogBackground(dialog, content);
            final Window dialogWindow = dialog.getWindow();
            if (dialogWindow != null) {
                dialogWindow.getDecorView().post(
                        () -> clearPremiumDialogBackground(dialog, content));
            }
        } catch (Throwable e) {
            Log.e("CMkeyPaywall", "Dialog error", e);
        }
    }

    private void clearPremiumDialogBackground(final AlertDialog dialog, final View content) {
        final Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        final View decor = window.getDecorView();
        decor.setBackgroundColor(Color.TRANSPARENT);
        decor.setBackground(null);
        decor.setPadding(0, 0, 0, 0);
        decor.setElevation(0f);

        View current = content.getParent() instanceof View
                ? (View) content.getParent() : null;
        while (current != null && current != decor) {
            current.setBackgroundColor(Color.TRANSPARENT);
            current.setBackground(null);
            current.setPadding(0, 0, 0, 0);
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }

        final WindowManager.LayoutParams lp = window.getAttributes();
        lp.format = PixelFormat.TRANSLUCENT;
        window.setAttributes(lp);
    }

    private void bindAttachedTrialDialog(final AlertDialog dialog, final View content,
            final String feature) {
        final TextView close = content.findViewById(R.id.paywall_close);
        final TextView accept = content.findViewById(R.id.premium_first_use_trial);
        final String trialLabel = "3 ngày";
        final String adLabel = PremiumGate.adRewardWindowLabel(this);
        final TextView line1 = content.findViewById(R.id.premium_trial_line_1);
        final TextView line2 = content.findViewById(R.id.premium_trial_line_2);
        final TextView line3 = content.findViewById(R.id.premium_trial_line_3);
        line1.setText(getString(R.string.premium_paywall_trial_line_1, trialLabel));
        line2.setText(getString(R.string.premium_paywall_trial_line_2, adLabel));
        line3.setText(R.string.premium_paywall_trial_line_3);
        close.bringToFront();
        close.setOnClickListener(v -> dialog.dismiss());
        accept.setOnClickListener(v -> {
            if (!PremiumGate.startTrialIfNeeded(this)) {
                dialog.dismiss();
                return;
            }
            PremiumGate.enablePremiumFeatures(this);
            PremiumGate.publishFeatureUnlocked(this, feature);
            dialog.dismiss();
            schedulePremiumExpiry();
            activatePremiumFeature(feature);
        });
    }

    private void bindAttachedExpiredDialog(final AlertDialog dialog, final View content,
            final String feature) {
        final TextView close = content.findViewById(R.id.paywall_close);
        final TextView later = content.findViewById(R.id.paywall_later);
        final TextView ad = content.findViewById(R.id.paywall_ad);
        final TextView buy = content.findViewById(R.id.paywall_buy);
        final TextView restore = content.findViewById(R.id.paywall_restore);
        later.setOnClickListener(v -> dialog.dismiss());
        close.bringToFront();
        close.setOnClickListener(v -> dialog.dismiss());
        final String durationText = PremiumGate.adRewardWindowLabel(this);
        final String adTitle = getString(R.string.premium_watch_ad_title);
        final String adDuration = getString(R.string.premium_paywall_ad_duration, durationText);
        final SpannableStringBuilder adLabel = new SpannableStringBuilder(adTitle)
                .append('\n')
                .append(adDuration);
        adLabel.setSpan(new StyleSpan(Typeface.BOLD), 0, adTitle.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        adLabel.setSpan(new RelativeSizeSpan(11f / 13f), adTitle.length() + 1,
                adLabel.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ad.setGravity(Gravity.CENTER);
        ad.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        ad.setLineSpacing(2f, 1f);
        ad.setText(adLabel);
        ad.setOnClickListener(v -> {
            dialog.dismiss();
            startPremiumUnlockActivity(feature, PremiumGate.ACTION_WATCH_AD, false,
                    PremiumUnlockActivity.POPUP_MODE_EXPIRED_SUPPORT);
        });
        buy.setOnClickListener(v -> {
            dialog.dismiss();
            startPremiumUnlockActivity(feature, PremiumGate.ACTION_BUY_LIFETIME, true,
                    PremiumUnlockActivity.POPUP_MODE_EXPIRED_SUPPORT);
        });
        restore.setOnClickListener(v -> {
            dialog.dismiss();
            android.widget.Toast.makeText(this,
                    R.string.premium_restore_checking, android.widget.Toast.LENGTH_SHORT).show();
            requestPremiumRestoreFromIme();
        });
    }

    /**
     * Launches the paywall popup. NEW_TASK is mandatory from an
     * InputMethodService; NO_ANIMATION keeps the transition from flashing the
     * host app away. The activity sets its own taskAffinity/singleInstance in
     * the manifest so it never replaces the Settings/Main task.
     */
    private void requestPremiumRestoreFromIme() {
        final Intent intent = new Intent(this, PremiumUnlockActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        intent.putExtra(PremiumUnlockActivity.EXTRA_FEATURE, PremiumGate.FEATURE_TRANSLATION);
        intent.putExtra(PremiumUnlockActivity.EXTRA_ACTION, PremiumUnlockActivity.ACTION_RESTORE);
        intent.putExtra(PremiumUnlockActivity.EXTRA_HEADLESS, true);
        startActivity(intent);
    }

    private void startPremiumUnlockActivity(final String feature) {
        startPremiumUnlockActivity(feature, null);
    }

    private void startPremiumUnlockActivity(final String feature, final String action) {
        startPremiumUnlockActivity(feature, action, false);
    }

    private void startPremiumUnlockActivity(final String feature, final String action,
            final boolean directPurchase) {
        startPremiumUnlockActivity(feature, action, directPurchase,
                PremiumUnlockActivity.POPUP_MODE_EXPIRED_SUPPORT);
    }

    private void startPremiumUnlockActivity(final String feature, final String action,
            final boolean directPurchase, final String popupMode) {
        final Intent intent = new Intent(this, PremiumUnlockActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(PremiumUnlockActivity.EXTRA_FEATURE, feature);
        intent.putExtra(PremiumUnlockActivity.EXTRA_TRIGGER_FEATURE, feature);
        intent.putExtra(PremiumUnlockActivity.EXTRA_ACTION, action);
        intent.putExtra(PremiumUnlockActivity.EXTRA_DIRECT_PURCHASE, directPurchase);
        intent.putExtra(PremiumUnlockActivity.EXTRA_POPUP_MODE, popupMode);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "PremiumUnlockActivity launch failed", e);
            // Last-resort feedback so the tap is never silently swallowed.
            android.widget.Toast.makeText(this, R.string.premium_paywall_ad_failed,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void activatePremiumFeature(final String feature) {
        if (!PremiumGate.canUsePremiumFeature(this, feature)) {
            return;
        }
        final SharedPreferences prefs = DeviceProtectedUtils.getSharedPreferences(this);
        PremiumGate.enablePremiumFeatures(this);
        if (PremiumGate.FEATURE_FUNNY_MODE.equals(feature)) {
            mInputLogic.finishInput();
            prefs.edit()
                    .putBoolean(PREF_ENABLE_FUNNY_MODE, true)
                    .putBoolean(PREF_FUNNY_MODE_ACTIVE, true)
                    .apply();
            GhostEngine.setCombatModeActive(true);
            if (hasSuggestionStripView()) {
                mSuggestionStripView.updatePremiumFeatureVisibility();
                mSuggestionStripView.updateCombatModeIconColor();
            }
        } else if (PremiumGate.FEATURE_TRANSLATION.equals(feature)) {
            prefs.edit().putBoolean(PREF_ENABLE_TRANSLATION, true).apply();
            if (hasSuggestionStripView()) {
                mSuggestionStripView.updatePremiumFeatureVisibility();
                mSuggestionStripView.toggleTranslationUI(true);
            } else {
                mPendingPremiumFeature = feature;
            }
        }
    }

    private void consumePremiumFeatureEvent(final SharedPreferences prefs) {
        // A pending event can also arrive before this view exists (the unlock
        // Activity's callback fires while the IME window is gone). In that case keep
        // the pending feature and let onStartInputView consume it.
        schedulePremiumExpiry();
        consumePendingPremiumFeature();
    }

    /**
     * Reads the one-shot pending feature written by PremiumUnlockActivity. Safe to
     * call repeatedly: nothing happens once the event has been consumed.
     */
    private void consumePendingPremiumFeature() {
        final SharedPreferences prefs = DeviceProtectedUtils.getSharedPreferences(this);
        final String feature = prefs.getString(PremiumGate.PREF_PREMIUM_PENDING_FEATURE, null);
        if (feature == null) {
            return;
        }
        prefs.edit()
                .remove(PremiumGate.PREF_PREMIUM_PENDING_FEATURE)
                .remove(PremiumGate.PREF_PREMIUM_UNLOCK_EVENT)
                .apply();
        if (PremiumGate.canUsePremiumFeature(this, feature)) {
            activatePremiumFeature(feature);
        }
    }

    @Override
    public boolean onVoiceInputStarted(boolean forTranslation) {
        mVoiceButtonHeld = true;
        mIsVoiceInputForTranslation = forTranslation;
        return startInlineVoiceInput();
    }

    @Override
    public void onVoiceInputStopped() {
        // Tap-to-stop: KẾT THÚC ý định nói, nhưng KHÔNG dừng recognizer ngay.
        // SpeechRecognizer cần chút thời gian để tổng hợp đuôi câu; gọi
        // stopListening() tức thì engine "nuốt" onResults() (nhất là câu ngắn).
        // Chờ VOICE_STOP_DELAY_MS rồi mới stopListening() → engine kịp trả kết quả.
        // Đặt mVoiceButtonHeld=false ngay để chặn mọi auto-retry sau khi đã dừng.
        mVoiceButtonHeld = false;
        mHandler.removeCallbacks(mVoiceInputTimeoutRunnable);
        mHandler.removeCallbacks(mVoiceStopRunnable);
        mHandler.postDelayed(mVoiceStopRunnable, VOICE_STOP_DELAY_MS);
    }

    @Override
    public boolean isVoiceListening() {
        return mIsListening;
    }

    // @return true nếu thực sự bắt đầu lắng nghe; false nếu máy không có engine hoặc còn phải xin quyền.
    private boolean startInlineVoiceInput() {
        if (mSpeechRecognizer == null) {
            // Thử khởi tạo lại nếu chưa có.
            initSpeechRecognizer();
            if (mSpeechRecognizer == null) {
                // Thiết kế "gọi API ngầm": chỉ dùng inline SpeechRecognizer, không mở
                // cửa sổ nhận dạng của hệ thống. Máy không hỗ trợ thì báo Toast, dừng.
                Log.w(TAG, "Inline SpeechRecognizer unavailable on this device.");
                mVoiceButtonHeld = false;
                showVoiceUnavailableToast();
                return false;
            }
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            // IME service không tự hiện được hộp thoại xin quyền → nhờ VoiceInputActivity xin hộ.
            final Intent permIntent = new Intent(this, VoiceInputActivity.class);
            permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(permIntent);
            return false;
        }
        // EXTRA_LANGUAGE ưu tiên NGÔN NGỮ NGUỒN dịch đang chọn — cần thiết cho
        // nguồn voice/paste-only (JA/KO/ZH) không có subtype riêng. Chỉ khi
        // không ở translate-mode mới dùng locale subtype của bàn phím.
        String voiceLangTag = null;
        if (TranslationManager.isTranslateModeActive()) {
            // BCP-47 source thật ("ja", "zh-CN", "ru", ...): normalize iw→he.
            final String src = TranslationManager.sourceLangCode();
            if (TranslateSourceState.LANG_AUTO.equals(src)) {
                final java.util.Locale currentLocale = mRichImm.getCurrentSubtypeLocale();
                voiceLangTag = currentLocale != null
                        ? currentLocale.toLanguageTag()
                        : java.util.Locale.getDefault().toLanguageTag();
            } else {
                voiceLangTag = "iw".equals(src) ? "he" : src;
            }
        } else {
            final java.util.Locale currentLocale = mRichImm.getCurrentSubtypeLocale();
            if (currentLocale != null) voiceLangTag = currentLocale.toLanguageTag();
        }
        if (voiceLangTag != null) {
            mSpeechIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLangTag);
            mSpeechIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLangTag);
        }
        mSpeechRecognizer.cancel();
        mLastPartialVoiceResult = null;
        mIsListening = true;
        // Huỷ mọi lệnh dừng-trễ còn treo từ lần nói trước (tránh dừng nhầm phiên mới).
        mHandler.removeCallbacks(mVoiceStopRunnable);
        // Fix Bug #3: Đặt timeout tự ngắt mic sau 10 giây.
        mHandler.removeCallbacks(mVoiceInputTimeoutRunnable);
        mHandler.postDelayed(mVoiceInputTimeoutRunnable, VOICE_INPUT_TIMEOUT_MS);
        mSpeechRecognizer.startListening(mSpeechIntent);
        return true;
    }

    /**
     * Thiết kế "gọi API ngầm" chỉ dùng inline SpeechRecognizer. Khi engine không khả dụng
     * hoặc lỗi không thể phục hồi, báo cho người dùng bằng Toast thay vì mở cửa sổ nhận dạng
     * của hệ thống (Google) — giữ đúng nguyên tắc không "nhảy" cửa sổ nào ra màn hình.
     */
    private void showVoiceUnavailableToast() {
        mHandler.post(() -> android.widget.Toast.makeText(
                this, "Không dùng được giọng nói trên máy này", android.widget.Toast.LENGTH_SHORT).show());
    }

    /**
     * Điểm ra DUY NHẤT cho text nhận diện giọng nói. Cả onResults() (câu đầy đủ) và
     * onError(NO_MATCH/TIMEOUT) (khi Push-to-Talk ép dừng giữa chừng) đều gọi vào đây,
     * nên không còn hai nhánh commit phân kỳ. Bọc trong mHandler.post để commit chạy
     * sau khi callback engine trả về sạch.
     */
    private void commitVoiceText(final String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        mHandler.post(() -> {
            if (mIsVoiceInputForTranslation) {
                TranslationManager.handleVoiceInput(text);
                mIsVoiceInputForTranslation = false;
            } else {
                final String out = GhostEngine.isCombatModeActive()
                        ? GhostEngine.applyGhostFilter(text) : text;
                // Chốt từ đang soạn của combiner Telex trước khi chèn voice text.
                mInputLogic.finishInput();
                final android.view.inputmethod.InputConnection ic = getCurrentInputConnection();
                if (ic != null) {
                    ic.commitText(out + " ", 1);
                    mKeyboardSwitcher.requestUpdatingShiftState(
                            getCurrentAutoCapsState(), getCurrentRecapitalizeState());
                }
            }
        });
    }

    /**
     * Khởi tạo SpeechRecognizer và đăng ký listener.
     * Tách ra để có thể gọi lại sau khi lỗi (Fix Bug #1).
     */
    private void initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(TAG, "SpeechRecognizer not available on this device.");
            return;
        }
        mSpeechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        mSpeechIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        mSpeechIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        mSpeechIntent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        // Partial results LUÔN bật: khi Push-to-Talk ép stopListening() giữa chừng, engine
        // thường trả onError(NO_MATCH/TIMEOUT) thay vì onResults(). Có partial thì
        // mLastPartialVoiceResult luôn giữ text mới nhất để commit trong mọi trường hợp.
        mSpeechIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        // Cho nhận dạng ổn hơn: đợi tối thiểu 300ms tiếng nói.
        mSpeechIntent.putExtra("android.speech.extra.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", 300);
        // Chống nhiễu: ép engine chốt sớm sau 1s im lặng, không "cố chấp" nghe ngóng lâu.
        mSpeechIntent.putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1000);
        mSpeechIntent.putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000);
        mSpeechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(android.os.Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}

            // Fix Bug #3: Cập nhật trạng thái khi người dùng ngừng nói.
            // Lúc này recognizer vẫn đang xử lý; mIsListening = false để
            // các lệnh cancel biết không cần gọi lại.
            @Override
            public void onEndOfSpeech() {
                mIsListening = false;
                if (hasSuggestionStripView()) mSuggestionStripView.resetMicState();
                Log.d(TAG, "onEndOfSpeech — processing...");
            }

            @Override public void onPartialResults(android.os.Bundle partialResults) {
                final ArrayList<String> partial =
                        partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty() && partial.get(0) != null
                        && !partial.get(0).isEmpty()) {
                    mLastPartialVoiceResult = partial.get(0);
                }
            }
            @Override public void onEvent(int eventType, android.os.Bundle params) {}

            @Override
            public void onError(int error) {
                mIsListening = false;
                mIsVoiceInputForTranslation = false;
                mHandler.removeCallbacks(mVoiceInputTimeoutRunnable);
                if (hasSuggestionStripView()) mSuggestionStripView.resetMicState();
                Log.w(TAG, "SpeechRecognizer error: " + error + " (" + speechErrorToString(error) + ")");

                switch (error) {
                    case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                        // Session trước chưa giải phóng: recreate sau 400ms
                        mVoiceInputRetryCount = 0;
                        mHandler.postDelayed(() -> recreateSpeechRecognizer(), 400);
                        break;

                    case SpeechRecognizer.ERROR_AUDIO:
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                        // Platform/app tạm thời từ chối mic cho IME Service.
                        // Chỉ thử lại inline recognizer NẾU ngón tay còn đang giữ nút mic;
                        // nếu tay đã nhả thì tuyệt đối không tự bật lại mic (chống treo mic).
                        if (mVoiceButtonHeld && mVoiceInputRetryCount < MAX_VOICE_RETRY) {
                            mVoiceInputRetryCount++;
                            Log.d(TAG, "Platform preempted mic, retry " + mVoiceInputRetryCount + "/" + MAX_VOICE_RETRY);
                            mHandler.postDelayed(() -> { if (mVoiceButtonHeld) startInlineVoiceInput(); }, 600);
                        } else {
                            // Hết lần thử hoặc tay đã nhả — dừng, báo Toast. KHÔNG mở Activity/UI Google.
                            mVoiceInputRetryCount = 0;
                            if (mVoiceButtonHeld) {
                                Log.w(TAG, "Inline voice failed repeatedly while held.");
                                showVoiceUnavailableToast();
                            }
                        }
                        break;

                    case SpeechRecognizer.ERROR_CLIENT:
                        // ERROR_CLIENT thường xảy ra khi IME Service không được phép
                        // mở inline recognizer trong window/app hiện tại. Recreate 1 lần nếu
                        // tay còn giữ; nếu vẫn lỗi thì dừng (không dùng Activity fallback nữa).
                        if (mVoiceButtonHeld && mVoiceInputRetryCount < 1) {
                            mVoiceInputRetryCount++;
                            mHandler.postDelayed(() -> recreateSpeechRecognizer(), 400);
                        } else {
                            mVoiceInputRetryCount = 0;
                        }
                        break;

                    case SpeechRecognizer.ERROR_NO_MATCH:
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                        // Không phải lỗi engine — thường do Push-to-Talk ép stopListening()
                        // giữa chừng nên engine bỏ qua onResults(). Recognizer vẫn ổn, không
                        // cần recreate. Partial LUÔN bật → commit text mới nhất nếu có.
                        mVoiceInputRetryCount = 0;
                        final String partial = mLastPartialVoiceResult;
                        mLastPartialVoiceResult = null;
                        commitVoiceText(partial);
                        break;

                    default:
                        // Lỗi khác (NETWORK, SERVER...) — recreate để lần sau hoạt động
                        mVoiceInputRetryCount = 0;
                        mHandler.post(() -> recreateSpeechRecognizer());
                        break;
                }
            }

            @Override
            public void onResults(android.os.Bundle results) {
                mIsListening = false;
                mVoiceInputRetryCount = 0;  // Reset retry count on success
                mHandler.removeCallbacks(mVoiceInputTimeoutRunnable);
                if (hasSuggestionStripView()) mSuggestionStripView.resetMicState();
                final ArrayList<String> matches =
                        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String text = (matches != null && !matches.isEmpty()) ? matches.get(0) : null;
                // Nếu engine không trả kết quả cuối, dùng partial gần nhất làm phương án chốt.
                if (text == null || text.isEmpty()) {
                    text = mLastPartialVoiceResult;
                }
                mLastPartialVoiceResult = null;
                commitVoiceText(text);
            }

        });
        Log.d(TAG, "SpeechRecognizer initialized.");
    }

    /**
     * Hủy và giải phóng SpeechRecognizer hiện tại.
     */
    private void destroySpeechRecognizer() {
        mHandler.removeCallbacks(mVoiceInputTimeoutRunnable);
        mHandler.removeCallbacks(mVoiceStopRunnable);
        mIsListening = false;
        if (mSpeechRecognizer != null) {
            mSpeechRecognizer.cancel();
            mSpeechRecognizer.destroy();
            mSpeechRecognizer = null;
        }
    }

    /**
     * Fix Bug #1: Sau lỗi, hủy rồi tạo lại SpeechRecognizer trên main thread.
     * Phải gọi trên main thread (RecognitionListener callback đã ở main thread).
     */
    private void recreateSpeechRecognizer() {
        destroySpeechRecognizer();
        initSpeechRecognizer();
        Log.d(TAG, "SpeechRecognizer recreated after error.");
    }

    /**
     * Chuyển error code của SpeechRecognizer thành chuỗi mô tả để dễ debug.
     */
    private static String speechErrorToString(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:                  return "ERROR_AUDIO (audio hardware/driver error)";
            case SpeechRecognizer.ERROR_CLIENT:                 return "ERROR_CLIENT (client-side error)";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "ERROR_INSUFFICIENT_PERMISSIONS (audio locked by another app)";
            case SpeechRecognizer.ERROR_NETWORK:               return "ERROR_NETWORK";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:        return "ERROR_NETWORK_TIMEOUT";
            case SpeechRecognizer.ERROR_NO_MATCH:              return "ERROR_NO_MATCH (no speech detected)";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:       return "ERROR_RECOGNIZER_BUSY";
            case SpeechRecognizer.ERROR_SERVER:                return "ERROR_SERVER";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:        return "ERROR_SPEECH_TIMEOUT";
            default:                                           return "UNKNOWN (" + error + ")";
        }
    }

    @Override
    public boolean onKeyLongPress(final int code) {
        if (code != Constants.CODE_PERIOD) {
            // Funny Mode now uses the native shift/caps state machine, so SHIFT long-press
            // (→ caps lock) is handled by KeyboardState like normal. Nothing custom needed here.
            return false;
        }
        final android.view.inputmethod.InputConnection ic = getCurrentInputConnection();
        final CharSequence selectedText = ic == null ? null : ic.getSelectedText(0);
        if (TextUtils.isEmpty(selectedText)) {
            return false;
        }
        mFormattingSelection = selectedText;
        mFormattingSelectionStart = mInputLogic.mConnection.getExpectedSelectionStart();
        mFormattingSelectionEnd = mInputLogic.mConnection.getExpectedSelectionEnd();
        return showFormattingPopup();
    }

    private boolean showFormattingPopup() {
        final View keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView == null || keyboardView.getWindowToken() == null) {
            return false;
        }
        if (mFormattingDialog != null && mFormattingDialog.isShowing()) {
            mFormattingDialog.dismiss();
        }
        final android.app.Dialog dialog = new android.app.Dialog(
                DialogUtils.getPaywallDialogThemeContext(this));
        mFormattingDialog = dialog;
        final float density = getResources().getDisplayMetrics().density;
        final int horizontalPadding = (int) (14 * density + 0.5f);
        final int verticalPadding = (int) (12 * density + 0.5f);
        final int gap = (int) (8 * density + 0.5f);
        final int buttonHeight = (int) (46 * density + 0.5f);
        final android.widget.LinearLayout root = new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        root.setBackgroundResource(org.dslul.openboard.inputmethod.latin.R.drawable.bg_cmkey_popup_purple);
        final String[] labels = {"B  Đậm", "I  Nghiêng", "U  Gạch chân"};
        final int[] formats = {0, 1, 2};
        for (int i = 0; i < labels.length; i++) {
            final TextView button = new TextView(this);
            button.setText(labels[i]);
            button.setTextColor(Color.WHITE);
            button.setTextSize(13);
            button.setGravity(Gravity.CENTER);
            button.setTypeface(Typeface.DEFAULT, i == 0 ? Typeface.BOLD : (i == 1 ? Typeface.ITALIC : Typeface.NORMAL));
            button.setBackgroundResource(org.dslul.openboard.inputmethod.latin.R.drawable.bg_cmkey_btn_ghost);
            final android.widget.LinearLayout.LayoutParams buttonParams =
                    new android.widget.LinearLayout.LayoutParams(0, buttonHeight, 1f);
            if (i > 0) buttonParams.leftMargin = gap;
            root.addView(button, buttonParams);
            final int format = formats[i];
            button.setOnClickListener(v -> {
                applySelectedFormatting(format);
                dialog.dismiss();
            });
        }
        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> {
            if (mFormattingDialog == d) mFormattingDialog = null;
            mFormattingSelection = null;
            mFormattingSelectionStart = -1;
            mFormattingSelectionEnd = -1;
        });
        final Window window = dialog.getWindow();
        if (window == null) return false;
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        final View decor = window.getDecorView();
        decor.setBackgroundColor(Color.TRANSPARENT);
        decor.setElevation(0f);
        final WindowManager.LayoutParams lp = window.getAttributes();
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.token = keyboardView.getWindowToken();
        lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        lp.format = PixelFormat.TRANSLUCENT;
        lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        lp.y = keyboardView.getHeight() + (int) (8 * density + 0.5f);
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        dialog.show();
        return true;
    }

    private void applySelectedFormatting(final int format) {
        final android.view.inputmethod.InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        final CharSequence selectedText = ic.getSelectedText(0);
        if (TextUtils.isEmpty(selectedText)) return;
        final CharSequence selection = mFormattingSelection == null ? selectedText : mFormattingSelection;
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        final String pkg = editorInfo == null ? null : editorInfo.packageName;
        final CharSequence formatted;
        if (format == 0) {
            formatted = StyleEngine.toBold(selection, pkg);
        } else if (format == 1) {
            formatted = StyleEngine.toItalic(selection, pkg);
        } else {
            formatted = toggleUnderline(selection.toString());
        }
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            if (mFormattingSelectionStart >= 0 && mFormattingSelectionEnd >= mFormattingSelectionStart) {
                ic.setSelection(mFormattingSelectionStart, mFormattingSelectionEnd);
            }
            ic.commitText(formatted, 1);
        } finally {
            ic.endBatchEdit();
        }
        mFormattingSelection = null;
        mFormattingSelectionStart = -1;
        mFormattingSelectionEnd = -1;
    }

    private static String toggleUnderline(final String text) {
        if (text.indexOf('̲') >= 0) {
            return text.replace("̲", "");
        }
        final StringBuilder result = new StringBuilder(text.length() * 2);
        final java.text.BreakIterator iterator = java.text.BreakIterator.getCharacterInstance(Locale.getDefault());
        iterator.setText(text);
        int start = iterator.first();
        for (int end = iterator.next(); end != java.text.BreakIterator.DONE; start = end, end = iterator.next()) {
            final String cluster = text.substring(start, end);
            result.append(cluster);
            if (!"\r".equals(cluster) && !"\n".equals(cluster)) {
                result.append('̲');
            }
        }
        return result.toString();
    }

    // Callback of the {@link KeyboardActionListener}. This is called when a key is depressed;
    // release matching call is {@link #onReleaseKey(int,boolean)} below.
    @Override
    public void onPressKey(final int primaryCode, final int repeatCount,
                           final boolean isSinglePointer) {
        mKeyboardSwitcher.onPressKey(primaryCode, isSinglePointer, getCurrentAutoCapsState(),
                getCurrentRecapitalizeState());
        hapticAndAudioFeedback(primaryCode, repeatCount);
    }

    // Callback of the {@link KeyboardActionListener}. This is called when a key is released;
    // press matching call is {@link #onPressKey(int,int,boolean)} above.
    @Override
    public void onReleaseKey(final int primaryCode, final boolean withSliding) {
        mKeyboardSwitcher.onReleaseKey(primaryCode, withSliding, getCurrentAutoCapsState(),
                getCurrentRecapitalizeState());
    }

    private HardwareEventDecoder getHardwareKeyEventDecoder(final int deviceId) {
        final HardwareEventDecoder decoder = mHardwareEventDecoders.get(deviceId);
        if (null != decoder) return decoder;
        // TODO: create the decoder according to the specification
        final HardwareEventDecoder newDecoder = new HardwareKeyboardEventDecoder(deviceId);
        mHardwareEventDecoders.put(deviceId, newDecoder);
        return newDecoder;
    }

    // Hooks for hardware keyboard
    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent keyEvent) {
        if (mEmojiAltPhysicalKeyDetector == null) {
            mEmojiAltPhysicalKeyDetector = new EmojiAltPhysicalKeyDetector(
                    getApplicationContext().getResources());
        }
        mEmojiAltPhysicalKeyDetector.onKeyDown(keyEvent);
        if (!ProductionFlags.IS_HARDWARE_KEYBOARD_SUPPORTED) {
            return super.onKeyDown(keyCode, keyEvent);
        }
        final Event event = getHardwareKeyEventDecoder(
                keyEvent.getDeviceId()).decodeHardwareKey(keyEvent);
        // If the event is not handled by LatinIME, we just pass it to the parent implementation.
        // If it's handled, we return true because we did handle it.
        if (event.isHandled()) {
            mInputLogic.onCodeInput(mSettings.getCurrent(), event,
                    mKeyboardSwitcher.getKeyboardShiftMode(),
                    // TODO: this is not necessarily correct for a hardware keyboard right now
                    mKeyboardSwitcher.getCurrentKeyboardScriptId(),
                    mHandler);
            return true;
        }
        return super.onKeyDown(keyCode, keyEvent);
    }

    @Override
    public boolean onKeyUp(final int keyCode, final KeyEvent keyEvent) {
        if (mEmojiAltPhysicalKeyDetector == null) {
            mEmojiAltPhysicalKeyDetector = new EmojiAltPhysicalKeyDetector(
                    getApplicationContext().getResources());
        }
        mEmojiAltPhysicalKeyDetector.onKeyUp(keyEvent);
        if (!ProductionFlags.IS_HARDWARE_KEYBOARD_SUPPORTED) {
            return super.onKeyUp(keyCode, keyEvent);
        }
        final long keyIdentifier = keyEvent.getDeviceId() << 32 + keyEvent.getKeyCode();
        if (mInputLogic.mCurrentlyPressedHardwareKeys.remove(keyIdentifier)) {
            return true;
        }
        return super.onKeyUp(keyCode, keyEvent);
    }

    // onKeyDown and onKeyUp are the main events we are interested in. There are two more events
    // related to handling of hardware key events that we may want to implement in the future:
    // boolean onKeyLongPress(final int keyCode, final KeyEvent event);
    // boolean onKeyMultiple(final int keyCode, final int count, final KeyEvent event);

    // receive ringer mode change.
    private final BroadcastReceiver mRingerModeChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(final Context context, final Intent intent) {
            final String action = intent.getAction();
            if (action.equals(AudioManager.RINGER_MODE_CHANGED_ACTION)) {
                AudioAndHapticFeedbackManager.getInstance().onRingerModeChanged();
            }
        }
    };

    public ClipboardHistoryManager getClipboardHistoryManager() {
        return mClipboardHistoryManager;
    }

    void launchSettings() {
        mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
        requestHideSelf(0);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        final Intent intent = new Intent();
        intent.setClass(LatinIME.this, SettingsActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    private void showSubtypeSelectorAndSettings() {
        final CharSequence title = getString(R.string.english_ime_input_options);
        // TODO: Should use new string "Select active input modes".
        final CharSequence languageSelectionTitle = getString(R.string.language_selection_title);
        final CharSequence[] items = new CharSequence[] {
                languageSelectionTitle,
                getString(ApplicationUtils.getActivityTitleResId(this, SettingsActivity.class))
        };
        final String imeId = mRichImm.getInputMethodIdOfThisIme();
        final OnClickListener listener = new OnClickListener() {
            @Override
            public void onClick(DialogInterface di, int position) {
                di.dismiss();
                switch (position) {
                    case 0:
                        final Intent intent = IntentUtils.getInputLanguageSelectionIntent(
                                imeId,
                                Intent.FLAG_ACTIVITY_NEW_TASK
                                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        intent.putExtra(Intent.EXTRA_TITLE, languageSelectionTitle);
                        startActivity(intent);
                        break;
                    case 1:
                        launchSettings();
                        break;
                }
            }
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(
                DialogUtils.getPlatformDialogThemeContext(this));
        builder.setItems(items, listener).setTitle(title);
        final AlertDialog dialog = builder.create();
        dialog.setCancelable(true /* cancelable */);
        dialog.setCanceledOnTouchOutside(true /* cancelable */);
        showOptionDialog(dialog);
    }

    private void showPremiumOptionDialog(final AlertDialog dialog) {
        final android.view.View keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView == null) {
            return;
        }
        final IBinder windowToken = keyboardView.getWindowToken();
        if (windowToken == null) {
            return;
        }
        final Window window = dialog.getWindow();
        if (window == null) {
            return;
        }

        window.setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        final View decor = window.getDecorView();
        decor.setBackgroundColor(Color.TRANSPARENT);
        decor.setBackground(null);
        decor.setPadding(0, 0, 0, 0);
        decor.setElevation(0f);

        final android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final int maxWidth = (int) (400f * dm.density + 0.5f);
        final int targetWidth = Math.min((int) (dm.widthPixels * 0.94f), maxWidth);
        final int keyboardHeight = keyboardView.getHeight() > 0
                ? keyboardView.getHeight() : (int) (260f * dm.density + 0.5f);
        final int bottomOffset = keyboardHeight + (int) (16f * dm.density + 0.5f);

        final WindowManager.LayoutParams lp = window.getAttributes();
        lp.width = targetWidth;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.token = windowToken;
        lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        lp.format = PixelFormat.TRANSLUCENT;
        lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        lp.y = bottomOffset;
        lp.dimAmount = 0.45f;
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

        mOptionsDialog = dialog;
        dialog.show();
    }

    // TODO: Move this method out of {@link LatinIME}.
    private void showOptionDialog(final AlertDialog dialog) {
        final android.view.View keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView == null) {
            return;
        }
        final IBinder windowToken = keyboardView.getWindowToken();
        if (windowToken == null) {
            return;
        }

        final Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        final View decor = window.getDecorView();
        decor.setBackgroundColor(Color.TRANSPARENT);
        decor.setBackground(null);
        decor.setPadding(0, 0, 0, 0);
        decor.setElevation(0f);
        final WindowManager.LayoutParams lp = window.getAttributes();
        lp.format = PixelFormat.TRANSLUCENT;
        lp.token = windowToken;
        lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);

        mOptionsDialog = dialog;
        dialog.show();
    }

    @UsedForTesting
    SuggestedWords getSuggestedWordsForTest() {
        // You may not use this method for anything else than debug
        return DebugFlags.DEBUG_ENABLED ? mInputLogic.mSuggestedWords : null;
    }

    // DO NOT USE THIS for any other purpose than testing. This is information private to LatinIME.
    @UsedForTesting
    void waitForLoadingDictionaries(final long timeout, final TimeUnit unit)
            throws InterruptedException {
        mDictionaryFacilitator.waitForLoadingDictionariesForTesting(timeout, unit);
    }

    // DO NOT USE THIS for any other purpose than testing. This can break the keyboard badly.
    @UsedForTesting
    void replaceDictionariesForTest(final Locale locale) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this, locale,
                false, settingsValues.mUsePersonalizedDicts,
                false /* forceReloadMainDictionary */,
                settingsValues.mAccount, "", /* dictionaryNamePrefix */
                this /* DictionaryInitializationListener */);
    }

    // DO NOT USE THIS for any other purpose than testing.
    @UsedForTesting
    void clearPersonalizedDictionariesForTest() {
        mDictionaryFacilitator.clearUserHistoryDictionary(this);
    }

    @UsedForTesting
    List<InputMethodSubtype> getEnabledSubtypesForTest() {
        return (mRichImm != null) ? mRichImm.getMyEnabledInputMethodSubtypeList(
                true /* allowsImplicitlySelectedSubtypes */) : new ArrayList<InputMethodSubtype>();
    }

    public void dumpDictionaryForDebug(final String dictName) {
        if (!mDictionaryFacilitator.isActive()) {
            resetDictionaryFacilitatorIfNecessary();
        }
        mDictionaryFacilitator.dumpDictionaryForDebug(dictName);
    }

    public void debugDumpStateAndCrashWithException(final String context) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        final StringBuilder s = new StringBuilder(settingsValues.toString());
        s.append("\nAttributes : ").append(settingsValues.mInputAttributes)
                .append("\nContext : ").append(context);
        throw new RuntimeException(s.toString());
    }

    @Override
    protected void dump(final FileDescriptor fd, final PrintWriter fout, final String[] args) {
        super.dump(fd, fout, args);

        final Printer p = new PrintWriterPrinter(fout);
        p.println("LatinIME state :");
        p.println("  VersionCode = " + ApplicationUtils.getVersionCode(this));
        p.println("  VersionName = " + ApplicationUtils.getVersionName(this));
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        final int keyboardMode = keyboard != null ? keyboard.mId.mMode : -1;
        p.println("  Keyboard mode = " + keyboardMode);
        final SettingsValues settingsValues = mSettings.getCurrent();
        p.println(settingsValues.dump());
        p.println(mDictionaryFacilitator.dump(this /* context */));
        // TODO: Dump all settings values
    }

    public boolean shouldSwitchToOtherInputMethods() {
        // TODO: Revisit here to reorganize the settings. Probably we can/should use different
        // strategy once the implementation of
        // {@link InputMethodManager#shouldOfferSwitchingToNextInputMethod} is defined well.
        final boolean fallbackValue = mSettings.getCurrent().mIncludesOtherImesInLanguageSwitchList;
        final IBinder token = getWindow().getWindow().getAttributes().token;
        if (token == null) {
            return fallbackValue;
        }
        return mRichImm.shouldOfferSwitchingToNextInputMethod(token, fallbackValue);
    }

    public boolean shouldShowLanguageSwitchKey() {
        // TODO: Revisit here to reorganize the settings. Probably we can/should use different
        // strategy once the implementation of
        // {@link InputMethodManager#shouldOfferSwitchingToNextInputMethod} is defined well.
        return mSettings.getCurrent().isLanguageSwitchKeyEnabled();
    }

    private void setNavigationBarVisibility(final boolean visible) {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.M) {
            // For N and later, IMEs can specify Color.TRANSPARENT to make the navigation bar
            // transparent.  For other colors the system uses the default color.
            getWindow().getWindow().setNavigationBarColor(
                    visible ? Color.BLACK : Color.TRANSPARENT);
        }
    }
}
