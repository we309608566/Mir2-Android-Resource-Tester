package com.example.mir2tester

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class Mir2MapDecoderTest {
    private fun fixture(tileSize: Int): ByteArray {
        val bytes = ByteArray(52 + tileSize)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 1)
        b.putShort(2, 1)
        b.putShort(52, 1)       // image index 1 -> decoded index 0
        b.putShort(54, 0)
        b.putShort(56, 0x8000.toShort()) // blocked/high wall
        bytes[58] = 7           // door index
        bytes[59] = -2          // signed door offset
        bytes[60] = 0x83.toByte() // blend + animation frame 3
        bytes[61] = 9
        bytes[62] = 2
        bytes[63] = 4
        if (tileSize >= 14) {
            bytes[64] = 1
            bytes[65] = 2
        }
        return bytes
    }

    @Test fun decodesLegacyTwelveByteTiles() {
        val tile = Mir2MapDecoder.decode(fixture(12))[0, 0]
        assertEquals(1, tile.background + 1)
        assertEquals(-1, tile.middle)
        assertFalse(tile.canStand)
        assertTrue(tile.highWall)
        assertTrue(tile.blend)
        assertTrue(tile.hasAnimation)
        assertEquals(3, tile.animationFrame)
        assertEquals(-2, tile.doorOffset)
        assertEquals(0, tile.backgroundFileIndex)
    }

    @Test fun decodesExtendedFourteenByteTiles() {
        val tile = Mir2MapDecoder.decode(fixture(14))[0, 0]
        assertEquals(2, tile.backgroundFileIndex)
        assertEquals(3, tile.middleFileIndex)
        assertEquals(2, tile.objectFileIndex)
        assertEquals(4, tile.light)
    }

    @Test(expected = java.io.IOException::class)
    fun rejectsTruncatedHeader() {
        Mir2MapDecoder.decode(ByteArray(20))
    }
}
