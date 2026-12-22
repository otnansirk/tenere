package id.digitalsekuriti.doboosgps

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator

/** Bunyi "bip" saat kode terbaca. Mengikuti volume media; pilihan mute disimpan. */
class ScanSound(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // ToneGenerator bisa gagal dibuat bila audio sistem sibuk; scan tetap harus jalan.
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull()

    var muted: Boolean
        get() = prefs.getBoolean("scan_muted", false)
        set(value) = prefs.edit().putBoolean("scan_muted", value).apply()

    fun beep() {
        if (!muted) runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 150) }
    }

    fun release() {
        tone?.release()
    }
}
