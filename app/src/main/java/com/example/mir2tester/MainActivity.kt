package com.example.mir2tester

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.content.pm.PackageManager
import java.io.File
import android.os.Bundle
import android.view.MotionEvent
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.View
import androidx.documentfile.provider.DocumentFile

class MainActivity : Activity() {
    private var root: DocumentFile? = null
    private var scannedFiles: List<DocumentFile> = emptyList()
    private var resourceSummary = "尚未选择资源目录"
    private var resourceReady = false
    private lateinit var gameView: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        gameView = GameView()
        setContentView(gameView)
        root = DocumentFile.fromFile(File("/storage/emulated/0/mir2"))
        ensureStorageAccess()
    }

    /** Fixed project contract: request all-files access before touching /storage/emulated/0/mir2. */
    private fun ensureStorageAccess() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            if (Environment.isExternalStorageManager()) {
                scanResources()
            } else {
                try {
                    startActivityForResult(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + packageName)), 1002)
                } catch (_: Exception) {
                    startActivityForResult(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), 1002)
                }
            }
        } else {
            val granted = checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            if (granted) scanResources()
            else requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1003)
        }
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1002 || requestCode == 1003) {
            if (android.os.Build.VERSION.SDK_INT < 30 ||
                (Environment.isExternalStorageManager())) {
                root = DocumentFile.fromFile(File("/storage/emulated/0/mir2"))
                scanResources()
            } else {
                showNotice("需要文件管理权限", "请允许管理所有文件，素材目录固定为 /storage/emulated/0/mir2/")
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1003) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) scanResources()
            else showNotice("需要存储权限", "必须允许读取本地 mir2 素材目录。")
        }
    }

    private fun scanResources() {
        val dir = root
        if (dir == null || !dir.exists()) {
            resourceReady = false
            resourceSummary = "目录不可用，请重新选择资源目录。"
            gameView.invalidate()
            return
        }
        val all = mutableListOf<DocumentFile>()
        fun walk(folder: DocumentFile, depth: Int) {
            if (depth > 6) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) walk(file, depth + 1) else all.add(file)
            }
        }
        try {
            walk(dir, 0)
            scannedFiles = all
            val wix = all.count { it.name?.endsWith(".wix", true) == true }
            val wil = all.count { it.name?.endsWith(".wil", true) == true }
            val maps = all.count { it.name?.endsWith(".map", true) == true }
            val wav = all.count { it.name?.endsWith(".wav", true) == true }
            resourceReady = all.isNotEmpty()
            resourceSummary = "扫描完成：共 ${all.size} 个文件\nWIX $wix  /  WIL $wil  /  MAP $maps  /  WAV $wav\n当前仅完成目录扫描，素材解码与联网更新将在后续阶段接入。"
        } catch (e: Exception) {
            resourceReady = false
            resourceSummary = "扫描失败：${e.message ?: "无法读取目录"}"
        }
        gameView.invalidate()
    }


    private fun openWilBrowser() {
        val wixFiles = scannedFiles.filter { it.name?.endsWith(".wix", true) == true }
        if (wixFiles.isEmpty()) {
            showNotice("没有找到索引文件", "请先选择 mir2 资源目录并重新扫描，确认目录内存在 .WIX 文件。")
            return
        }
        val labels = wixFiles.map { wix ->
            val wilName = (wix.name ?: "").replace(Regex("(?i)\\.wix$"), ".wil")
            "${wix.name}  →  $wilName"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("选择 WIX / WIL 素材库")
            .setItems(labels) { _, which ->
                val wix = wixFiles[which]
                val wilName = (wix.name ?: "").replace(Regex("(?i)\\.wix$"), ".wil")
                val wil = scannedFiles.firstOrNull { it.name.equals(wilName, true) }
                if (wil == null) {
                    showNotice("缺少配套 WIL 文件", "没有找到 $wilName。请检查素材是否完整。")
                } else {
                    showWilPage(wix, wil, 0)
                }
            }.show()
    }

    private fun showWilPage(wix: DocumentFile, wil: DocumentFile, page: Int) {
        try {
            val decoder = WilDecoder(contentResolver, wix, wil)
            val info = decoder.load()
            val pageSize = 24
            val start = page * pageSize
            val end = minOf(start + pageSize, info.count)
            val rootLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(12, 8, 12, 8)
            }
            rootLayout.addView(TextView(this).apply {
                text = "${info.title}\\n图片总数：${info.count}  调色板：${info.colorCount} 色 / ${info.paletteSize} 字节\\n当前：${start + 1} - $end"
                textSize = 12f
                setTextColor(android.graphics.Color.WHITE)
            })
            val grid = GridLayout(this).apply { columnCount = 4 }
            for (index in start until end) {
                val bitmap = decoder.decode(index)
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER
                    setPadding(3, 4, 3, 4)
                    setBackgroundColor(android.graphics.Color.rgb(48, 40, 31))
                }
                val image = ImageView(this).apply {
                    setImageBitmap(bitmap)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                item.addView(image, LinearLayout.LayoutParams(dp(72), dp(68)))
                item.addView(TextView(this).apply {
                    text = "#$index  ${bitmap.width}×${bitmap.height}"
                    textSize = 9f
                    setTextColor(android.graphics.Color.LTGRAY)
                    gravity = android.view.Gravity.CENTER
                })
                val params = GridLayout.LayoutParams().apply {
                    width = dp(82)
                    height = dp(94)
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                grid.addView(item, params)
            }
            val scroll = ScrollView(this).apply { addView(grid) }
            rootLayout.addView(scroll, LinearLayout.LayoutParams(-1, dp(300)))
            val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            nav.addView(android.widget.Button(this).apply {
                text = "上一页"
                isEnabled = page > 0
                setOnClickListener { showWilPage(wix, wil, page - 1) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            nav.addView(android.widget.Button(this).apply {
                text = "下一页"
                isEnabled = end < info.count
                setOnClickListener { showWilPage(wix, wil, page + 1) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            rootLayout.addView(nav)
            AlertDialog.Builder(this)
                .setTitle("${wix.name} / ${wil.name}")
                .setView(rootLayout)
                .setPositiveButton("关闭", null)
                .show()
        } catch (e: Exception) {
            showNotice("WIL 解码失败", "${e.javaClass.simpleName}: ${e.message}\\n\\n请确认手机里的 WIL 是完整的原始素材文件，而不是 Git LFS 指针。")
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun showNotice(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton("知道了", null).show()
    }

    private fun handleAction(action: String) {
        when (action) {
            "choose" -> ensureStorageAccess()
            "scan" -> scanResources()
            "browse" -> openWilBrowser()
            "batchPreview" -> startActivity(Intent(this, AssetBatchPreviewActivity::class.java))
            "continue" -> {
                if (!resourceReady) {
                    showNotice("资源尚未确认", "当前目录没有扫描到文件，或尚未授权目录。可以先进入界面预览；真实素材加载需要后续完成资源校验与解码。")
                }
                gameView.screen = Screen.HOME
                gameView.invalidate()
            }
            "home" -> { gameView.screen = Screen.HOME; gameView.invalidate() }
            "single", "multiplayer" -> {
                gameView.screen = if (action == "single") Screen.CREATE else Screen.ROOM
                gameView.invalidate()
            }
            "roomCreate" -> {
                gameView.screen = Screen.CREATE
                gameView.invalidate()
            }
            "roomRefresh" -> showNotice("房间列表", "联机房间发现功能尚未接入。当前页面用于确认经典建房界面布局。")
            "warrior", "wizard", "taoist" -> {
                gameView.selectedClass = when (action) {
                    "warrior" -> "战士"
                    "wizard" -> "法师"
                    else -> "道士"
                }
                gameView.invalidate()
            }
            "enterGame" -> {
                if (android.os.Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
                    ensureStorageAccess()
                } else {
                    val fixedRoot = File("/storage/emulated/0/mir2")
                    if (!fixedRoot.isDirectory) showNotice("素材目录不存在", "请将十周年客户端素材放入 /storage/emulated/0/mir2/")
                    else startActivity(Intent(this, Mir2GameActivity::class.java))
                }
            }
            "save", "load" -> showNotice(if (action == "save") "存档" else "读档", "当前版本只预留入口，尚未写入或读取真实角色存档。")
            "back" -> {
                gameView.screen = when (gameView.screen) {
                    Screen.ROOM, Screen.CREATE -> Screen.MODE
                    Screen.MODE -> Screen.HOME
                    Screen.PANEL -> Screen.GAME
                    else -> Screen.HOME
                }
                gameView.invalidate()
            }
            "panel" -> { gameView.panelTitle = "人物"; gameView.screen = Screen.PANEL; gameView.invalidate() }
            "attributes", "skills", "bag", "shop", "map", "quest", "settings", "equipment" -> {
                gameView.panelTitle = when (action) {
                    "attributes" -> "人物属性"
                    "skills" -> "技能"
                    "bag" -> "背包"
                    "shop" -> "商城"
                    "map" -> "地图"
                    "quest" -> "任务"
                    "settings" -> "设置"
                    else -> "装备"
                }
                gameView.screen = Screen.PANEL
                gameView.invalidate()
            }
        }
    }

    private enum class Screen { RESOURCE, HOME, MODE, ROOM, CREATE, GAME, PANEL }

    private inner class GameView : View(this@MainActivity) {
        var screen = Screen.RESOURCE
        var selectedClass = "战士"
        var panelTitle = "人物"
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val hits = mutableListOf<Pair<RectF, String>>()
        private var sx = 1f
        private var sy = 1f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            sx = width / 960f
            sy = height / 540f
            canvas.save()
            canvas.scale(sx, sy)
            hits.clear()
            when (screen) {
                Screen.RESOURCE -> drawResource(canvas)
                Screen.HOME -> drawHome(canvas)
                Screen.MODE -> drawMode(canvas)
                Screen.ROOM -> drawRoom(canvas)
                Screen.CREATE -> drawCreate(canvas)
                Screen.GAME -> drawGame(canvas)
                Screen.PANEL -> drawPanel(canvas)
            }
            canvas.restore()
        }

        private fun fill(c: Canvas, color: Int) {
            paint.color = color
            paint.style = Paint.Style.FILL
            c.drawRect(0f, 0f, 960f, 540f, paint)
        }

        private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, border: Int = 0xFFB58A45.toInt()) {
            paint.color = color
            paint.style = Paint.Style.FILL
            c.drawRoundRect(x, y, x + w, y + h, 5f, 5f, paint)
            paint.color = border
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            c.drawRoundRect(x, y, x + w, y + h, 5f, 5f, paint)
            paint.style = Paint.Style.FILL
        }

        private fun label(c: Canvas, value: String, x: Float, y: Float, size: Float = 18f, color: Int = 0xFFE8D5A9.toInt(), center: Boolean = false) {
            paint.color = color
            paint.textSize = size
            paint.typeface = Typeface.create("serif", Typeface.BOLD)
            paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
            c.drawText(value, x, y, paint)
            paint.textAlign = Paint.Align.LEFT
        }

        private fun button(c: Canvas, title: String, x: Float, y: Float, w: Float, h: Float, action: String) {
            box(c, x, y, w, h, 0xFF393026.toInt(), 0xFFB58A45.toInt())
            label(c, title, x + w / 2f, y + h / 2f + 7f, 17f, 0xFFFFE7B0.toInt(), true)
            hits.add(Pair(RectF(x, y, x + w, y + h), action))
        }

        private fun frame(c: Canvas, title: String, subtitle: String = "LEGEND OF MIR") {
            fill(c, 0xFF17140F.toInt())
            box(c, 8f, 8f, 944f, 524f, 0xFF292219.toInt(), 0xFF9B773F.toInt())
            label(c, title, 480f, 48f, 28f, 0xFFF2D49A.toInt(), true)
            label(c, subtitle, 480f, 70f, 11f, 0xFFB69A6B.toInt(), true)
        }

        private fun drawResource(c: Canvas) {
            frame(c, "传奇客户端 · 资源检查", "CLASSIC PC LAYOUT / ANDROID LANDSCAPE")
            box(c, 170f, 115f, 620f, 300f, 0xFF211C16.toInt())
            label(c, "启动资源检查", 480f, 155f, 23f, 0xFFFFD98C.toInt(), true)
            label(c, "优先检查本地资源目录，再进行版本与文件完整性匹配。", 480f, 190f, 15f, center = true)
            val lines = resourceSummary.split("\n")
            lines.take(4).forEachIndexed { i, line -> label(c, line, 215f, 235f + i * 25f, 14f, 0xFFD8C7A5.toInt()) }
            button(c, "选择 mir2 素材目录", 215f, 340f, 190f, 42f, "choose")
            button(c, "重新扫描", 415f, 340f, 135f, 42f, "scan")
            button(c, "进入客户端预览", 560f, 340f, 205f, 42f, "continue")
            button(c, "浏览 WIL 图片素材", 385f, 390f, 190f, 38f, "browse")
            button(c, "八类素材批量预览", 385f, 435f, 190f, 38f, "batchPreview")
            label(c, "提示：批量预览读取手机本地素材；未匹配类别可手动选择通用图集。", 480f, 495f, 12f, 0xFFB7A78B.toInt(), true)
        }

        private fun drawHome(c: Canvas) {
            frame(c, "热血传奇", "CLASSIC MIR2 CLIENT")
            box(c, 80f, 100f, 800f, 340f, 0xFF201B15.toInt())
            label(c, "传奇世界 · 素材展示客户端", 480f, 165f, 27f, 0xFFFFD98C.toInt(), true)
            label(c, "经典 PC 横屏布局    /    当前为界面原型", 480f, 198f, 15f, center = true)
            button(c, "单机游戏", 260f, 245f, 180f, 48f, "single")
            button(c, "局域网联机", 520f, 245f, 180f, 48f, "multiplayer")
            button(c, "存档", 260f, 315f, 180f, 42f, "save")
            button(c, "读档", 520f, 315f, 180f, 42f, "load")
            button(c, "返回资源检查", 390f, 380f, 180f, 38f, "back")
        }

        private fun drawMode(c: Canvas) {
            frame(c, "游戏模式选择")
            box(c, 210f, 115f, 540f, 320f, 0xFF211C16.toInt())
            button(c, "单机模式 · 创建人物", 330f, 185f, 300f, 48f, "single")
            button(c, "局域网 · 房间列表", 330f, 255f, 300f, 48f, "multiplayer")
            button(c, "返回首页", 390f, 355f, 180f, 40f, "home")
        }

        private fun drawRoom(c: Canvas) {
            frame(c, "局域网房间")
            box(c, 100f, 100f, 760f, 340f, 0xFF211C16.toInt())
            label(c, "房间名称                 人数                 地图                 状态", 150f, 155f, 16f)
            for (i in 0..3) {
                box(c, 130f, 175f + i * 42f, 700f, 34f, 0xFF30291F.toInt(), 0xFF6F5938.toInt())
                label(c, "等待局域网房间广播……", 155f, 198f + i * 42f, 14f, 0xFFBBA987.toInt())
            }
            button(c, "刷新房间", 250f, 370f, 150f, 40f, "roomRefresh")
            button(c, "创建房间", 420f, 370f, 150f, 40f, "roomCreate")
            button(c, "返回", 590f, 370f, 110f, 40f, "back")
        }

        private fun drawCreate(c: Canvas) {
            frame(c, "创建人物")
            box(c, 100f, 100f, 760f, 340f, 0xFF211C16.toInt())
            box(c, 155f, 145f, 230f, 240f, 0xFF30291F.toInt())
            label(c, "人物形象预览", 270f, 180f, 17f, center = true)
            label(c, selectedClass, 270f, 290f, 28f, 0xFFFFD98C.toInt(), true)
            label(c, "角色素材待接入", 270f, 325f, 13f, 0xFFBBA987.toInt(), true)
            label(c, "选择职业", 500f, 165f, 18f)
            button(c, "战士", 460f, 190f, 105f, 42f, "warrior")
            button(c, "法师", 580f, 190f, 105f, 42f, "wizard")
            button(c, "道士", 700f, 190f, 105f, 42f, "taoist")
            label(c, "性别、发型和外观选项将在接入人物素材后呈现。", 470f, 285f, 13f, 0xFFBBA987.toInt())
            button(c, "进入场景预览", 535f, 330f, 190f, 44f, "enterGame")
            button(c, "返回", 330f, 390f, 120f, 36f, "back")
        }

        private fun drawGame(c: Canvas) {
            fill(c, 0xFF151910.toInt())
            // Scene viewport, deliberately marked as a placeholder until real MAP/WIL decoding is connected.
            box(c, 8f, 8f, 944f, 414f, 0xFF293021.toInt(), 0xFF9B773F.toInt())
            for (x in 20..940 step 48) {
                paint.color = 0x223F5035
                paint.strokeWidth = 1f
                c.drawLine(x.toFloat(), 20f, x.toFloat(), 410f, paint)
            }
            for (y in 20..410 step 40) {
                paint.color = 0x223F5035
                c.drawLine(18f, y.toFloat(), 940f, y.toFloat(), paint)
            }
            label(c, "游戏场景预览 · MAP / WIL 素材待接入", 480f, 205f, 22f, 0xFFD8C7A5.toInt(), true)
            label(c, "此区域后续由真实地图、地面、建筑、人物与动画素材绘制", 480f, 235f, 14f, 0xFFBBA987.toInt(), true)
            box(c, 8f, 430f, 944f, 102f, 0xFF211C16.toInt())
            box(c, 18f, 440f, 205f, 82f, 0xFF30291F.toInt())
            label(c, "人物头像 / 状态区", 120f, 472f, 14f, center = true)
            label(c, "生命与魔法显示占位", 120f, 498f, 11f, 0xFFBBA987.toInt(), true)
            box(c, 235f, 440f, 435f, 82f, 0xFF30291F.toInt())
            label(c, "快捷栏素材位置", 452f, 470f, 14f, center = true)
            for (i in 0..7) box(c, 255f + i * 49f, 480f, 42f, 32f, 0xFF493B29.toInt(), 0xFF8D7045.toInt())
            box(c, 682f, 440f, 260f, 82f, 0xFF30291F.toInt())
            label(c, "聊天窗口 / 小地图位置", 812f, 472f, 14f, center = true)
            label(c, "界面按钮只打开素材展示面板，不执行游戏逻辑", 812f, 498f, 10f, 0xFFBBA987.toInt(), true)
            button(c, "人物", 18f, 12f, 72f, 32f, "panel")
            button(c, "属性", 96f, 12f, 72f, 32f, "attributes")
            button(c, "技能", 174f, 12f, 72f, 32f, "skills")
            button(c, "背包", 252f, 12f, 72f, 32f, "bag")
            button(c, "装备", 330f, 12f, 72f, 32f, "equipment")
            button(c, "商城", 408f, 12f, 72f, 32f, "shop")
            button(c, "地图", 486f, 12f, 72f, 32f, "map")
            button(c, "任务", 564f, 12f, 72f, 32f, "quest")
            button(c, "设置", 642f, 12f, 72f, 32f, "settings")
            button(c, "首页", 870f, 12f, 72f, 32f, "home")
        }

        private fun drawPanel(c: Canvas) {
            frame(c, panelTitle)
            box(c, 175f, 90f, 610f, 360f, 0xFF211C16.toInt())
            label(c, "$panelTitle · 素材展示区域", 480f, 145f, 23f, 0xFFFFD98C.toInt(), true)
            label(c, "此处显示对应的原版窗口、图标、物品或技能素材。", 480f, 195f, 15f, center = true)
            label(c, "暂不展示或计算角色属性、商城价格、技能效果等功能性数据。", 480f, 230f, 13f, 0xFFBBA987.toInt(), true)
            for (i in 0..5) box(c, 270f + (i % 3) * 145f, 270f + (i / 3) * 65f, 112f, 48f, 0xFF30291F.toInt(), 0xFF6F5938.toInt())
            button(c, "返回游戏", 400f, 390f, 160f, 40f, "back")
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_UP) {
                val x = event.x / sx
                val y = event.y / sy
                val hit = hits.lastOrNull { it.first.contains(x, y) }
                if (hit != null) handleAction(hit.second)
                return true
            }
            return true
        }
    }
}
