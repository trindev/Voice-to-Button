package com.trindev.voicemonitor.engine

import android.app.Application
import com.trindev.voicemonitor.settings.SettingsStore

/** `cloud` flavor: talk to the voice-api backend. */
object VoiceEngineFactory {
    fun create(app: Application, settings: SettingsStore): VoiceEngine = CloudVoiceEngine(settings)
}
