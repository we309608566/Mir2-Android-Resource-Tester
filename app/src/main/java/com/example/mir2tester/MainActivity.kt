package com.example.mir2tester

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mir2", MODE_PRIVATE) }
    private lateinit var report: TextView
    private var root: DocumentFile? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
        }
        val title = TextView(this).apply {
            text = "Mir2 Android Resource Tester"
            textSize = 22f
        }
        val choose = Button(this).apply {
            text = "选择手机中的 mir2 素材目录"
            setOnClickListener { openFolderPicker() }
        }
        val scan = Button(this).apply {
            text = "重新扫描资源"
            setOnClickListener { scanResources() }
        }
        report = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
            text = "首次使用请授权选择 /storage/emulated/0/mir2/ 文件夹。\n应用不会静默读取整个手机存储。"
        }
        layout.addView(title)
        layout.addView(choose)
        layout.addView(scan)
        val scroll = ScrollView(this).apply { addView(report) }
        layout.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
        val saved = prefs.getString("tree_uri", null)
        if (saved != null) {
            try {
                root = DocumentFile.fromTreeUri(this, Uri.parse(saved))
                scanResources()
            } catch (_: Exception) { report.text = "目录授权失效，请重新选择素材目录。" }
        }
    }

    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        startActivityForResult(intent, 1001)
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1001 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            prefs.edit().putString("tree_uri", uri.toString()).apply()
            root = DocumentFile.fromTreeUri(this, uri)
            scanResources()
        }
    }

    private fun scanResources() {
        val dir = root
        if (dir == null || !dir.exists()) {
            report.text = "尚未选择有效目录，请先选择 mir2 文件夹。"
            return
        }
        val files = mutableListOf<DocumentFile>()
        fun walk(folder: DocumentFile, depth: Int) {
            if (depth > 5) return
            folder.listFiles().forEach { f ->
                if (f.isDirectory) walk(f, depth + 1) else files.add(f)
            }
        }
        try { walk(dir, 0) } catch (e: Exception) {
            report.text = "扫描失败：${e.message}"
            return
        }
        val byName = files.associateBy { it.name?.lowercase() ?: "" }
        val wix = files.filter { it.name?.endsWith(".wix", true) == true }
        val wil = files.filter { it.name?.endsWith(".wil", true) == true }
        val maps = files.filter { it.name?.endsWith(".map", true) == true }
        val wav = files.count { it.name?.endsWith(".wav", true) == true }
        val out = StringBuilder()
        out.append("扫描完成\n目录：${dir.name}\n文件总数：${files.size}\nWIX：${wix.size}  WIL：${wil.size}  MAP：${maps.size}  WAV：$wav\n\n")
        out.append("WIX 索引检查（最多30个）\n")
        wix.take(30).forEach { f ->
            val name = f.name ?: "?"
            val result = inspectWix(f, byName)
            out.append("$name：$result\n")
        }
        out.append("\nMAP 文件头检查（最多30个）\n")
        maps.take(30).forEach { f ->
            out.append("${f.name}：${inspectMap(f)}\n")
        }
        out.append("\n说明：当前版本只检查索引与地图文件结构，尚未解码 WIL 图像或绘制地图。")
        report.text = out.toString()
    }

    private fun readBytes(file: DocumentFile, max: Int = 2_000_000): ByteArray {
        contentResolver.openInputStream(file.uri).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input?.read(buf) ?: -1
                if (n <= 0) break
                if (out.size() + n > max) throw IllegalArgumentException("文件超过当前读取上限")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun inspectWix(file: DocumentFile, byName: Map<String, DocumentFile>): String {
        return try {
            val b = ByteBuffer.wrap(readBytes(file)).order(ByteOrder.LITTLE_ENDIAN)
            if (b.capacity() < 48) return "文件过短"
            val count = b.getInt(44)
            if (count < 0 || count > 2_000_000 || 48L + count.toLong() * 4L > b.capacity()) return "索引数量异常：$count"
            val wilName = (file.name ?: "").replace(Regex("(?i)\\.wix$"), ".wil").lowercase()
            val wil = byName[wilName]
            val offsets = IntArray(count) { b.getInt(48 + it * 4) }
            var ordered = true
            for (i in 1 until offsets.size) if (offsets[i] < offsets[i - 1]) ordered = false
            val wilSize = wil?.length()
            val inRange = wilSize == null || offsets.all { it >= 0 && it.toLong() < wilSize }
            "count=$count, WIL=${if (wil == null) "缺失" else "存在"}, offset递增=$ordered, 范围有效=$inRange"
        } catch (e: Exception) { "读取/解析失败：${e.message}" }
    }

    private fun inspectMap(file: DocumentFile): String {
        return try {
            val bytes = readBytes(file, 20_000_000)
            if (bytes.size < 52) return "文件小于52字节"
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val width = b.getShort(0).toInt() and 0xffff
            val height = b.getShort(2).toInt() and 0xffff
            val expected = 52L + width.toLong() * height.toLong() * 12L
            "尺寸=${width}x$height, 12字节/格假说=${expected == bytes.size.toLong()}, 文件=${bytes.size}B"
        } catch (e: Exception) { "读取/解析失败：${e.message}" }
    }
}
