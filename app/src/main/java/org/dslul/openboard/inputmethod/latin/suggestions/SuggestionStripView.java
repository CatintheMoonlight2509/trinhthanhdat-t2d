/*
 * Copyright (C) 2011 The Android Open Source Project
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

package org.dslul.openboard.inputmethod.latin.suggestions;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.dslul.openboard.inputmethod.accessibility.AccessibilityUtils;
import org.dslul.openboard.inputmethod.keyboard.Keyboard;
import org.dslul.openboard.inputmethod.keyboard.KeyboardSwitcher;
import org.dslul.openboard.inputmethod.keyboard.MainKeyboardView;
import org.dslul.openboard.inputmethod.keyboard.MoreKeysPanel;
import org.dslul.openboard.inputmethod.latin.AudioAndHapticFeedbackManager;
import org.dslul.openboard.inputmethod.latin.GhostEngine;
import org.dslul.openboard.inputmethod.latin.R;
import org.dslul.openboard.inputmethod.latin.SuggestedWords;
import org.dslul.openboard.inputmethod.latin.SuggestedWords.SuggestedWordInfo;
import org.dslul.openboard.inputmethod.latin.common.Constants;
import org.dslul.openboard.inputmethod.latin.define.DebugFlags;
import org.dslul.openboard.inputmethod.latin.settings.Settings;
import org.dslul.openboard.inputmethod.latin.settings.SettingsValues;
import org.dslul.openboard.inputmethod.latin.suggestions.MoreSuggestionsView.MoreSuggestionsListener;
import org.dslul.openboard.inputmethod.latin.TranslationManager;
import org.dslul.openboard.inputmethod.latin.TranslateSourceState;

import android.content.Intent;

import java.util.ArrayList;

import androidx.core.view.ViewCompat;

public final class SuggestionStripView extends LinearLayout implements OnClickListener,
        OnLongClickListener {
    public interface Listener {
        void pickSuggestionManually(SuggestedWordInfo word);
        void onCodeInput(int primaryCode, int x, int y, boolean isKeyRepeat);
        void onTextInput(final String rawText);
        CharSequence getSelection();
        void onCombatModeToggled();
        /** Tap icon Dịch: Premium gate first, then open/close the translation panel. */
        void onTranslationIconClicked();
        void setImeWindowFocusable(boolean focusable);
        /** @return true nếu thực sự bắt đầu nghe (engine khả dụng); false nếu máy không hỗ trợ. */
        boolean onVoiceInputStarted(boolean forTranslation);
        void onVoiceInputStopped();
        /** @return true khi SpeechRecognizer đang lắng nghe (để UI đổi màu mic). */
        boolean isVoiceListening();
        /** Nút Đóng (X) ô dịch: chốt cứng văn bản đang soạn ở ô chính (finishComposingText). */
        void onTranslationClosed();
        /** Ấn giữ icon ⚙️: LatinIME dựng dialog chọn ngôn ngữ (attached-dialog, không giật focus IME). */
        void onLanguageMenuRequested();
        /** Ấn giữ icon 🌐 Dịch (hoặc chip phong cách): LatinIME dựng popup chọn phong cách dịch. */
        void onTranslateStyleMenuRequested();
        /** Ấn giữ nhãn "VI ➔ XX": LatinIME dựng popup chọn ngôn ngữ ĐÍCH của bản dịch. */
        void onTranslateTargetMenuRequested();
        /** Tap nhãn "VI ➔ XX": LatinIME hoán đổi thật source ↔ target (kèm layout/subtype). */
        void onSwapDirectionRequested();
        /** Tap nhãn nguồn: LatinIME dựng popup chọn ngôn ngữ NGUỒN. */
        void onSourceLanguageMenuRequested();
    }

    static final boolean DBG = DebugFlags.DEBUG_ENABLED;
    private static final float DEBUG_INFO_TEXT_SIZE_IN_DIP = 6.0f;

    private ImageButton mVoiceKey;
    private ImageButton mClipboardKey;
    private ImageButton mOtherKey;
    private TextView mCombatKey;
    private android.content.res.ColorStateList mDefaultCombatKeyColor;
    MainKeyboardView mMainKeyboardView;

    // Custom Toolbar Views
    private View mCustomToolbarStrip;
    private View mTranslationToolbarLayout;
    private ImageButton mActionSettings;
    private ImageButton mActionTranslate;
    /** Wrappers so the icon can carry a small lock badge without hiding the button. */
    private View mTranslateContainer;
    private View mCombatContainer;
    private TextView mTranslateLock;
    private TextView mCombatLock;
    private ImageButton mActionClipboard;
    private View mActionVoiceInput;
    private TextView mActionCombatMode;
    private TextView mActionEmoji;  // FIX 2: always-visible emoji button (slot 6)
    private ImageButton mBtnCloseTranslate;
    private TextView mTvTranslationInput;
    private ImageButton mBtnTranslationMic;
    /** Nguồn/đích labels inside the translation toolbar (tap → language picker). */
    private TextView mBtnSourceLang;
    private TextView mBtnTargetLang;
    private TextView mBtnSwapLang;
    /** Row-3 area holding the multi-line translation input field. */
    private View mTranslationInputArea;
    // Icon tint color resolved from the active keyboard theme (keyTextColor)
    private int mToolbarIconColor = Color.WHITE;
    // SharedPreferences for fast typing language toggle (TASK 1)
    private android.content.SharedPreferences mLangSwitchPrefs;


    private final View mMoreSuggestionsContainer;
    private final MoreSuggestionsView mMoreSuggestionsView;
    private final MoreSuggestions.Builder mMoreSuggestionsBuilder;

    private final ArrayList<TextView> mWordViews = new ArrayList<>();
    private final ArrayList<TextView> mDebugInfoViews = new ArrayList<>();
    private final ArrayList<View> mDividerViews = new ArrayList<>();

    Listener mListener;
    private SuggestedWords mSuggestedWords = SuggestedWords.getEmptyInstance();
    private int mStartIndexOfMoreSuggestions;

    private final SuggestionStripLayoutHelper mLayoutHelper;
    private final StripVisibilityGroup mStripVisibilityGroup;

    private static class StripVisibilityGroup {
        private final View mSuggestionStripView;

        public StripVisibilityGroup(final View suggestionStripView) {
            mSuggestionStripView = suggestionStripView;
        }

        public void setLayoutDirection(final boolean isRtlLanguage) {
            ViewCompat.setLayoutDirection(mSuggestionStripView,
                    isRtlLanguage ? ViewCompat.LAYOUT_DIRECTION_RTL
                            : ViewCompat.LAYOUT_DIRECTION_LTR);
        }

        public void showSuggestionsStrip() {
            // No-op — suggestion strip row removed; toolbar always visible.
        }
    }

    /**
     * Construct a {@link SuggestionStripView} for showing suggestions to be picked by the user.
     * @param context
     * @param attrs
     */
    public SuggestionStripView(final Context context, final AttributeSet attrs) {
        this(context, attrs, R.attr.suggestionStripViewStyle);
    }

    public SuggestionStripView(final Context context, final AttributeSet attrs,
            final int defStyle) {
        super(context, attrs, defStyle);

        final LayoutInflater inflater = LayoutInflater.from(context);
        inflater.inflate(R.layout.suggestions_strip, this);

        mCustomToolbarStrip = findViewById(R.id.custom_toolbar_strip);
        mTranslationToolbarLayout = findViewById(R.id.translation_toolbar_layout);
        mTranslationInputArea = findViewById(R.id.translation_input_container);
        mActionSettings = findViewById(R.id.action_settings);
        mActionTranslate = findViewById(R.id.action_translate);
        mTranslateContainer = findViewById(R.id.action_translate_container);
        mTranslateLock = findViewById(R.id.action_translate_lock);
        mCombatContainer = findViewById(R.id.action_combat_mode_container);
        mCombatLock = findViewById(R.id.action_combat_mode_lock);
        mActionClipboard = findViewById(R.id.action_clipboard);
        mActionVoiceInput = findViewById(R.id.action_voice_input);
        mActionCombatMode = findViewById(R.id.action_combat_mode);
        mActionEmoji = findViewById(R.id.action_emoji);  // FIX 2
        mBtnCloseTranslate = findViewById(R.id.btn_close_translate);
        mTvTranslationInput = findViewById(R.id.tv_translation_input);
        mBtnSourceLang = findViewById(R.id.btn_source_lang);
        mBtnTargetLang = findViewById(R.id.btn_target_lang);
        mBtnSwapLang = findViewById(R.id.btn_swap_lang);
        mBtnTranslationMic = findViewById(R.id.btn_translation_mic);

        mActionSettings.setOnClickListener(this);
        mActionSettings.setOnLongClickListener(this);
        mActionTranslate.setOnClickListener(this);
        // KHÔNG long-press trên icon Dịch — chọn phong cách nằm trong chip
        // "Tự nhiên/Trang trọng" bên trong panel, đủ UX rồi.
        mActionClipboard.setOnClickListener(this);
        if (mActionVoiceInput != null) {
            mActionVoiceInput.setOnTouchListener(mVoiceInputTouchListener);
        }
        mActionCombatMode.setOnClickListener(this);
        if (mActionEmoji != null) {
            mActionEmoji.setOnClickListener(this);  // FIX 2
        }
        mBtnCloseTranslate.setOnClickListener(this);
        if (mBtnSourceLang != null) {
            mBtnSourceLang.setOnClickListener(this);
            // Long-press nguồn → áp dụng ngôn ngữ đã-đoán (auto-detect) nếu có.
            mBtnSourceLang.setOnLongClickListener(v -> {
                final String detected = TranslationManager.getDetectedSourceId();
                if (detected != null && !detected.equals(
                        TranslateSourceState.getCurrentSourceId())) {
                    TranslateSourceState.setSource(detected);
                    TranslationManager.onSourceChanged();
                    updateTargetLangLabel();
                    return true;
                }
                return false;
            });
        }
        if (mBtnTargetLang != null) {
            mBtnTargetLang.setOnClickListener(this);
        }
        if (mBtnSwapLang != null) {
            mBtnSwapLang.setOnClickListener(this);
        }
        if (mBtnTranslationMic != null) {
            mBtnTranslationMic.setOnTouchListener(mVoiceInputTouchListener);
        }

        TranslationManager.setTranslationInputTextView(mTvTranslationInput);
        // Auto-detect source → refresh the source label live (ⓘ→hint).
        TranslationManager.setDetectedSourceListener(() -> {
            updateTargetLangLabel();
            return kotlin.Unit.INSTANCE;
        });

        mStripVisibilityGroup = new StripVisibilityGroup(this);

        // Resolve keyTextColor from the keyboard ContextThemeWrapper.
        // TypedValue.resolveAttribute walks the full theme attribute chain, which is
        // the correct approach since SuggestionStripView is inflated with mThemeContext
        // (a ContextThemeWrapper wrapping the active KeyboardTheme.LXX_Light/Dark style).
        final TypedValue colorValue = new TypedValue();
        if (context.getTheme().resolveAttribute(R.attr.keyTextColor, colorValue, true)
                && colorValue.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && colorValue.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            mToolbarIconColor = colorValue.data;
        } else {
            // Fallback: could not resolve from theme – try loading from typed array
            final TypedArray ta = context.obtainStyledAttributes(
                    attrs, new int[]{ R.attr.keyTextColor }, defStyle, 0);
            mToolbarIconColor = ta.getColor(0, Color.WHITE);
            ta.recycle();
        }

        // TASK 1: Init SharedPreferences for typing language toggle
        mLangSwitchPrefs = org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils
                .getSharedPreferences(context);

        // Translate icon — short-click = mở/đóng panel dịch.
        // (Đã gỡ long-press: chọn ngôn ngữ nay nằm ở popup ấn giữ dấu Chấm.)

        // Apply the theme-aware tint to all icon ImageButtons
        applyToolbarIconTint(mToolbarIconColor);

        for (int pos = 0; pos < SuggestedWords.MAX_SUGGESTIONS; pos++) {
            final TextView word = new TextView(context, null, R.attr.suggestionWordStyle);
            word.setContentDescription(getResources().getString(R.string.spoken_empty_suggestion));
            word.setOnClickListener(this);
            word.setOnLongClickListener(this);
            mWordViews.add(word);
            final View divider = inflater.inflate(R.layout.suggestion_divider, null);
            mDividerViews.add(divider);
            final TextView info = new TextView(context, null, R.attr.suggestionWordStyle);
            info.setTextColor(Color.WHITE);
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, DEBUG_INFO_TEXT_SIZE_IN_DIP);
            mDebugInfoViews.add(info);
        }

        mLayoutHelper = new SuggestionStripLayoutHelper(
                context, attrs, defStyle, mWordViews, mDividerViews, mDebugInfoViews);

        mMoreSuggestionsContainer = inflater.inflate(R.layout.more_suggestions, null);
        mMoreSuggestionsView = mMoreSuggestionsContainer
                .findViewById(R.id.more_suggestions_view);
        mMoreSuggestionsBuilder = new MoreSuggestions.Builder(context, mMoreSuggestionsView);

        final Resources res = context.getResources();
        mMoreSuggestionsModalTolerance = res.getDimensionPixelOffset(
                R.dimen.config_more_suggestions_modal_tolerance);
        mMoreSuggestionsSlidingDetector = new GestureDetector(
                context, mMoreSuggestionsSlidingListener);

        updateCombatModeIconColor();
        updateVoiceInputKeyVisibility();
        updateTranslationButtonVisibility();
    }

    /**
     * Icon visibility follows the user's feature-activation preference. Entitlement is checked
     * when the feature is enabled or the icon is tapped, so disabling a feature also hides its
     * toolbar icon.
     */
    public void updatePremiumFeatureVisibility() {
        final boolean showTranslation = org.dslul.openboard.inputmethod.latin.PremiumGate
                .shouldShowFeature(getContext(), "pref_enable_translation");
        final boolean showFunnyMode = org.dslul.openboard.inputmethod.latin.PremiumGate
                .shouldShowFeature(getContext(), "pref_enable_funny_mode");
        if (mTranslateContainer != null) {
            mTranslateContainer.setVisibility(showTranslation ? VISIBLE : GONE);
        } else if (mActionTranslate != null) {
            mActionTranslate.setVisibility(showTranslation ? VISIBLE : GONE);
        }
        if (mCombatContainer != null) {
            mCombatContainer.setVisibility(showFunnyMode ? VISIBLE : GONE);
        } else if (mActionCombatMode != null) {
            mActionCombatMode.setVisibility(showFunnyMode ? VISIBLE : GONE);
        }
        updatePremiumLockBadges();
    }

    /** Small 🔒 badge on each Premium icon while its entitlement is missing. */
    public void updatePremiumLockBadges() {
        final boolean locked = org.dslul.openboard.inputmethod.latin.PremiumGate
                .needsUnlock(getContext());
        if (mTranslateLock != null) {
            mTranslateLock.setVisibility(locked ? VISIBLE : GONE);
        }
        if (mCombatLock != null) {
            mCombatLock.setVisibility(locked ? VISIBLE : GONE);
        }
    }

    /**
     * Shows the inline unlock strip inside the keyboard window. This is the
     * IME-safe path: no Activity is started, so no OEM (Samsung/Xiaomi/Oppo)
     * background-launch restriction can make the tap feel dead.
     */
    public void updateTranslationButtonVisibility() {
        updatePremiumFeatureVisibility();
    }

    /**
     * A connection back to the input method.
     * @param listener
     */
    public void setListener(final Listener listener, final View inputView) {
        mListener = listener;
        mMainKeyboardView = inputView.findViewById(R.id.keyboard_view);
    }

    public void updateVisibility(final boolean shouldBeVisible, final boolean isFullscreenMode) {
        setVisibility(VISIBLE);
        updateVoiceInputKeyVisibility();
    }

    public void updateVoiceInputKeyVisibility() {
        if (mActionVoiceInput == null) return;
        final boolean showVoiceInputKey = org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils
                .getSharedPreferences(getContext())
                .getBoolean("pref_show_voice_input_key", true);
        mActionVoiceInput.setVisibility(showVoiceInputKey ? VISIBLE : GONE);
    }

    public void setMoreSuggestionsHeight(final int remainingHeight) {
        mLayoutHelper.setMoreSuggestionsHeight(remainingHeight);
    }

    /** Suggestion strip removed — kept as no-op for call-site compat. */
    public void setSuggestions(final SuggestedWords suggestedWords, final boolean isRtlLanguage) {
    }

    public void clear() {
        removeAllDebugInfoViews();
        dismissMoreSuggestionsPanel();
    }

    private void removeAllDebugInfoViews() {
        // The debug info views may be placed as children views of this {@link SuggestionStripView}.
        for (final View debugInfoView : mDebugInfoViews) {
            final ViewParent parent = debugInfoView.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup)parent).removeView(debugInfoView);
            }
        }
    }

    private final MoreSuggestionsListener mMoreSuggestionsListener = new MoreSuggestionsListener() {
        @Override
        public void onSuggestionSelected(final SuggestedWordInfo wordInfo) {
            mListener.pickSuggestionManually(wordInfo);
            dismissMoreSuggestionsPanel();
        }

        @Override
        public void onCancelInput() {
            dismissMoreSuggestionsPanel();
        }
    };

    private final MoreKeysPanel.Controller mMoreSuggestionsController =
            new MoreKeysPanel.Controller() {
        @Override
        public void onDismissMoreKeysPanel() {
            mMainKeyboardView.onDismissMoreKeysPanel();
        }

        @Override
        public void onShowMoreKeysPanel(final MoreKeysPanel panel) {
            mMainKeyboardView.onShowMoreKeysPanel(panel);
        }

        @Override
        public void onCancelMoreKeysPanel() {
            dismissMoreSuggestionsPanel();
        }
    };

    public boolean isShowingMoreSuggestionPanel() {
        return mMoreSuggestionsView.isShowingInParent();
    }

    public void dismissMoreSuggestionsPanel() {
        mMoreSuggestionsView.dismissMoreKeysPanel();
    }

    @Override
    public boolean onLongClick(final View view) {
        // ⚙ icon chỉ còn 1 lần bấm → mở Settings. Source picker đã chuyển sang
        // long-press Space (PointerTracker), không còn long-press trên icon này.
        if (view == mClipboardKey) {
            ClipboardManager clipboardManager = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clipData = clipboardManager.getPrimaryClip();
            if (clipData != null && clipData.getItemCount() > 0 && clipData.getItemAt(0) != null) {
                String clipString = clipData.getItemAt(0).coerceToText(getContext()).toString();
                if (clipString.length() == 1) {
                    mListener.onTextInput(clipString);
                } else if (clipString.length() > 1) {
                    //awkward workaround
                    mListener.onTextInput(clipString.substring(0, clipString.length() - 1));
                    mListener.onTextInput(clipString.substring(clipString.length() - 1));
                }
            }
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                    Constants.NOT_A_CODE, this);
            return true;
        }
        // (Không còn long-press trên icon 🌐 Dịch — chọn phong cách qua chip
        // "Tự nhiên/Trang trọng" bên trong panel, không cần duplicate path.)
        // "Dịch sang…" chip đã thay thế — không còn long-press trên label.
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                Constants.NOT_A_CODE, this);
        return showMoreSuggestions();
    }

    boolean showMoreSuggestions() {
        final Keyboard parentKeyboard = mMainKeyboardView.getKeyboard();
        if (parentKeyboard == null) {
            return false;
        }
        final SuggestionStripLayoutHelper layoutHelper = mLayoutHelper;
        if (mSuggestedWords.size() <= mStartIndexOfMoreSuggestions) {
            return false;
        }
        final int stripWidth = getWidth();
        final View container = mMoreSuggestionsContainer;
        final int maxWidth = stripWidth - container.getPaddingLeft() - container.getPaddingRight();
        final MoreSuggestions.Builder builder = mMoreSuggestionsBuilder;
        builder.layout(mSuggestedWords, mStartIndexOfMoreSuggestions, maxWidth,
                (int)(maxWidth * layoutHelper.mMinMoreSuggestionsWidth),
                layoutHelper.getMaxMoreSuggestionsRow(), parentKeyboard);
        mMoreSuggestionsView.setKeyboard(builder.build());
        container.measure(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        final MoreKeysPanel moreKeysPanel = mMoreSuggestionsView;
        final int pointX = stripWidth / 2;
        final int pointY = -layoutHelper.mMoreSuggestionsBottomGap;
        moreKeysPanel.showMoreKeysPanel(this, mMoreSuggestionsController, pointX, pointY,
                mMoreSuggestionsListener);
        mOriginX = mLastX;
        mOriginY = mLastY;
        for (int i = 0; i < mStartIndexOfMoreSuggestions; i++) {
            mWordViews.get(i).setPressed(false);
        }
        return true;
    }

    // Working variables for {@link onInterceptTouchEvent(MotionEvent)} and
    // {@link onTouchEvent(MotionEvent)}.
    private int mLastX;
    private int mLastY;
    private int mOriginX;
    private int mOriginY;
    private final int mMoreSuggestionsModalTolerance;
    private boolean mNeedsToTransformTouchEventToHoverEvent;
    private boolean mIsDispatchingHoverEventToMoreSuggestions;
    private final GestureDetector mMoreSuggestionsSlidingDetector;
    private final GestureDetector.OnGestureListener mMoreSuggestionsSlidingListener =
            new GestureDetector.SimpleOnGestureListener() {
        @Override
        public boolean onScroll(MotionEvent down, MotionEvent me, float deltaX, float deltaY) {
            final float dy = me.getY() - down.getY();
            if (deltaY > 0 && dy < 0) {
                return showMoreSuggestions();
            }
            return false;
        }
    };

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent me) {
        // Detecting sliding up finger to show {@link MoreSuggestionsView}.
        if (!mMoreSuggestionsView.isShowingInParent()) {
            mLastX = (int)me.getX();
            mLastY = (int)me.getY();
            return mMoreSuggestionsSlidingDetector.onTouchEvent(me);
        }
        if (mMoreSuggestionsView.isInModalMode()) {
            return false;
        }

        final int action = me.getAction();
        final int index = me.getActionIndex();
        final int x = (int)me.getX(index);
        final int y = (int)me.getY(index);
        if (Math.abs(x - mOriginX) >= mMoreSuggestionsModalTolerance
                || mOriginY - y >= mMoreSuggestionsModalTolerance) {
            // Decided to be in the sliding suggestion mode only when the touch point has been moved
            // upward. Further {@link MotionEvent}s will be delivered to
            // {@link #onTouchEvent(MotionEvent)}.
            mNeedsToTransformTouchEventToHoverEvent =
                    AccessibilityUtils.Companion.getInstance().isTouchExplorationEnabled();
            mIsDispatchingHoverEventToMoreSuggestions = false;
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            // Decided to be in the modal input mode.
            mMoreSuggestionsView.setModalMode();
        }
        return false;
    }

    @Override
    public boolean dispatchPopulateAccessibilityEvent(final AccessibilityEvent event) {
        // Don't populate accessibility event with suggested words and voice key.
        return true;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent me) {
        if (!mMoreSuggestionsView.isShowingInParent()) {
            // Ignore any touch event while more suggestions panel hasn't been shown.
            // Detecting sliding up is done at {@link #onInterceptTouchEvent}.
            return true;
        }
        // In the sliding input mode. {@link MotionEvent} should be forwarded to
        // {@link MoreSuggestionsView}.
        final int index = me.getActionIndex();
        final int x = mMoreSuggestionsView.translateX((int)me.getX(index));
        final int y = mMoreSuggestionsView.translateY((int)me.getY(index));
        me.setLocation(x, y);
        if (!mNeedsToTransformTouchEventToHoverEvent) {
            mMoreSuggestionsView.onTouchEvent(me);
            return true;
        }
        // In sliding suggestion mode with accessibility mode on, a touch event should be
        // transformed to a hover event.
        final int width = mMoreSuggestionsView.getWidth();
        final int height = mMoreSuggestionsView.getHeight();
        final boolean onMoreSuggestions = (x >= 0 && x < width && y >= 0 && y < height);
        if (!onMoreSuggestions && !mIsDispatchingHoverEventToMoreSuggestions) {
            // Just drop this touch event because dispatching hover event isn't started yet and
            // the touch event isn't on {@link MoreSuggestionsView}.
            return true;
        }
        final int hoverAction;
        if (onMoreSuggestions && !mIsDispatchingHoverEventToMoreSuggestions) {
            // Transform this touch event to a hover enter event and start dispatching a hover
            // event to {@link MoreSuggestionsView}.
            mIsDispatchingHoverEventToMoreSuggestions = true;
            hoverAction = MotionEvent.ACTION_HOVER_ENTER;
        } else if (me.getActionMasked() == MotionEvent.ACTION_UP) {
            // Transform this touch event to a hover exit event and stop dispatching a hover event
            // after this.
            mIsDispatchingHoverEventToMoreSuggestions = false;
            mNeedsToTransformTouchEventToHoverEvent = false;
            hoverAction = MotionEvent.ACTION_HOVER_EXIT;
        } else {
            // Transform this touch event to a hover move event.
            hoverAction = MotionEvent.ACTION_HOVER_MOVE;
        }
        me.setAction(hoverAction);
        mMoreSuggestionsView.onHoverEvent(me);
        return true;
    }

    @Override
    public void onClick(final View view) {
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                Constants.CODE_UNSPECIFIED, this);
        if (view == mActionSettings) {
            final Context context = getContext();
            final Intent intent = new Intent(context, org.dslul.openboard.inputmethod.latin.settings.SettingsActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } else if (view == mActionTranslate) {
            if (mListener != null) {
                mListener.onTranslationIconClicked();
            }
        } else if (view == mActionClipboard) {
            mListener.onCodeInput(Constants.CODE_CLIPBOARD,
                    Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE,
                    false /* isKeyRepeat */);
        } else if (view == mActionCombatMode) {
            if (mListener != null) {
                mListener.onCombatModeToggled();
            }
            updateCombatModeIconColor();
        } else if (view == mActionEmoji) {
            // FIX 2: Open emoji keyboard panel
            if (mListener != null) {
                mListener.onCodeInput(
                        Constants.CODE_EMOJI,
                        Constants.SUGGESTION_STRIP_COORDINATE,
                        Constants.SUGGESTION_STRIP_COORDINATE,
                        false /* isKeyRepeat */);
            }
        } else if (view == mBtnCloseTranslate) {
            // YÊU CẦU II: đóng ô dịch.
            // 1+4. Ẩn UI + trả focus/luồng nhập về bàn phím chính (toggleTranslationUI(false)
            //      gọi setImeWindowFocusable(false) và hiện lại strip chính).
            // 2. Xóa trắng ô phụ để reset cho lần bật sau (buffer + text field).
            // 3. Chốt hạ: finishComposingText() ở ô chính để đóng băng bản dịch (xóa gạch chân).
            toggleTranslationUI(false);
            if (mTvTranslationInput != null) {
                mTvTranslationInput.setText("");
            }
            if (mListener != null) {
                mListener.onTranslationClosed();
            }
        } else if (view == mBtnSourceLang) {
            // Tap nhãn nguồn → popup chọn ngôn ngữ NGUỒN (nhóm thường-dùng + đầy đủ).
            if (mListener != null) {
                mListener.onSourceLanguageMenuRequested();
            }
        } else if (view == mBtnTargetLang) {
            // Tap nhãn đích → popup chọn ngôn ngữ ĐÍCH.
            if (mListener != null) {
                mListener.onTranslateTargetMenuRequested();
            }
        } else if (view == mBtnSwapLang) {
            // ⇄ → đảo chiều THẬT source ↔ target (logic ở LatinIME).
            if (mListener != null) {
                mListener.onSwapDirectionRequested();
            }
        }
    }

    /** Trả cả 2 nút mic (strip chính + ô dịch) về trạng thái tắt — gọi khi
     *  recognizer tự dừng (timeout/onResults/onError) để icon không kẹt đỏ/tím. */
    public void resetMicState() {
        if (mActionVoiceInput != null) setMicActive(mActionVoiceInput, false);
        if (mBtnTranslationMic != null) setMicActive(mBtnTranslationMic, false);
    }

    /** Ngưỡng (ms) phân biệt TAP vs GIỮ-tay trên nút mic. */
    private static final long MIC_HOLD_MS = 400L;

    // Mic lai hai kiểu, tự chọn theo độ dài chạm (xem listener bên dưới):
    //   TAP  → toggle nghe (tap lần nữa → dừng + dịch)
    //   GIỮ  → push-to-talk (nhả tay → dừng + dịch)
    private boolean mMicHeldSession = false;         // phiên GIỮ đang mở (đã bắt đầu nghe bằng hold)
    private boolean mMicForTranslationHeld = false;  // nút nào (strip/dịch) đang bị giữ

    // Mic lai hai kiểu, tự chọn theo độ dài chạm — KHÔNG cần MOVE:
    //   DOWN → UP nhanh (<MIC_HOLD_MS) = TAP → toggle nghe (đang nghe→dừng, chưa→bắt đầu).
    //   DOWN → giữ ≥MIC_HOLD_MS rồi UP = GIỮ → push-to-talk (UP → dừng + dịch).
    // Bắt đầu nghe bằng postDelayed(MIC_HOLD_MS) nếu là giữ, hoặc ngay ở UP nếu là tap.
    private final Runnable mMicHoldStartRunnable = () -> {
        // Hết ngưỡng giữ mà user vẫn chưa nhả → mở phiên push-to-talk + bắt đầu nghe.
        mMicHeldSession = true;
        if (mListener != null && !mListener.isVoiceListening()) {
            mListener.onVoiceInputStarted(mMicForTranslationHeld);
            final View target = mMicForTranslationHeld ? mBtnTranslationMic : mActionVoiceInput;
            if (target != null) {
                setMicActive(target, true);
                Toast.makeText(getContext(), "Đang nghe...", Toast.LENGTH_SHORT).show();
            }
        }
    };

    private final View.OnTouchListener mVoiceInputTouchListener = new View.OnTouchListener() {
        /** Dừng nghe → engine trả kết quả → (ở translate-mode) dịch. */
        private void finishListening(View v) {
            if (!mListener.isVoiceListening()) return;
            mListener.onVoiceInputStopped();
            setMicActive(v, false);
            Toast.makeText(getContext(), "Đang xử lý...", Toast.LENGTH_SHORT).show();
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (mListener == null) return false;
            final int action = event.getActionMasked();
            final boolean forTranslation = (v == mBtnTranslationMic);

            if (action == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                mMicForTranslationHeld = forTranslation;
                mMicHeldSession = false;
                // Hẹn mở phiên push-to-talk sau MIC_HOLD_MS nếu user còn giữ —
                // tap ngắn sẽ cancel runnable này ở UP trước khi nó chạy.
                v.removeCallbacks(mMicHoldStartRunnable);
                v.postDelayed(mMicHoldStartRunnable, MIC_HOLD_MS);
                return true;
            }

            if (action == MotionEvent.ACTION_UP) {
                v.setPressed(false);
                v.performClick();
                v.removeCallbacks(mMicHoldStartRunnable); // nhả trước ngưỡng → hủy phiên giữ
                if (mMicHeldSession) {
                    // GIỮ → NHẢ: push-to-talk kết thúc → dừng + dịch.
                    mMicHeldSession = false;
                    finishListening(v);
                } else {
                    // TAP ngắn → toggle.
                    if (mListener.isVoiceListening()) {
                        finishListening(v);
                    } else {
                        AudioAndHapticFeedbackManager.getInstance()
                                .performHapticAndAudioFeedback(
                                        Constants.CODE_UNSPECIFIED, SuggestionStripView.this);
                        final boolean started = mListener.onVoiceInputStarted(forTranslation);
                        if (started) {
                            setMicActive(v, true);
                            Toast.makeText(getContext(),
                                    "Đang nghe... (chạm để dừng)", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
                return true;
            }

            if (action == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                v.removeCallbacks(mMicHoldStartRunnable);
                if (mMicHeldSession) {
                    mMicHeldSession = false;
                    finishListening(v);
                }
                return true;
            }
            return false;
        }
    };

    /** Đổi trạng thái nút mic: đang nghe → nền tím (#8470FF) + icon trắng; tắt → trong suốt + tint thường. */
    private void setMicActive(View v, boolean active) {
        if (active) {
            final android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xFF8470FF); // tím brand của CMkey
            bg.setCornerRadius(v.getResources().getDisplayMetrics().density * 12f);
            v.setBackground(bg);
            if (v instanceof ImageButton) {
                androidx.core.widget.ImageViewCompat.setImageTintList(
                        (ImageButton) v,
                        android.content.res.ColorStateList.valueOf(Color.WHITE));
            }
        } else {
            v.setBackground(null);
            if (v instanceof ImageButton) {
                androidx.core.widget.ImageViewCompat.setImageTintList(
                        (ImageButton) v,
                        android.content.res.ColorStateList.valueOf(mToolbarIconColor));
            }
        }
    }



    public void toggleTranslationUI(final boolean show) {
        TranslationManager.setTranslateModeActive(show);
        if (mListener != null) {
            mListener.setImeWindowFocusable(show);
        }
        if (show) {
            mCustomToolbarStrip.setVisibility(GONE);
            mTranslationToolbarLayout.setVisibility(VISIBLE);
            if (mTranslationInputArea != null) {
                mTranslationInputArea.setVisibility(VISIBLE);
            }
            TranslationManager.clearInput();
            TranslationManager.updateInputViewText();
            TranslationManager.reloadTranslationPrefs(); // pick up Settings edits
            updateTargetLangLabel();
            if (mTvTranslationInput != null) {
                // Ô phụ cần hiện caret nhấp nháy — window IME vẫn NOT_FOCUSABLE nên
                // fake focus trên widget (vẽ caret) thay vì giành window focus thật
                // (giành thật làm Shopee/app coi editor mất focus → hide keyboard).
                TranslationInputEditText.setForceFocus(true);
                mTvTranslationInput.setFocusable(true);
                mTvTranslationInput.setFocusableInTouchMode(true);
                mTvTranslationInput.setCursorVisible(true);
                mTvTranslationInput.requestFocus();
                if (mTvTranslationInput instanceof android.widget.EditText) {
                    ((android.widget.EditText) mTvTranslationInput)
                            .setSelection(mTvTranslationInput.getText().length());
                }
            }
        } else {
            TranslationInputEditText.setForceFocus(false);
            mTranslationToolbarLayout.setVisibility(GONE);
            if (mTranslationInputArea != null) {
                mTranslationInputArea.setVisibility(GONE);
            }
            mCustomToolbarStrip.setVisibility(VISIBLE);
            // Wipe the whole secondary-input state — otherwise a re-open
            // resurrects last session's text (engineBuffer + raw mirror).
            TranslationManager.clearInput();
            TranslationManager.updateInputViewText();
        }
    }
 
    /** Repaint nhãn source trên Space khi source đổi mà subtype giữ nguyên. */
    public void invalidateSpacebarSource() {
        if (mMainKeyboardView != null) {
            mMainKeyboardView.invalidateSpacebarSource();
        }
    }

    public void updateTargetLangLabel() {
        if (mBtnSourceLang != null) {
            // Nếu engine đoán được nguồn khác (auto-detect), hiển thị "EN? →" để
            // user biết có gợi ý; vẫn giữ nguồn-thật cho picker.
            final String detected = TranslationManager.getDetectedSourceId();
            String name = TranslationManager.sourceDisplayName();
            if (detected != null && !detected.equals(
                    TranslateSourceState.getCurrentSourceId())) {
                final org.dslul.openboard.inputmethod.latin.TranslateSourceState.SourceChoice dc =
                        TranslateSourceState.getSOURCES().stream()
                            .filter(s -> s.getId().equals(detected))
                            .findFirst().orElse(null);
                if (dc != null) name = name + "  ⓘ→" + dc.getLabel();
            }
            mBtnSourceLang.setText(name);
        }
        if (mBtnTargetLang != null) {
            mBtnTargetLang.setText(TranslationManager.getCurrentTargetLanguage().getDisplayName());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        dismissMoreSuggestionsPanel();
    }

    @Override
    protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
        // Called by the framework when the size is known. Show the important notice if applicable.
        // This may be overriden by showing suggestions later, if applicable.
    }

    private void applyToolbarIconTint(final int color) {
        if (mActionSettings != null)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                mActionSettings,
                android.content.res.ColorStateList.valueOf(color));
        if (mActionTranslate != null)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                mActionTranslate,
                android.content.res.ColorStateList.valueOf(color));
        if (mActionClipboard != null)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                mActionClipboard,
                android.content.res.ColorStateList.valueOf(color));
        if (mActionVoiceInput instanceof ImageButton)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                (ImageButton) mActionVoiceInput,
                android.content.res.ColorStateList.valueOf(color));
        if (mBtnCloseTranslate != null)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                mBtnCloseTranslate,
                android.content.res.ColorStateList.valueOf(color));
        if (mBtnTranslationMic != null)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                mBtnTranslationMic,
                android.content.res.ColorStateList.valueOf(color));
        // FIX 2: Apply tint-compatible color to emoji TextView
        if (mActionEmoji != null) {
            mActionEmoji.setTextColor(color);
        }
    }

    public void updateCombatModeIconColor() {
        if (mActionCombatMode == null) return;
        if (GhostEngine.isCombatModeActive()) {
            mActionCombatMode.setTextColor(Color.RED);
        } else {
            // Use the theme-resolved color, not hardcoded white
            mActionCombatMode.setTextColor(mToolbarIconColor);
        }
    }
}
