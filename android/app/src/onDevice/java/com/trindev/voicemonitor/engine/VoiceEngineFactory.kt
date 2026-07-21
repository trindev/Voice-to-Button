package com.trindev.voicemonitor.engine

import android.app.Application
import com.trindev.voicemonitor.settings.SettingsStore

/** `onDevice` flavor: fully offline whisper + Kotlin matcher (no backend). */
object VoiceEngineFactory {
    @Suppress("UNUSED_PARAMETER")
    fun create(app: Application, settings: SettingsStore): VoiceEngine = OnDeviceVoiceEngine(app)
}
