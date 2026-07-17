package com.trindev.voicemonitor.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.ByteArrayOutputStream

/**
 * Push-to-talk recorder: captures raw 16 kHz mono PCM16 from the microphone.
 *
 * Usage: call [start] when the PTT button is pressed and [stop] when it is
 * released; [stop] returns the raw PCM captured so far (wrap it with
 * [WavCodec.pcmToWav] before uploading). Capture is hard-capped at
 * [MAX_DURATION_MS]; audio past the cap is discarded.
 *
 * Threading: [start] and [stop] are expected to be called from the main thread
 * (they are also safe from any single caller thread); the actual
 * `AudioRecord.read` loop runs on an internal background thread that [stop]
 * joins before returning. Calling [stop] without a prior [start] is safe and
 * returns an empty array.
 *
 * The caller MUST hold the RECORD_AUDIO runtime permission before calling
 * [start]; without it, AudioRecord fails to initialize and this recorder
 * degrades to capturing nothing (no crash).
 */
class PttRecorder {

    companion object {
        const val SAMPLE_RATE = 16_000
        const val MIN_DURATION_MS = 300L
        const val MAX_DURATION_MS = 10_000L

        private const val TAG = "PttRecorder"
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val BYTES_PER_SAMPLE = 2 // PCM16 mono
        private const val BYTES_PER_SECOND = SAMPLE_RATE * BYTES_PER_SAMPLE
        private const val READ_CHUNK_BYTES = 2048

        /** Hard cap on captured PCM bytes, equivalent to MAX_DURATION_MS of audio. */
        private val MAX_PCM_BYTES: Int =
            (BYTES_PER_SECOND.toLong() * MAX_DURATION_MS / 1000L).toInt()
    }

    private val lock = Any()

    /** Guarded by [lock]; non-null only between a successful start() and the next stop(). */
    private var audioRecord: AudioRecord? = null
    private var readerThread: Thread? = null

    /** Written only by the reader thread; read in stop() after joining that thread. */
    private val pcmBuffer = ByteArrayOutputStream()

    @Volatile
    private var recording = false

    /** True between a successful [start] and the matching [stop]. */
    val isRecording: Boolean
        get() = recording

    @Volatile
    private var lastDurationMsField = 0L

    /** Duration of the last finished recording, derived from the captured PCM length. */
    val lastDurationMs: Long
        get() = lastDurationMsField

    /**
     * Begins capturing microphone audio on a background thread.
     * No-op if already recording or if AudioRecord cannot be initialized
     * (e.g. missing RECORD_AUDIO permission or mic in use).
     */
    @SuppressLint("MissingPermission") // caller must hold RECORD_AUDIO before calling start()
    fun start() {
        synchronized(lock) {
            if (recording) return

            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_ENCODING)
            // At least 1 second of headroom so slow reads never drop samples.
            val bufferSize = maxOf(minBuf, BYTES_PER_SECOND)

            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_ENCODING,
                bufferSize,
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord failed to initialize; check RECORD_AUDIO permission")
                record.release()
                return
            }

            try {
                record.startRecording()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "AudioRecord.startRecording failed", e)
                record.release()
                return
            }

            pcmBuffer.reset()
            audioRecord = record
            recording = true
            readerThread = Thread({ readLoop(record) }, "PttRecorderRead").also { it.start() }
        }
    }

    /**
     * Stops capturing, joins the reader thread, releases the recorder, and
     * returns the raw PCM captured so far (at most [MAX_DURATION_MS] worth).
     * Safe to call without a prior [start]; returns an empty array in that case.
     */
    fun stop(): ByteArray {
        val record: AudioRecord?
        val thread: Thread?
        synchronized(lock) {
            record = audioRecord
            thread = readerThread
            audioRecord = null
            readerThread = null
            recording = false
        }

        if (record == null && thread == null) return ByteArray(0)

        // Stop the hardware first so any blocking read() in the loop returns promptly.
        if (record != null) {
            try {
                record.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "AudioRecord.stop failed", e)
            }
        }
        if (thread != null) {
            try {
                thread.join()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                Log.w(TAG, "Interrupted while joining reader thread", e)
            }
        }
        record?.release()

        val pcm = pcmBuffer.toByteArray()
        lastDurationMsField = pcm.size.toLong() * 1000L / BYTES_PER_SECOND
        return pcm
    }

    /** Background read loop: drains the mic into [pcmBuffer] until stopped or capped. */
    private fun readLoop(record: AudioRecord) {
        val chunk = ByteArray(READ_CHUNK_BYTES)
        var total = 0
        while (recording && total < MAX_PCM_BYTES) {
            val read = record.read(chunk, 0, chunk.size)
            if (read > 0) {
                val toWrite = minOf(read, MAX_PCM_BYTES - total)
                pcmBuffer.write(chunk, 0, toWrite)
                total += toWrite
            } else if (read < 0) {
                Log.w(TAG, "AudioRecord.read returned error code $read; stopping capture")
                break
            }
            // read == 0 means no data yet (or recorder stopped); loop re-checks flags.
        }
    }
}
