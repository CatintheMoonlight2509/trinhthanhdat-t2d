package org.dslul.openboard.inputmethod.latin

import android.content.Context
import org.dslul.openboard.inputmethod.latin.utils.DeviceProtectedUtils

/**
 * Nhóm "thường dùng" cho mỗi bảng chọn ngôn ngữ (source và target riêng).
 * Tối đa [MAX_RECENT] mục; khi thêm mới quá số lượng thì mục cũ nhất (ít được
 * chọn gần nhất) bị đẩy ra — mục vừa thêm luôn đứng đầu. Persisted qua
 * SharedPreferences như một chuỗi phân-cách-`,`.
 */
object RecentLanguages {

    const val MAX_RECENT = 5

    private const val PREF_SOURCE = "pref_translate_recent_source_langs"
    private const val PREF_TARGET = "pref_translate_recent_target_langs"
    private const val PREF_MIGRATED_AUTO_DETECT_STAR =
        "pref_translate_migrated_auto_detect_star"

    private fun prefs(context: Context) =
        DeviceProtectedUtils.getSharedPreferences(context.applicationContext)

    /**
     * Mặc định khi pref CHƯA tồn tại (user mới cài / chưa từng star hay gỡ):
     *   - source: Telex + VNI (đúng phần lớn user VI gõ Telex/VNI).
     *   - target: English.
     * Chỉ áp dụng lúc pref==null — nếu user đã gỡ hết sao (pref="") thì tôn
     * trọng lựa chọn rỗng, không ép default quay lại.
     */
    private val DEFAULT_SOURCES = listOf("auto", "telex", "vni")
    private val DEFAULT_TARGETS = listOf("en")

    /** Danh sách id/code ngôn ngữ "thường dùng" (mới nhất đầu). */
    @JvmStatic
    fun recentSources(context: Context): List<String> {
        val p = prefs(context)
        val raw = p.getString(PREF_SOURCE, null)
        if (raw == null) return DEFAULT_SOURCES
        var result = readList(raw)
        if (!p.getBoolean(PREF_MIGRATED_AUTO_DETECT_STAR, false)) {
            if ("auto" !in result) {
                result = (listOf("auto") + result).take(MAX_RECENT)
                writeList(p, PREF_SOURCE, result)
            }
            p.edit().putBoolean(PREF_MIGRATED_AUTO_DETECT_STAR, true).apply()
        }
        return result
    }

    @JvmStatic
    fun recentTargets(context: Context): List<String> {
        val raw = prefs(context).getString(PREF_TARGET, null) ?: return DEFAULT_TARGETS
        return readList(raw)
    }

    /** Đẩy [id] lên đầu danh sách nguồn (đã có thì bỏ rồi thêm lại đầu). */
    @JvmStatic
    fun pushSource(context: Context, id: String) {
        writeList(prefs(context), PREF_SOURCE,
            (listOf(id) + recentSources(context).filter { it != id }).take(MAX_RECENT))
    }

    @JvmStatic
    fun pushTarget(context: Context, code: String) {
        writeList(prefs(context), PREF_TARGET,
            (listOf(code) + recentTargets(context).filter { it != code }).take(MAX_RECENT))
    }

    /** Gỡ [id] khỏi nhóm thường-dùng (dấu X trên mục đã-sao). */
    @JvmStatic
    fun removeSource(context: Context, id: String) {
        writeList(prefs(context), PREF_SOURCE, recentSources(context).filter { it != id })
    }

    @JvmStatic
    fun removeTarget(context: Context, code: String) {
        writeList(prefs(context), PREF_TARGET, recentTargets(context).filter { it != code })
    }

    @JvmStatic
    fun isRecentSource(context: Context, id: String): Boolean = id in recentSources(context)

    @JvmStatic
    fun isRecentTarget(context: Context, code: String): Boolean = code in recentTargets(context)

    private fun readList(raw: String?): List<String> =
        raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    private fun writeList(prefs: android.content.SharedPreferences?, key: String, list: List<String>) {
        prefs?.edit()?.putString(key, list.joinToString(","))?.apply()
    }
}
