package com.example.mir2tester

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Native parser for the jootm2/Legend client MAP format.
 *
 * Layout is intentionally kept compatible with frontend/map/Maps.mjs:
 * 52-byte header, little-endian width/height, then X-major tile records.
 * The legacy record is 12 bytes; newer records may append two file-index
 * bytes (14 bytes total) and optional reserved bytes.
 */
data class Mir2MapTile(
    val background: Int,
    val middle: Int,
    val objectImage: Int,
    val doorIndex: Int,
    val doorOffset: Int,
    val animation: Int,
    val animationTick: Int,
    val objectFileIndex: Int,
    val light: Int,
    val backgroundFileIndex: Int,
    val middleFileIndex: Int,
    val canStand: Boolean,
    val highWall: Boolean,
    val hasAnimation: Boolean,
    val animationFrame: Int,
    val blend: Boolean
)

data class Mir2Map(
    val width: Int,
    val height: Int,
    /** X-major to match the original HTML5 client: tiles[x][y]. */
    val tiles: Array<Array<Mir2MapTile>>
) {
    operator fun get(x: Int, y: Int): Mir2MapTile = tiles[x][y]
}

object Mir2MapDecoder {
    private const val HEADER_SIZE = 52
    private const val BASE_TILE_SIZE = 12
    private const val EXTENDED_TILE_SIZE = 14

    @Throws(IOException::class)
    fun decode(file: File): Mir2Map = decode(file.readBytes())

    @Throws(IOException::class)
    fun decode(bytes: ByteArray): Mir2Map {
        if (bytes.size < HEADER_SIZE) {
            throw IOException("MAP header truncated: ${bytes.size} bytes")
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val width = buffer.getShort(0).toInt() and 0xffff
        val height = buffer.getShort(2).toInt() and 0xffff
        if (width == 0 || height == 0) {
            throw IOException("Invalid MAP dimensions: ${width}x${height}")
        }

        val cellCount = width.toLong() * height.toLong()
        val payloadSize = bytes.size - HEADER_SIZE
        if (payloadSize.toLong() % cellCount != 0L) {
            throw IOException("MAP payload is not divisible by tile count")
        }
        val tileSize = (payloadSize.toLong() / cellCount).toInt()
        if (tileSize < BASE_TILE_SIZE) {
            throw IOException("Unsupported MAP tile size: $tileSize")
        }

        val tiles = Array(width) { arrayOfNulls<Mir2MapTile>(height) }
        var offset = HEADER_SIZE
        for (x in 0 until width) {
            for (y in 0 until height) {
                val rawBackground = buffer.getShort(offset).toInt() and 0xffff
                val rawMiddle = buffer.getShort(offset + 2).toInt() and 0xffff
                val rawObject = buffer.getShort(offset + 4).toInt() and 0xffff
                val doorIndex = buffer.get(offset + 6).toInt()
                val doorOffset = buffer.get(offset + 7).toInt()
                val animation = buffer.get(offset + 8).toInt() and 0xff
                val animationTick = buffer.get(offset + 9).toInt()
                val objectFileIndex = buffer.get(offset + 10).toInt()
                val light = buffer.get(offset + 11).toInt()
                val backgroundFileIndex = if (tileSize >= EXTENDED_TILE_SIZE) {
                    buffer.get(offset + 12).toInt()
                } else 0
                val middleFileIndex = if (tileSize >= EXTENDED_TILE_SIZE) {
                    buffer.get(offset + 13).toInt()
                } else 0

                fun imageIndex(raw: Int): Int {
                    val index = raw and 0x7fff
                    return if (index > 0) index - 1 else -1
                }

                tiles[x][y] = Mir2MapTile(
                    background = imageIndex(rawBackground),
                    middle = imageIndex(rawMiddle),
                    objectImage = imageIndex(rawObject),
                    doorIndex = doorIndex,
                    doorOffset = doorOffset,
                    animation = animation,
                    animationTick = animationTick,
                    objectFileIndex = objectFileIndex,
                    light = light,
                    backgroundFileIndex = if (backgroundFileIndex != 0) backgroundFileIndex + 1 else 0,
                    middleFileIndex = if (middleFileIndex != 0) middleFileIndex + 1 else 0,
                    canStand = (rawBackground and 0x8000) == 0 &&
                        (rawMiddle and 0x8000) == 0 && (rawObject and 0x8000) == 0,
                    highWall = (rawObject and 0x8000) != 0,
                    hasAnimation = (animation and 0x7f) > 0,
                    animationFrame = animation and 0x7f,
                    blend = (animation and 0x80) != 0
                )
                offset += tileSize
            }
        }

        @Suppress("UNCHECKED_CAST")
        return Mir2Map(width, height, Array(width) { x ->
            Array(height) { y -> tiles[x][y]!! }
        })
    }
}
