package com.tvplayer.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TsContentTypeSnifferTest {
    @Test
    fun acceptsTwoSyncBytesAt188BytePacketInterval() {
        val payload = ByteArray(189)
        payload[0] = 0x47
        payload[188] = 0x47
        assertTrue(hasMpegTsSync(payload))
    }

    @Test
    fun acceptsExactlyOne188BytePacket() {
        val payload = ByteArray(188)
        payload[0] = 0x47
        assertTrue(hasMpegTsSync(payload))
    }

    @Test
    fun rejectsOneSyncByteInLongerPayload() {
        val payload = ByteArray(189)
        payload[0] = 0x47
        assertFalse(hasMpegTsSync(payload))
    }

    @Test
    fun rejectsRealPngSignature() {
        val payload = ByteArray(189)
        payload[0] = 0x89.toByte()
        payload[1] = 0x50
        payload[2] = 0x4E
        payload[3] = 0x47
        payload[188] = 0x47
        assertFalse(hasMpegTsSync(payload))
    }

    @Test
    fun rejectsPlaylistAndTextBodies() {
        val playlist = "#EXTM3U\n#EXTINF:5,segment.ts".encodeToByteArray()
        val gateway = "Gateway timeout".encodeToByteArray()
        assertFalse(hasMpegTsSync(playlist))
        assertFalse(hasMpegTsSync(gateway))
    }

    @Test
    fun rejects188BytePlainTextErrorBeginningWithAsciiG() {
        val text = ("Gateway timeout " + "x".repeat(188 - "Gateway timeout ".length)).encodeToByteArray()
        assertTrue(text.size == 188)
        assertFalse(hasMpegTsSync(text))
    }

    @Test
    fun rejects189BytePlainTextErrorWithGAtBothSyncOffsets() {
        val text = ByteArray(189) { 'x'.code.toByte() }
        text[0] = 'G'.code.toByte()
        text[188] = 'G'.code.toByte()
        assertFalse(hasMpegTsSync(text))
    }

    @Test
    fun rejectsPayloadShorterThanOnePacket() {
        val payload = ByteArray(187)
        payload[0] = 0x47
        assertFalse(hasMpegTsSync(payload))
    }
}
