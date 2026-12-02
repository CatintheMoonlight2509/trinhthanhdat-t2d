package org.dslul.openboard.inputmethod.latin

import android.content.Context
import android.content.SharedPreferences

/**
 * Remembers the last system-owned safe-area insets (bottom / left / right) that were
 * observed for a given app + orientation + fullscreen key.
 *
 * <p>Some devices (notably MIUI) stop dispatching a non-zero {@code navigationBars()}
 * bottom inset to the IME window after the keyboard has been up for a while. On those
 * deliveries the live inset collapses to 0 and the keyboard would slide back under the
 * nav bar. Keeping a per-app snapshot lets us fall back to the last real value.
 *
 * <p>Key = last real inset; "0" is a valid observed value on devices that genuinely
 * have no nav bar (e.g. a fullscreen landscape app) and is recorded once the insets
 * have actually been delivered. {@link #hasData} distinguishes "never saw insets for
 * this key" from "saw them and they were zero", so we never seed an all-zero snapshot.
 */
internal object ImeSafeAreaCache {

    // v2: bản trước gộp displayCutout vào inset cạnh → cache đang giữ giá trị sai. Đổi
    // tên file prefs để làm mới — bản cũ không còn được đọc.
    private const val PREFS_NAME = "ime_safe_area_cache_v2"
    private const val SUFFIX_BOTTOM = "_bottom"
    private const val SUFFIX_LEFT = "_left"
    private const val SUFFIX_RIGHT = "_right"
    private const val SUFFIX_SEEN = "_seen"

    @JvmStatic
    fun hasData(context: Context, key: String): Boolean =
            prefs(context).getBoolean(key + SUFFIX_SEEN, false)

    @JvmStatic
    fun getBottom(context: Context, key: String): Int =
            prefs(context).getInt(key + SUFFIX_BOTTOM, 0)

    @JvmStatic
    fun getLeft(context: Context, key: String): Int =
            prefs(context).getInt(key + SUFFIX_LEFT, 0)

    @JvmStatic
    fun getRight(context: Context, key: String): Int =
            prefs(context).getInt(key + SUFFIX_RIGHT, 0)

    /**
     * Records the observed insets. Insets are dispatched on every layout pass, so skip the
     * write when nothing changed — otherwise this would hit SharedPreferences continuously
     * while the keyboard is up.
     */
    @JvmStatic
    fun put(context: Context, key: String, left: Int, right: Int, bottom: Int) {
        val prefs = prefs(context)
        if (prefs.getBoolean(key + SUFFIX_SEEN, false)
                && prefs.getInt(key + SUFFIX_LEFT, 0) == left
                && prefs.getInt(key + SUFFIX_RIGHT, 0) == right
                && prefs.getInt(key + SUFFIX_BOTTOM, 0) == bottom) {
            return
        }
        prefs.edit()
                .putInt(key + SUFFIX_LEFT, left)
                .putInt(key + SUFFIX_RIGHT, right)
                .putInt(key + SUFFIX_BOTTOM, bottom)
                .putBoolean(key + SUFFIX_SEEN, true)
                .apply()
    }

    /**
     * Builds a stable key from the foreground app's package, the screen orientation
     * (portrait / landscape), and whether the IME is in its fullscreen extract mode.
     * Bottom inset is also remembered per the "bottom nav bar only applies in
     * fullscreen-landscape" rule the rest of LatinIME uses.
     */
    @JvmStatic
    fun keyFor(editorInfoPackageName: String?, orientation: Int): String {
        val pkg = editorInfoPackageName ?: "unknown"
        val orient = if (orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                "land" else "port"
        return pkg + "|" + orient
    }

    private fun prefs(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
