package org.dslul.openboard.inputmethod.latin

import android.content.Context
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils

/** Resolves the persisted quick-typing choice without coupling it to a transformer. */
object TypingModeResolver {
    const val TELEX = "telex"
    const val VNI = "vni"
    const val ENGLISH = "en"
    private const val PREF = "pref_fast_typing_lang"

    // ----------------------------------------------------------------
    // Shared app context + forced-English flag (moved out of the old
    // TelexEngine so the engine port can drop the legacy file entirely).
    // ----------------------------------------------------------------
    @JvmField
    var appContext: Context? = null

    /**
     * Cờ tạm (chỉ trong RAM, không ghi vào SharedPreferences): bật khi con trỏ đang
     * ở ô mật khẩu để tạm buộc gõ tiếng Anh, tự tắt khi rời ô. Không đụng tới lựa
     * chọn Việt/Anh của người dùng.
     */
    @JvmField
    var forceEnglishForField: Boolean = false

    /** Returns true when the user has selected English-only mode (Telex bypass). */
    @JvmStatic
    fun isEnglishMode(): Boolean {
        return effectiveMode(appContext) == ENGLISH
    }

    @JvmStatic
    fun normalize(value: String?): String = when (value?.lowercase()) {
        "vi", TELEX -> TELEX
        VNI -> VNI
        ENGLISH -> ENGLISH
        else -> TELEX
    }

    @JvmStatic
    fun selectedMode(context: Context?): String {
        val prefs = (context ?: appContext)?.let { DeviceProtectedUtils.getSharedPreferences(it) }
        // Mặc định TELEX — người dùng Việt mở app lần đầu gõ được ngay.
        return normalize(prefs?.getString(PREF, TELEX))
    }

    @JvmStatic
    fun effectiveMode(context: Context?): String {
        if (forceEnglishForField) return ENGLISH
        return selectedMode(context)
    }

    @JvmStatic
    fun preferenceKey(): String = PREF
}
