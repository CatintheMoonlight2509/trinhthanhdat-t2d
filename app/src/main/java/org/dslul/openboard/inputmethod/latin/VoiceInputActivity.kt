package org.dslul.openboard.inputmethod.latin

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log

/**
 * Thin Activity dùng DUY NHẤT để xin quyền RECORD_AUDIO thay cho IME service
 * (service không thể tự hiện hộp thoại xin quyền). Sau khi hộp thoại được xử lý,
 * Activity tự finish. Việc nhận dạng giọng nói thật sự do inline SpeechRecognizer
 * trong LatinIME đảm nhiệm ("gọi API ngầm", không mở cửa sổ nhận dạng của hệ thống).
 */
class VoiceInputActivity : Activity() {

    companion object {
        private const val TAG = "VoiceInputActivity"
        private const val REQUEST_CODE_PERMISSION = 200
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            // Đã có quyền — không cần làm gì.
            finish()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_CODE_PERMISSION
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSION) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Log.i(TAG, "RECORD_AUDIO permission granted — inline SpeechRecognizer is ready.")
            } else {
                Log.w(TAG, "RECORD_AUDIO permission denied by user.")
            }
        }
        finish()
    }
}
