package com.example.mir2tester

import org.junit.Test
import org.junit.Assert.*

class Mir2LegacyProtocolTest {
    @Test fun oldModeSixBitCodecRoundTripsByteArrays() {
        for (size in 0..64) {
            val bytes = ByteArray(size) { ((it * 37 + size * 11) and 0xff).toByte() }
            assertArrayEquals("size=$size", bytes, Mir2LegacyProtocol.decode6Bit(Mir2LegacyProtocol.encode6Bit(bytes)))
        }
    }

    @Test fun defaultMessageUsesPackedLittleEndianTwelveByteLayout() {
        val msg = Mir2LegacyProtocol.DefaultMessage(
            recog = 0x12345678,
            ident = Mir2LegacyProtocol.Id.CM_ID_PASSWORD,
            param = 0x1234,
            tag = 0xabcd,
            series = 0x55aa
        )
        val bytes = Mir2LegacyProtocol.encodeMessage(msg)
        assertEquals(12, bytes.size)
        assertArrayEquals(byteArrayOf(0x78,0x56,0x34,0x12,0xd1.toByte(),0x07,0x34,0x12,0xcd.toByte(),0xab.toByte(),0xaa.toByte(),0x55), bytes)
        assertEquals(msg, Mir2LegacyProtocol.decodeMessage(bytes))
    }

    @Test fun legacyPacketFrameRoundTripsMessageAndGbkBody() {
        val msg = Mir2LegacyProtocol.DefaultMessage(ident = Mir2LegacyProtocol.Id.CM_SELECT_SERVER, param = 7)
        val body = Mir2LegacyProtocol.encodeText("东夷蛮荒一区")
        val frame = Mir2LegacyProtocol.frame(4, msg, body)
        assertTrue(frame.startsWith("#4"))
        assertTrue(frame.endsWith("!"))
        val packet = Mir2LegacyProtocol.decodeFrame(frame)
        assertEquals(4, packet.sequence)
        assertEquals(msg, packet.message)
        assertEquals("东夷蛮荒一区", packet.bodyText())
    }

    @Test fun packetSequenceIsCycledByFrameCallerRange() {
        val frame = Mir2LegacyProtocol.frame(10,
            Mir2LegacyProtocol.DefaultMessage(ident = Mir2LegacyProtocol.Id.CM_WALK))
        assertEquals(1, Mir2LegacyProtocol.decodeFrame(frame).sequence)
    }
}
