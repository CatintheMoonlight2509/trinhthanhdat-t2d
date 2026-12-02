package org.dslul.openboard.inputmethod.latin.suggestions;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.EditText;

import org.dslul.openboard.inputmethod.latin.TranslationManager;

/**
 * EditText used for the translation toolbar's input field.
 *
 * The OS paste action writes directly into the widget, bypassing the keyboard, so
 * {@link TranslationManager}'s translationBuffer would stay empty and nothing would be
 * translated. We intercept the paste menu action here and route the clipboard text through
 * {@link TranslationManager#handlePastedText(String)} so the buffer and the visible text
 * stay in sync and the pasted passage gets translated as one unit.
 */
public class TranslationInputEditText extends EditText {

    /** Khi true, EditText tự báo "focused" để vẽ caret nhấp nháy — IME window giữ
     *  FLAG_NOT_FOCUSABLE nên focus thật không bao giờ tới; ta nói dối isFocused()
     *  để caret hiện mà KHÔNG cần window focus (tránh làm app chính mất focus /
     *  bàn phím tụt — bug Shopee đã ghi chú ở LatinIME.setImeWindowFocusable). */
    private static volatile boolean sForceFocus = false;

    /** Bật/tắt fake-focus: chỉ khi panel dịch mở. */
    public static void setForceFocus(boolean focus) {
        sForceFocus = focus;
    }

    public TranslationInputEditText(final Context context) {
        super(context);
    }

    public TranslationInputEditText(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public TranslationInputEditText(final Context context, final AttributeSet attrs,
            final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public boolean isFocused() {
        // Báo "đang focus" khi panel mở → EditText vẽ caret nhấp nháy bình thường
        // dù window cha không giữ focus. Chỉ ảnh hưởng rendering, không đụng
        // window focus thật của IME hay app đích.
        return sForceFocus || super.isFocused();
    }

    @Override
    public boolean onTextContextMenuItem(final int id) {
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            final CharSequence clip = getPrimaryClipText();
            if (clip != null && clip.length() > 0) {
                TranslationManager.handlePastedText(clip.toString());
                return true;
            }
            return true;
        }
        return super.onTextContextMenuItem(id);
    }

    private CharSequence getPrimaryClipText() {
        final android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getContext()
                        .getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            return null;
        }
        final android.content.ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return null;
        }
        return clip.getItemAt(0).coerceToText(getContext());
    }
}
