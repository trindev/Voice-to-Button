package com.trindev.voicemonitor.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-JVM PCM -> WAV wrapper (no android.* imports so unit tests run headless).
 *
 * Produces a standard 44-byte RIFF/WAVE header followed by the raw PCM payload,
 * all multi-byte fields little-endian, matching the backend's expectation of
 * 16 kHz mono PCM16 WAV (see docs/android-app-spec.md section 6).
 */
object WavCodec {

    private const val HEADER_SIZE = 44
    private const val FMT_CHUNK_SIZE = 16 // PCM format chunk payload size
    private const val AUDIO_FORMAT_PCM: Short = 1

    /**
     * Wraps raw PCM bytes in a standard 44-byte RIFF/WAVE header.
     *
     * Header layout (all sizes/values little-endian):
     * ```
     * offset  size  field
     *  0      4     "RIFF"
     *  4      4     36 + pcm.size          (RIFF chunk size)
     *  8      4     "WAVE"
     * 12      4     "fmt "
     * 16      4     16                     (fmt chunk size, PCM)
     * 20      2     1                      (audio format = PCM)
     * 22      2     channels
     * 24      4     sampleRate
     * 28      4     byteRate               (sampleRate * channels * bitsPerSample / 8)
     * 32      2     blockAlign             (channels * bitsPerSample / 8)
     * 34      2     bitsPerSample
     * 36      4     "data"
     * 40      4     pcm.size               (data chunk size)
     * 44      n     PCM payload
     * ```
     */
    fun pcmToWav(
        pcm: ByteArray,
        sampleRate: Int = 16_000,
        channels: Int = 1,
        bitsPerSample: Int = 16,
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val out = ByteBuffer.allocate(HEADER_SIZE + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(36 + pcm.size)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(FMT_CHUNK_SIZE)
        out.putShort(AUDIO_FORMAT_PCM)
        out.putShort(channels.toShort())
        out.putInt(sampleRate)
        out.putInt(byteRate)
        out.putShort(blockAlign.toShort())
        out.putShort(bitsPerSample.toShort())
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(pcm.size)
        out.put(pcm)
        return out.array()
    }

    /**
     * Strips a standard 44-byte RIFF/WAVE header, returning the raw PCM payload.
     *
     * Used to feed a bundled WAV asset (golden.wav) through the same PCM path
     * as a live recording. Assumes the canonical 44-byte header this codec and
     * the backend fixtures produce; returns the input unchanged if it is too
     * short to contain a header.
     */
    fun wavToPcm(wav: ByteArray): ByteArray =
        if (wav.size <= HEADER_SIZE) ByteArray(0) else wav.copyOfRange(HEADER_SIZE, wav.size)
}
