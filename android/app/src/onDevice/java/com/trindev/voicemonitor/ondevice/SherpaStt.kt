package com.trindev.voicemonitor.ondevice

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

/**
 * On-device Thai speech-to-text via sherpa-onnx (offline Whisper, CPU int8).
 *
 * The model files are bundled in the on-device flavor's assets (fetched by
 * scripts/fetch-ondevice-assets.sh; not committed to git, per the no-weights
 * rule). Constructing this loads the model — do it off the main thread.
 */
class SherpaStt(assets: AssetManager) {

    private val recognizer: OfflineRecognizer = OfflineRecognizer(
        assetManager = assets,
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = FEATURE_DIM),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = "$MODEL_DIR/$MODEL_PREFIX-encoder.int8.onnx",
                    decoder = "$MODEL_DIR/$MODEL_PREFIX-decoder.int8.onnx",
                    language = "th",
                    task = "transcribe",
                    tailPaddings = 2000,
                ),
                tokens = "$MODEL_DIR/$MODEL_PREFIX-tokens.txt",
                numThreads = 4,
                debug = false,
            ),
        ),
    )

    /** Transcribe 16 kHz mono float samples (range -1..1) to text. */
    fun transcribe(samples: FloatArray, sampleRate: Int): String {
        val stream = recognizer.createStream()
        stream.acceptWaveform(samples, sampleRate)
        recognizer.decode(stream)
        val text = recognizer.getResult(stream).text
        stream.release()
        return text.trim()
    }

    fun close() = recognizer.release()

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val FEATURE_DIM = 80
        // Swap this constant (and the fetched files) to trade size for accuracy:
        // "base" (~180MB APK, weak Thai) or "small" (~476MB APK, usable Thai).
        const val MODEL_DIR = "whisper"
        const val MODEL_PREFIX = "small"
    }
}
