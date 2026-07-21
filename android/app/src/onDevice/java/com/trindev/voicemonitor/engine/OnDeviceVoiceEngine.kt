package com.trindev.voicemonitor.engine

import android.app.Application
import android.util.Log
import com.trindev.voicemonitor.net.ActionDto
import com.trindev.voicemonitor.ondevice.CompiledRegistry
import com.trindev.voicemonitor.ondevice.OnDeviceMatcher
import com.trindev.voicemonitor.ondevice.SherpaStt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * `onDevice` flavor engine: fully offline. Bundled whisper (sherpa-onnx)
 * transcribes the audio and the Kotlin port of the intent matcher
 * ([OnDeviceMatcher]) resolves the command — no backend, no network.
 *
 * The registry (all phrases + gated/extendable flags) is compiled from
 * backend/intents.yaml, so every phrase the backend understands is understood
 * here too. The whisper model loads on a background thread; recognition
 * before it is ready surfaces a "model loading" message.
 */
class OnDeviceVoiceEngine(app: Application) : VoiceEngine {

    private val assets = app.assets
    private val matcher: OnDeviceMatcher = run {
        val json = assets.open(REGISTRY_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
        OnDeviceMatcher(CompiledRegistry.parse(json))
    }

    @Volatile private var stt: SherpaStt? = null
    @Volatile private var loadState: LoadState = LoadState.LOADING

    private enum class LoadState { LOADING, READY, FAILED }

    init {
        // Loading the whisper decoder (~100+MB) must not block the main thread.
        Thread {
            try {
                stt = SherpaStt(assets)
                loadState = LoadState.READY
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to load on-device whisper model", t)
                loadState = LoadState.FAILED
            }
        }.apply { isDaemon = true; name = "sherpa-load" }.start()
    }

    override suspend fun recognize(pcm: ByteArray, sampleRate: Int): EngineOutcome {
        val engine = stt ?: return EngineOutcome.Error(
            if (loadState == LoadState.FAILED) MSG_MODEL_FAILED else MSG_MODEL_LOADING
        )
        return try {
            withContext(Dispatchers.Default) {
                val start = System.currentTimeMillis()
                val transcript = engine.transcribe(pcmToFloat(pcm), sampleRate)
                val m = matcher.match(transcript)
                EngineOutcome.Ok(
                    EngineResult(
                        transcript = transcript,
                        intent = m.intent,
                        action = ActionDto(
                            type = m.action.type,
                            target = m.action.target,
                            confirm = m.action.confirm,
                        ),
                        confidence = m.confidence,
                        totalMs = System.currentTimeMillis() - start,
                    )
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "on-device recognition failed", t)
            EngineOutcome.Error(MSG_STT_FAILED)
        }
    }

    override suspend fun status(): EngineStatus = when (loadState) {
        LoadState.READY -> EngineStatus(EngineHealth.GREEN, DETAIL_READY)
        LoadState.LOADING -> EngineStatus(EngineHealth.YELLOW, DETAIL_LOADING)
        LoadState.FAILED -> EngineStatus(EngineHealth.RED, DETAIL_FAILED)
    }

    override fun close() {
        runCatching { stt?.close() }
        stt = null
    }

    /** Little-endian PCM16 bytes -> float samples in -1..1. */
    private fun pcmToFloat(pcm: ByteArray): FloatArray {
        val shorts = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val out = FloatArray(shorts.remaining())
        var i = 0
        while (shorts.hasRemaining()) {
            out[i++] = shorts.get() / 32768.0f
        }
        return out
    }

    private companion object {
        const val TAG = "OnDeviceVoiceEngine"
        const val REGISTRY_ASSET = "intents_compiled.json"
        const val DETAIL_READY = "on-device/whisper-small"
        const val DETAIL_LOADING = "กำลังโหลดโมเดล"
        const val DETAIL_FAILED = "โหลดโมเดลไม่สำเร็จ"
        const val MSG_MODEL_LOADING = "กำลังโหลดโมเดล รอสักครู่แล้วลองใหม่"
        const val MSG_MODEL_FAILED = "โหลดโมเดลไม่สำเร็จ"
        const val MSG_STT_FAILED = "ถอดเสียงไม่สำเร็จ ลองใหม่"
    }
}
