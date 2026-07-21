package com.trindev.voicemonitor.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Spoken confirmation ("read-back") of a recognized command, like a voice
 * assistant. Wraps Android's on-device TextToSpeech with a Thai voice; fully
 * offline and degrades quietly (no crash, just silent) when a Thai voice is
 * unavailable on the device.
 */
class SpeechFeedback(context: Context) {

    @Volatile private var ready = false
    @Volatile private var languageOk = false
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts.setLanguage(Locale("th", "TH"))
                languageOk = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                if (!languageOk) Log.w(TAG, "Thai TTS voice not available (result=$result)")
                tts.setSpeechRate(1.0f)
                ready = true
            } else {
                Log.w(TAG, "TextToSpeech init failed: status=$status")
            }
        }
    }

    /** Speak [text], interrupting any previous read-back. No-op until ready. */
    fun speak(text: String) {
        if (!ready || !languageOk || text.isBlank()) return
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
    }

    fun shutdown() {
        runCatching {
            tts.stop()
            tts.shutdown()
        }
    }

    private companion object {
        const val TAG = "SpeechFeedback"
        const val UTTERANCE_ID = "voicemonitor-readback"
    }
}
