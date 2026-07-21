package com.trindev.voicemonitor.engine

import android.util.Log
import com.trindev.voicemonitor.net.ApiResult
import com.trindev.voicemonitor.net.VoiceApi
import com.trindev.voicemonitor.settings.SettingsStore
import com.trindev.voicemonitor.voice.WavCodec

/**
 * `cloud` flavor engine: wraps the raw PCM in a WAV and posts it to the
 * voice-api backend (API contract v1), exactly as the original app did.
 * The base URL is read live from [settings] on every request.
 */
class CloudVoiceEngine(private val settings: SettingsStore) : VoiceEngine {

    private val api = VoiceApi(baseUrlProvider = { settings.baseUrl })

    override suspend fun recognize(pcm: ByteArray, sampleRate: Int): EngineOutcome {
        val wav = WavCodec.pcmToWav(pcm, sampleRate = sampleRate)
        return when (val result = api.postCommand(wav)) {
            is ApiResult.Ok -> {
                val r = result.value
                EngineOutcome.Ok(
                    EngineResult(
                        transcript = r.transcript,
                        intent = r.intent,
                        action = r.action,
                        confidence = r.confidence,
                        totalMs = r.timings_ms.total,
                    )
                )
            }
            is ApiResult.Failure -> {
                Log.w(TAG, "command failed http=${result.httpCode} code=${result.code}")
                val msg = if (result.code == "MODEL_NOT_READY" || result.httpCode == 503) {
                    MSG_MODEL_NOT_READY
                } else {
                    MSG_SEND_FAILED
                }
                EngineOutcome.Error(msg)
            }
            is ApiResult.NetworkError -> {
                Log.w(TAG, "command network error", result.exception)
                EngineOutcome.Error(MSG_CONNECTION_FAILED)
            }
        }
    }

    override suspend fun status(): EngineStatus = when (val result = api.healthz()) {
        is ApiResult.Ok -> {
            val h = result.value
            if (h.warm) {
                EngineStatus(EngineHealth.GREEN, "${h.engine}/${h.model}")
            } else {
                EngineStatus(EngineHealth.YELLOW, HEALTH_DETAIL_LOADING)
            }
        }
        is ApiResult.Failure -> EngineStatus(EngineHealth.RED, "HTTP ${result.httpCode}")
        is ApiResult.NetworkError -> EngineStatus(EngineHealth.RED, HEALTH_DETAIL_OFFLINE)
    }

    private companion object {
        const val TAG = "CloudVoiceEngine"
        const val MSG_MODEL_NOT_READY = "ระบบกำลังเตรียมโมเดล รอสักครู่"
        const val MSG_SEND_FAILED = "ส่งเสียงไม่สำเร็จ ลองอัดใหม่"
        const val MSG_CONNECTION_FAILED = "เชื่อมต่อ backend ไม่ได้ — เช็ค network / Base URL ใน Settings"
        const val HEALTH_DETAIL_LOADING = "กำลังโหลดโมเดล"
        const val HEALTH_DETAIL_OFFLINE = "ต่อ backend ไม่ได้"
    }
}
