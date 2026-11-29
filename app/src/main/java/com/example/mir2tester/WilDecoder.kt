package com.example.mir2tester

import android.graphics.Bitmap
import android.graphics.Color
import androidx.documentfile.provider.DocumentFile
import android.content.ContentResolver
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decoder for the classic 8-bit indexed WeMade WIL + WIX library layout.
 * WIX: 44-byte title, 4-byte count, then count little-endian offsets.
 * WIL: 40-byte title, count, palette color count, palette byte length,
 * palette bytes, then image records at WIX offsets.
 */
class WilDecoder(
    private val resolver: ContentResolver,
    private val wixFile: DocumentFile,
    private val wilFile: DocumentFile
) {
    data class ImageInfo(
        val index: Int,
        val width: Int,
        val height: Int,
        val offsetX: Int,
        val offsetY: Int,
        val dataOffset: Int
    )

    data class LibraryInfo(
        val title: String,
        val count: Int,
        val colorCount: Int,
        val paletteSize: Int,
        val images: List<ImageInfo>
    )

    private var wilBytes: ByteArray? = null
    private var palette: ByteArray? = null
    var info: LibraryInfo? = null
        private set

    fun load(maxBytes: Int = 128 * 1024 * 1024): LibraryInfo {
        val wix = readAll(wixFile, 32 * 1024 * 1024)
        val wil = readAll(wilFile, maxBytes)
        if (wix.size < 48) throw IllegalArgumentException("WIX 文件不足 48 字节")
        if (wil.size < 56) throw IllegalArgumentException("WIL 文件不足 56 字节")

        val ix = ByteBuffer.wrap(wix).order(ByteOrder.LITTLE_ENDIAN)
        val title = readTitle(wix, 44)
        val count = ix.getInt(44)
        if (count < 0 || count > 2_000_000) throw IllegalArgumentException("WIX 图片数量异常：$count")
        if (48L + count.toLong() * 4L > wix.size) throw IllegalArgumentException("WIX 偏移表长度不足")

        val wb = ByteBuffer.wrap(wil).order(ByteOrder.LITTLE_ENDIAN)
        val wilCount = wb.getInt(44)
        val colorCount = wb.getInt(48)
        val paletteSize = wb.getInt(52)
        if (wilCount != count) throw IllegalArgumentException("WIX/WIL 图片数量不一致：$count / $wilCount")
        if (colorCount <= 0 || colorCount > 256) throw IllegalArgumentException("暂不支持的调色板颜色数：$colorCount")
        if (paletteSize <= 0 || paletteSize > 4096 || 56L + paletteSize > wil.size) {
            throw IllegalArgumentException("WIL 调色板长度异常：$paletteSize")
        }

        val pal = wil.copyOfRange(56, 56 + paletteSize)
        val images = ArrayList<ImageInfo>(count)
        for (i in 0 until count) {
            val pos = ix.getInt(48 + i * 4)
            if (pos < 0 || pos.toLong() + 8L > wil.size) {
                throw IllegalArgumentException("第 $i 张图片偏移越界：$pos")
            }
            val width = wb.getShort(pos).toInt() and 0xffff
            val height = wb.getShort(pos + 2).toInt() and 0xffff
            val px = wb.getShort(pos + 4).toInt()
            val py = wb.getShort(pos + 6).toInt()
            if (width == 0 || height == 0 || width > 4096 || height > 4096) {
                throw IllegalArgumentException("第 $i 张图片尺寸异常：${width}x$height")
            }
            val pixelBytes = width.toLong() * height.toLong()
            val dataOffset = pos + 8
            if (dataOffset.toLong() + pixelBytes > wil.size) {
                throw IllegalArgumentException("第 $i 张图片像素数据越界")
            }
            images.add(ImageInfo(i, width, height, px, py, dataOffset))
        }
        wilBytes = wil
        palette = pal
        info = LibraryInfo(title, count, colorCount, paletteSize, images)
        return info!!
    }

    fun decode(index: Int): Bitmap {
        val library = info ?: throw IllegalStateException("请先加载 WIL/WIX")
        val bytes = wilBytes ?: throw IllegalStateException("WIL 尚未读取")
        val pal = palette ?: throw IllegalStateException("调色板尚未读取")
        val image = library.images.getOrNull(index) ?: throw IndexOutOfBoundsException("图片编号：$index")
        val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(image.width * image.height)
        val paletteEntries = pal.size / 4
        for (y in 0 until image.height) {
            // Classic indexed WIL data is stored in BMP-style bottom-up row order.
            val sourceY = image.height - 1 - y
            for (x in 0 until image.width) {
                val value = bytes[image.dataOffset + sourceY * image.width + x].toInt() and 0xff
                val p = value * 4
                val color = if (value < paletteEntries && p + 2 < pal.size) {
                    val blue = pal[p].toInt() and 0xff
                    val green = pal[p + 1].toInt() and 0xff
                    val red = pal[p + 2].toInt() and 0xff
                    Color.rgb(red, green, blue)
                } else {
                    Color.TRANSPARENT
                }
                pixels[y * image.width + x] = color
            }
        }
        bitmap.setPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        return bitmap
    }

    private fun readAll(file: DocumentFile, maxBytes: Int): ByteArray {
        if (!file.exists() || !file.isFile) throw IllegalArgumentException("文件不存在：${file.name}")
        val declared = file.length()
        if (declared > maxBytes) throw IllegalArgumentException("文件过大：${file.name}（${declared} 字节）")
        resolver.openInputStream(file.uri).use { input ->
            val output = java.io.ByteArrayOutputStream(if (declared in 1..Int.MAX_VALUE.toLong()) declared.toInt() else 8192)
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input?.read(buffer) ?: -1
                if (n < 0) break
                if (output.size().toLong() + n > maxBytes) throw IllegalArgumentException("读取超过大小限制：${file.name}")
                output.write(buffer, 0, n)
            }
            return output.toByteArray()
        }
    }

    private fun readTitle(bytes: ByteArray, length: Int): String {
        val end = (0 until minOf(length, bytes.size)).firstOrNull { bytes[it].toInt() == 0 } ?: length
        return String(bytes, 0, end, Charsets.UTF_8)
    }
}
