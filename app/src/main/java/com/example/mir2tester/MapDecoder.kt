package com.example.mir2tester

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reader for the classic Wemade/Legend of Mir 2 map layout used by legacy clients.
 *
 * Header: 52 bytes; width and height are little-endian signed 16-bit values
 * at offsets 0 and 2. The classic cell stream starts at byte 52 and stores
 * 12 bytes per cell. Cells are serialized column-first (x outer, y inner).
 *
 * This class intentionally exposes raw tile references. Resolving those
 * references to WIL libraries is a separate step and must be validated against
 * the exact 10th-anniversary resource set before rendering.
 */
class MapDecoder(
    private val resolver: ContentResolver,
    private val mapFile: DocumentFile
) {
    data class Cell(
        val x: Int,
        val y: Int,
        val backImage: Int,
        val middleImage: Int,
        val frontImage: Int,
        val doorIndex: Int,
        val doorOffset: Int,
        val frontAnimationFrame: Int,
        val frontAnimationTick: Int,
        val frontIndex: Int,
        val light: Int
    )

    data class MapData(
        val width: Int,
        val height: Int,
        val cells: List<Cell>,
        val sourceName: String,
        val format: String = "Classic 12-byte cells"
    ) {
        fun cellAt(x: Int, y: Int): Cell? =
            if (x in 0 until width && y in 0 until height) cells[x * height + y] else null
    }

    fun load(maxBytes: Int = 64 * 1024 * 1024): MapData {
        require(mapFile.exists() && mapFile.isFile) { "地图文件不存在：${mapFile.name}" }
        val declared = mapFile.length()
        require(declared <= maxBytes) { "地图文件过大：$declared 字节" }

        val bytes = resolver.openInputStream(mapFile.uri).use { input ->
            requireNotNull(input) { "无法打开地图文件" }
            val out = java.io.ByteArrayOutputStream(
                if (declared in 1..Int.MAX_VALUE.toLong()) declared.toInt() else 8192
            )
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(out.size().toLong() + n <= maxBytes) { "地图读取超过大小限制" }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }

        require(bytes.size >= 52) { "MAP 文件不足 52 字节，无法读取经典地图头" }
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val width = header.getShort(0).toInt() and 0xffff
        val height = header.getShort(2).toInt() and 0xffff
        require(width in 1..1024 && height in 1..1024) {
            "地图尺寸异常：${width}x$height"
        }

        val cellCount = width.toLong() * height.toLong()
        val expectedEnd = 52L + cellCount * 12L
        require(expectedEnd <= bytes.size.toLong()) {
            "MAP 数据长度不足：尺寸 ${width}x$height 需要至少 $expectedEnd 字节，实际 ${bytes.size}"
        }

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val cells = ArrayList<Cell>(cellCount.toInt())
        var offset = 52
        for (x in 0 until width) {
            for (y in 0 until height) {
                val back = buffer.getShort(offset).toInt(); offset += 2
                val middle = buffer.getShort(offset).toInt(); offset += 2
                val front = buffer.getShort(offset).toInt(); offset += 2
                val doorIndex = buffer.get(offset++).toInt() and 0x7f
                val doorOffset = buffer.get(offset++).toInt() and 0xff
                val animFrame = buffer.get(offset++).toInt() and 0xff
                val animTick = buffer.get(offset++).toInt() and 0xff
                val frontIndex = (buffer.get(offset++).toInt() and 0xff) + 2
                val light = buffer.get(offset++).toInt() and 0xff
                cells.add(
                    Cell(x, y, back, middle, front, doorIndex, doorOffset,
                        animFrame, animTick, frontIndex, light)
                )
            }
        }

        return MapData(width, height, cells, mapFile.name ?: "unknown.map")
    }
}
