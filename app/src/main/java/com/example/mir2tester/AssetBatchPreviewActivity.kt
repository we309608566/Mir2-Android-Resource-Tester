package com.example.mir2tester

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File

/** Eight-category batch preview harness. Filename classification is heuristic; opaque legacy names remain selectable. */
class AssetBatchPreviewActivity : Activity() {
    private data class Category(val title: String, val hint: String, val pattern: Regex)
    private data class Library(val wix: File, val wil: File)
    private val categories = listOf(
        Category("人物", "人物站立已验收；集中检查走、跑、攻击、施法、受击、死亡和方向帧。", Regex("(?i)(hum|human|player|chr|body|hair|人物|角色)")),
        Category("怪物", "怪物外观与动作帧；检查方向、帧序、透明边缘和偏移。", Regex("(?i)(mon|monster|mob|怪|兽)")),
        Category("NPC", "NPC 外观与动作帧；未命名库可从全部素材库手动选取。", Regex("(?i)(npc|people|村民|商人|守卫)")),
        Category("地图", "MAP 结构抽检：尺寸、图块数量及地面/中层/物件引用。完整地图画面仍需关联 WIL 地砖图集。", Regex("(?i)(map|地图)")),
        Category("地图物件与遮挡", "建筑、树木、石块等候选图集；前后遮挡关系需结合地图坐标核验。", Regex("(?i)(obj|smtil|tile|tree|house|building|物件|建筑|树木)")),
        Category("道具装备", "物品图标、装备外观和地面物品候选图集。", Regex("(?i)(item|goods|weapon|helm|armor|armour|物品|装备|道具)")),
        Category("技能与魔法特效", "技能、魔法、爆炸和光效候选帧；自动播放检查动画连续性。", Regex("(?i)(magic|effect|spell|skill|fire|ice|light|特效|魔法|技能)")),
        Category("UI 界面素材", "按钮、窗口、背包、状态栏等界面图集。", Regex("(?i)(prguse|interface|ui|button|window|icon|界面|按钮|窗口)"))
    )
    private val handler = Handler(Looper.getMainLooper())
    private var libraries: List<Library> = emptyList()
    private var maps: List<File> = emptyList()
    private var currentCategory = 0
    private var currentLibrary: Library? = null
    private var currentLibraryIndex = 0
    private var imageIndex = 0
    private var imageCount = 0
    private var playing = false
    private var reader: Mir2WixWilReader? = null
    private lateinit var categorySpinner: Spinner
    private lateinit var librarySpinner: Spinner
    private lateinit var image: ImageView
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var playButton: Button
    private val tick = object : Runnable {
        override fun run() {
            if (!playing) return
            if (currentCategory == 3) {
                playing = false
                playButton.text = "批量播放"
                status.text = "MAP 类按文件逐个切换检查结构；请使用下方 MAP 列表选择。"
            } else if (imageCount > 0 && imageIndex >= imageCount) {
                val candidates = categoryLibraries()
                if (candidates.isNotEmpty()) {
                    currentLibraryIndex = (currentLibraryIndex + 1) % candidates.size
                    loadLibrary(candidates[currentLibraryIndex], keepPlaying = true)
                    imageIndex = 0
                }
            } else {
                showImage(imageIndex)
                imageIndex++
            }
            if (playing) handler.postDelayed(this, 450L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        buildLayout()
        scanLocalResources()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildLayout() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(Color.rgb(25, 22, 17))
        }
        page.addView(TextView(this).apply {
            text = "传奇资源 · 八类批量预览"; textSize = 21f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(245, 213, 157))
        }, LinearLayout.LayoutParams(-1, dp(38)))
        categorySpinner = Spinner(this)
        page.addView(categorySpinner, LinearLayout.LayoutParams(-1, dp(44)))
        detail = TextView(this).apply {
            textSize = 12f; setTextColor(Color.rgb(215, 198, 165)); setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        page.addView(detail, LinearLayout.LayoutParams(-1, dp(46)))
        librarySpinner = Spinner(this)
        page.addView(librarySpinner, LinearLayout.LayoutParams(-1, dp(42)))
        status = TextView(this).apply { textSize = 12f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER_VERTICAL }
        page.addView(status, LinearLayout.LayoutParams(-1, dp(34)))
        image = ImageView(this).apply {
            setBackgroundColor(Color.rgb(12, 12, 12)); scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true
        }
        page.addView(image, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, dp(4), 0, dp(4)) })
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(this).apply { text = "上一张"; setOnClickListener { stopPlay(); showImage((imageIndex - 1).coerceAtLeast(0)) } })
        playButton = Button(this).apply { text = "批量播放"; setOnClickListener { togglePlay() } }
        controls.addView(playButton)
        controls.addView(Button(this).apply { text = "下一张"; setOnClickListener { stopPlay(); showImage((imageIndex + 1).coerceAtMost((imageCount - 1).coerceAtLeast(0))) } })
        page.addView(controls, LinearLayout.LayoutParams(-1, dp(48)))
        val bottom = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        bottom.addView(Button(this).apply { text = "重新扫描"; setOnClickListener { scanLocalResources() } })
        bottom.addView(Button(this).apply { text = "返回"; setOnClickListener { finish() } })
        page.addView(bottom, LinearLayout.LayoutParams(-1, dp(46)))
        setContentView(page)

        categorySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, categories.map { it.title })
        categorySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (currentCategory != position || currentLibrary == null) {
                    currentCategory = position
                    detail.text = categories[position].hint
                    refreshCategory()
                }
            }
        }
        librarySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (currentCategory == 3) {
                    if (position in maps.indices) showMapSummary(maps[position])
                } else {
                    val candidates = categoryLibraries()
                    if (position in candidates.indices) loadLibrary(candidates[position])
                }
            }
        }
    }

    private fun scanLocalResources() {
        stopPlay()
        val root = File("/storage/emulated/0/mir2")
        if (!root.isDirectory) {
            status.text = "找不到 /storage/emulated/0/mir2；请先授予管理所有文件权限并放入十周年客户端资源。"
            return
        }
        val all = root.walkTopDown().maxDepth(8).filter { it.isFile }.toList()
        val wixFiles = all.filter { it.extension.equals("wix", true) }
        val wilFiles = all.filter { it.extension.equals("wil", true) }
        libraries = wixFiles.mapNotNull { wix ->
            val wil = wilFiles.firstOrNull { it.name.equals(wix.nameWithoutExtension + ".wil", true) }
            if (wil != null) Library(wix, wil) else null
        }.sortedBy { it.wil.name.lowercase() }
        maps = all.filter { it.extension.equals("map", true) }.sortedBy { it.name.lowercase() }
        status.text = "扫描完成：WIL/WIX 配对库 ${libraries.size} 组，MAP ${maps.size} 个。素材只从手机本地读取。"
        refreshCategory()
    }

    private fun categoryLibraries(): List<Library> {
        val pattern = categories[currentCategory].pattern
        val matched = libraries.filter { pattern.containsMatchIn(it.wil.name) || pattern.containsMatchIn(it.wix.name) }
        return if (matched.isNotEmpty()) matched else libraries
    }

    private fun refreshCategory() {
        stopPlay()
        detail.text = categories[currentCategory].hint
        if (currentCategory == 3) {
            showMapSummary()
            librarySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
                if (maps.isEmpty()) listOf("未找到 MAP 文件") else maps.map { it.name })
            return
        }
        val candidates = categoryLibraries()
        librarySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            if (candidates.isEmpty()) listOf("没有找到可配对的 WIL/WIX 库") else candidates.map { it.wil.name + "  (" + it.wix.name + ")" })
        if (candidates.isEmpty()) {
            currentLibrary = null; reader = null; image.setImageDrawable(null); imageIndex = 0; imageCount = 0
            status.text = "本类别没有可预览图集。请确认本地目录完整。"
        } else loadLibrary(candidates.first())
    }

    private fun loadLibrary(lib: Library, keepPlaying: Boolean = false) {
        if (!keepPlaying) stopPlay()
        try {
            currentLibraryIndex = categoryLibraries().indexOf(lib).coerceAtLeast(0)
            val decoded = Mir2WixWilReader.open(lib.wix.readBytes(), lib.wil, Mir2Palette.rgba())
            currentLibrary = lib; reader = decoded; imageCount = decoded.imageCount(); imageIndex = 0
            val matched = categories[currentCategory].pattern.containsMatchIn(lib.wil.name)
            status.text = "${if (matched) "文件名匹配候选" else "通用候选库"}：${lib.wil.name}；共 ${imageCount} 帧/图片。"
            showImage(0)
        } catch (e: Exception) {
            currentLibrary = lib; reader = null; imageCount = 0; imageIndex = 0; image.setImageDrawable(null)
            status.text = "加载失败：${lib.wil.name} · ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun showImage(index: Int) {
        val decoder = reader ?: return
        if (imageCount <= 0) { status.text = "该图集没有可用图片索引。"; return }
        val safe = index.coerceIn(0, imageCount - 1)
        try {
            val info = decoder.imageInfo(safe)
            val bitmap = decoder.decode(safe)
            imageIndex = safe
            if (bitmap == null || info == null) {
                image.setImageDrawable(null); status.text = "索引 $safe：空帧/占位帧（已跳过显示）"
            } else {
                image.setImageBitmap(bitmap)
                status.text = "${currentLibrary?.wil?.name}  |  索引 $safe / ${imageCount - 1}  |  ${info.width}×${info.height}  |  偏移 ${info.px},${info.py}  |  ${info.bits} bit"
            }
        } catch (e: Exception) {
            image.setImageDrawable(null)
            status.text = "解码异常：${currentLibrary?.wil?.name} #$safe · ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun showMapSummary(selected: File? = maps.firstOrNull()) {
        if (selected == null) {
            image.setImageDrawable(null); status.text = "没有找到 MAP 文件。地图画面还需关联对应 WIL 地砖图集。"; return
        }
        val map = selected
        try {
            val data = Mir2MapDecoder.decode(map)
            val sample = data.tiles[0][0]
            image.setImageDrawable(null)
            status.text = "MAP：${map.name} · ${data.width}×${data.height} · 图块 ${data.width.toLong() * data.height} · 首格引用：地面 ${sample.background} / 中层 ${sample.middle} / 物件 ${sample.objectImage} · ${map.length()} bytes。当前为结构抽检，非地图画面渲染。"
        } catch (e: Exception) {
            image.setImageDrawable(null); status.text = "MAP 解析失败：${map.name} · ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun togglePlay() {
        if (playing) stopPlay() else {
            if (reader == null || imageCount <= 0) return
            playing = true; playButton.text = "暂停播放"; imageIndex = 0; handler.post(tick)
        }
    }

    private fun stopPlay() {
        playing = false
        if (::playButton.isInitialized) playButton.text = "批量播放"
        handler.removeCallbacks(tick)
    }

    override fun onDestroy() { stopPlay(); super.onDestroy() }
}
