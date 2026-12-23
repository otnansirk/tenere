package id.digitalsekuriti.tenere

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator

/** The beep when a code is read. Follows the media volume; the mute choice is saved. */
class ScanSound(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // ToneGenerator can fail when the audio system is busy; scanning must still work.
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
