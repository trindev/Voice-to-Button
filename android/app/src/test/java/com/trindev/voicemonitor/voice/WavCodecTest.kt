package com.trindev.voicemonitor.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Verifies the 44-byte RIFF/WAVE header produced by [WavCodec.pcmToWav]:
 * magic bytes at the right offsets, chunk sizes, little-endian field encoding,
 * total output length, and the empty-PCM edge case.
 */
class WavCodecTest {

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String =
        String(bytes, offset, length, Charsets.US_ASCII)

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun leShort(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()

    /** 100 ms of a deterministic non-trivial PCM16 mono 16 kHz payload (3200 bytes). */
    private fun samplePcm(size: Int = 3200): ByteArray =
        ByteArray(size) { i -> (i * 31 + 7).toByte() }

    @Test
    fun magicBytesAtCorrectOffsets() {
        val wav = WavCodec.pcmToWav(samplePcm())

        assertEquals("RIFF", ascii(wav, 0, 4))
        assertEquals("WAVE", ascii(wav, 8, 4))
        assertEquals("fmt ", ascii(wav, 12, 4))
        assertEquals("data", ascii(wav, 36, 4))
    }

    @Test
    fun chunkSizesAreThirtySixPlusNAndN() {
        val pcm = samplePcm()
        val wav = WavCodec.pcmToWav(pcm)

        assertEquals(36 + pcm.size, leInt(wav, 4)) // RIFF chunk size
        assertEquals(16, leInt(wav, 16)) // fmt chunk size (PCM)
        assertEquals(pcm.size, leInt(wav, 40)) // data chunk size
    }

    @Test
    fun formatFieldsForDefaultConfig() {
        val wav = WavCodec.pcmToWav(samplePcm())

        assertEquals(1, leShort(wav, 20)) // audio format = PCM
        assertEquals(1, leShort(wav, 22)) // channels = mono
        assertEquals(16_000, leInt(wav, 24)) // sample rate
        assertEquals(32_000, leInt(wav, 28)) // byte rate = 16000 * 1 * 16 / 8
        assertEquals(2, leShort(wav, 32)) // block align = 1 * 16 / 8
        assertEquals(16, leShort(wav, 34)) // bits per sample
    }

    @Test
    fun derivedFieldsForNonDefaultConfig() {
        val wav = WavCodec.pcmToWav(samplePcm(), sampleRate = 8_000, channels = 2, bitsPerSample = 8)

        assertEquals(2, leShort(wav, 22)) // channels
        assertEquals(8_000, leInt(wav, 24)) // sample rate
        assertEquals(16_000, leInt(wav, 28)) // byte rate = 8000 * 2 * 8 / 8
        assertEquals(2, leShort(wav, 32)) // block align = 2 * 8 / 8
        assertEquals(8, leShort(wav, 34)) // bits per sample
    }

    @Test
    fun multiByteFieldsAreLittleEndianRawBytes() {
        val wav = WavCodec.pcmToWav(samplePcm())

        // sampleRate 16000 = 0x3E80 -> LE bytes 80 3E 00 00 at offset 24
        assertArrayEquals(
            byteArrayOf(0x80.toByte(), 0x3E, 0x00, 0x00),
            wav.copyOfRange(24, 28),
        )
        // byteRate 32000 = 0x7D00 -> LE bytes 00 7D 00 00 at offset 28
        assertArrayEquals(
            byteArrayOf(0x00, 0x7D, 0x00, 0x00),
            wav.copyOfRange(28, 32),
        )
        // bitsPerSample 16 = 0x0010 -> LE bytes 10 00 at offset 34
        assertArrayEquals(
            byteArrayOf(0x10, 0x00),
            wav.copyOfRange(34, 36),
        )
    }

    @Test
    fun outputLengthIsFortyFourPlusN() {
        val pcm = samplePcm()
        val wav = WavCodec.pcmToWav(pcm)

        assertEquals(44 + pcm.size, wav.size)
    }

    @Test
    fun pcmPayloadCopiedVerbatimAfterHeader() {
        val pcm = samplePcm()
        val wav = WavCodec.pcmToWav(pcm)

        assertArrayEquals(pcm, wav.copyOfRange(44, wav.size))
    }

    @Test
    fun emptyPcmProducesHeaderOnlyWav() {
        val wav = WavCodec.pcmToWav(ByteArray(0))

        assertEquals(44, wav.size)
        assertEquals("RIFF", ascii(wav, 0, 4))
        assertEquals("WAVE", ascii(wav, 8, 4))
        assertEquals("fmt ", ascii(wav, 12, 4))
        assertEquals("data", ascii(wav, 36, 4))
        assertEquals(36, leInt(wav, 4)) // RIFF chunk size = 36 + 0
        assertEquals(0, leInt(wav, 40)) // data chunk size = 0
    }
}
