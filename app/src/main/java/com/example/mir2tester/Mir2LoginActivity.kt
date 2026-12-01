package com.example.mir2tester

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.Environment
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import java.io.File
import android.content.pm.ActivityInfo
import android.view.Gravity
import android.util.TypedValue
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject

/** Native implementation of jootm2's account -> character -> notice -> game protocol flow. */
class Mir2LoginActivity : Activity(), Mir2Connection.Listener {
    private lateinit var connection: Mir2Connection
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var username: EditText
    private lateinit var password: EditText
    private var characters = JSONArray()
    private var selectedName = ""
    private var pendingName = ""
    private var pendingAction = "idle"
    private var account = ""
    private var secret = ""
    private var permissionGatePassed = false
    private var permissionRequestLaunched = false
    private var settingsPageLaunched = false
    private var uiAssets: Mir2UiAssets? = null
    private var uiAssetError: String? = null
    private var serverChosen = false
    private var createSlot = 0
    private var createJob = 0
    private var createSex = 0
    private var createHair = 1
    companion object {
        private const val DEMO_ACCOUNT = "mir2demo"
        private const val DEMO_PASSWORD = "mir2demo"
        private const val FILE_PERMISSION_REQUEST = 7301
        private val BG = Color.rgb(25, 21, 16)
        private val GOLD = Color.rgb(214, 180, 117)
        private val TEXT = Color.rgb(238, 225, 199)
    }

    private fun hasAllFilesAccess(): Boolean = if (Build.VERSION.SDK_INT >= 30) {
        Environment.isExternalStorageManager()
    } else {
        checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun enforceStoragePermissionFirst() {
        if (hasAllFilesAccess()) {
            startClientAfterPermission()
            return
        }
        if (Build.VERSION.SDK_INT >= 30) {
            if (permissionRequestLaunched) return
            permissionRequestLaunched = true
            AlertDialog.Builder(this)
                .setTitle("需要管理所有文件权限")
                .setMessage("东夷蛮荒需要读取手机 /storage/emulated/0/mir2/ 中的原版客户端素材。请在系统设置中允许“所有文件访问”。授权前不会连接服务器或进入游戏。")
                .setCancelable(false)
                .setPositiveButton("前往授权") { _, _ ->
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + packageName))
                    settingsPageLaunched = true
                    try { startActivity(intent) } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }
                .setNegativeButton("退出") { _, _ -> finish() }
                .show()
        } else {
            requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE), FILE_PERMISSION_REQUEST)
        }
    }

    private fun startClientAfterPermission() {
        if (permissionGatePassed || isFinishing) return
        permissionGatePassed = true
        connection = Mir2Connection(this)
        uiAssets = try { Mir2UiAssets.load().also { uiAssetError = null } } catch (e: Exception) { uiAssetError = e.message; null }
        showMainMenu()
    }

    override fun onResume() {
        super.onResume()
        if (!permissionGatePassed && settingsPageLaunched) {
            settingsPageLaunched = false
            permissionRequestLaunched = false
            enforceStoragePermissionFirst()
        }
    }

    @Deprecated("Deprecated in Android API; retained for Android 10 and older storage permission flow")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == FILE_PERMISSION_REQUEST) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startClientAfterPermission()
            } else {
                AlertDialog.Builder(this).setTitle("必须允许读取本地素材")
                    .setMessage("未获得存储权限，无法加载传奇客户端资源。")
                    .setCancelable(false).setPositiveButton("重试") { _, _ -> enforceStoragePermissionFirst() }
                    .setNegativeButton("退出") { _, _ -> finish() }.show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.statusBarColor = BG
        window.navigationBarColor = BG
        applyImmersiveMode()
        // Permission gate is deliberately first: no login UI or network connection before access.
        enforceStoragePermissionFirst()
    }

    private fun applyImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    private fun base(title: String, subtitle: String) {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(14), dp(28), dp(14))
            setBackgroundColor(BG)
        }
        root.addView(TextView(this).apply {
            text = title; textSize = 27f; gravity = Gravity.CENTER
            typeface = Typeface.create("serif", Typeface.BOLD); setTextColor(GOLD)
        }, LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(TextView(this).apply {
            text = subtitle; textSize = 13f; gravity = Gravity.CENTER; setTextColor(TEXT)
        }, LinearLayout.LayoutParams(-1, dp(28)))
        status = TextView(this).apply {
            textSize = 13f; gravity = Gravity.CENTER; setTextColor(Color.rgb(205, 185, 150))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(42)))
        setContentView(root)
    }


    /** First native entry screen: three choices; only single-player proceeds to account login. */
    /** Three-button selection screen styled from the original 800x600 stone server-selection scene. */
    /** Original server-selection scene: ChrSel backdrop + Prguse[160..162]. */
    private fun showMainMenu() {
        // Never decode WIL bitmaps on the UI thread. Draw a usable mode menu first,
        // then replace its fallback artwork after background decoding completes.
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.rgb(8, 10, 14)) }
        setContentView(frame)
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) {
                statusToast("选区画布尺寸异常：${frame.width}×${frame.height}")
                return@post
            }
            fun px(v: Int) = (v * scale).toInt().coerceAtLeast(1)
            val canvas = FrameLayout(this).apply {
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.rgb(31, 35, 43), Color.rgb(9, 13, 20), Color.rgb(35, 29, 23))
                )
            }
            frame.addView(canvas, FrameLayout.LayoutParams(px(800), px(600), Gravity.CENTER))

            // Keep the original 800x600 logical canvas. If an asset fails, controls remain visible.
            val title = TextView(this).apply {
                text = "选择游戏模式"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 25f * scale)
                gravity = Gravity.CENTER
                typeface = Typeface.create("serif", Typeface.BOLD)
                setTextColor(GOLD)
                setShadowLayer(4f * scale, scale, 2f * scale, Color.BLACK)
            }
            canvas.addView(title, FrameLayout.LayoutParams(px(420), px(58),
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = px(72) })

            val labels = listOf("单机游戏", "联机对战", "游戏存档")
            val buttons = mutableListOf<FrameLayout>()
            val fallbackButtons = mutableListOf<android.graphics.drawable.Drawable>()
            val yPositions = listOf(190, 270, 350)
            for (i in labels.indices) {
                val fallback = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.rgb(86, 69, 48), Color.rgb(39, 34, 30), Color.rgb(86, 69, 48))
                ).apply {
                    setStroke(px(2), Color.rgb(184, 145, 82))
                    cornerRadius = px(5).toFloat()
                }
                fallbackButtons.add(fallback)
                val button = FrameLayout(this).apply {
                    background = fallback
                    isClickable = true
                    isFocusable = true
                }
                button.addView(TextView(this).apply {
                    text = labels[i]
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, 20f * scale)
                    gravity = Gravity.CENTER
                    setTextColor(Color.rgb(255, 230, 180))
                    typeface = Typeface.create("serif", Typeface.BOLD)
                    setShadowLayer(3f * scale, scale, 2f * scale, Color.BLACK)
                }, FrameLayout.LayoutParams(-1, -1))
                button.setOnClickListener {
                    when (i) {
                        0 -> {
                            account = DEMO_ACCOUNT
                            secret = DEMO_PASSWORD
                            showLogin()
                            username.setText(DEMO_ACCOUNT)
                            password.setText(DEMO_PASSWORD)
                            pendingAction = "login"
                            connection.connectSimulated()
                        }
                        1 -> statusToast("联机对战入口已保留，当前先完成单机流程")
                        2 -> statusToast("游戏存档入口已保留，存档功能尚未接入")
                    }
                }
                canvas.addView(button, FrameLayout.LayoutParams(px(300), px(58),
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = px(yPositions[i])
                })
                buttons.add(button)
            }

            // Load original Prguse artwork off the main thread. A bad image/index can no longer
            // abort drawing the whole menu or leave only the heading visible.
            val assets = uiAssets
            if (assets == null) {
                statusToast("原版选区素材库未初始化：" + (uiAssetError ?: "请检查 /storage/emulated/0/mir2/Prguse.wil/.wix 与 ChrSel.wil/.wix"))
            } else {
                Thread({
                    val panelBitmap = try { assets.prgUse(160) } catch (e: Throwable) { null }
                    val buttonBitmaps = (161..163).map { index ->
                        try { assets.prgUse(index) } catch (e: Throwable) { null }
                    }
                    runOnUiThread {
                        if (isFinishing || frame.parent == null) return@runOnUiThread
                        if (panelBitmap != null) {
                            val panelView = ImageView(this).apply {
                                setImageBitmap(panelBitmap)
                                scaleType = ImageView.ScaleType.FIT_XY
                            }
                            canvas.addView(panelView, 0, FrameLayout.LayoutParams(
                                px(panelBitmap.width), px(panelBitmap.height),
                                Gravity.TOP or Gravity.CENTER_HORIZONTAL
                            ).apply { topMargin = px((600 - panelBitmap.height) / 2) })
                        }
                        for (i in buttonBitmaps.indices) {
                            val bitmap = buttonBitmaps[i] ?: continue
                            val art = ImageView(this).apply {
                                setImageBitmap(bitmap)
                                scaleType = ImageView.ScaleType.FIT_XY
                            }
                            buttons[i].addView(art, 0, FrameLayout.LayoutParams(-1, -1))
                            buttons[i].background = null
                        }
                        if (panelBitmap == null || buttonBitmaps.any { it == null }) {
                            statusToast("选区素材部分未解码，已保留可操作按钮；请检查 WIL/WIX 索引")
                        }
                    }
                }, "mir2-menu-assets").start()
            }
        }
    }

    /**
     * Original IntroScn.pas TLoginScene.OpenLoginDoor / PlayScene sequence:
     * m_nMaxFrame=10, ChrSel image indexes 23..32, one frame per ~300 ms.
     * The animation finishes before the character-list request is issued.
     */
    private fun playGateOpening(onFinished: () -> Unit) {
        val assets = uiAssets
        if (assets == null) {
            statusToast("石门动画素材未加载，继续模拟角色服务器响应")
            onFinished()
            return
        }
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(frame)
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) return@post
            fun px(v: Int) = (v * scale).toInt()
            val canvas = FrameLayout(this)
            frame.addView(canvas, FrameLayout.LayoutParams(px(800), px(600), Gravity.CENTER))

            // IntroScn.pas TLoginScene.PlayScene first draws ChrSel[22] as the static
            // login/stone-door background, then alpha-blends the 10 opening frames.
            try {
                val backdrop = assets.chrSel(22)
                if (backdrop != null) {
                    canvas.addView(ImageView(this).apply {
                        setImageBitmap(backdrop)
                        scaleType = ImageView.ScaleType.FIT_XY
                    }, FrameLayout.LayoutParams(px(backdrop.width), px(backdrop.height),
                        Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = px((800 - backdrop.width) / 2)
                        topMargin = px((600 - backdrop.height) / 2)
                    })
                }
            } catch (e: Exception) {
                statusToast("石门背景 ChrSel[22] 读取失败：" + e.message)
            }

            val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
            canvas.addView(image, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
            val handler = Handler(Looper.getMainLooper())
            var frameIndex = 0
            val frameTask = object : Runnable {
                override fun run() {
                    try {
                        val bitmap = assets.chrSel(23 + frameIndex)
                        if (bitmap != null) {
                            image.setImageBitmap(bitmap)
                            image.layoutParams = FrameLayout.LayoutParams(
                                px(bitmap.width), px(bitmap.height), Gravity.TOP or Gravity.LEFT
                            ).apply {
                                // Match Delphi: center the frame and shift it upward by 23 logical pixels.
                                leftMargin = px((800 - bitmap.width) / 2 + 1)
                                topMargin = px((600 - bitmap.height) / 2 - 23)
                            }
                        }
                    } catch (e: Exception) {
                        statusToast("石门帧 " + (23 + frameIndex) + " 读取失败：" + e.message)
                    }
                    frameIndex++
                    if (frameIndex < 10) {
                        handler.postDelayed(this, 300L)
                    } else {
                        handler.postDelayed({ onFinished() }, 300L)
                    }
                }
            }
            handler.post(frameTask)
        }
    }

    private fun statusToast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Server selection: original 800x600 client canvas; button coordinates are main-form absolute coordinates from FState.pas. */
    private fun showServerSelection() {
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(frame)
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) return@post
            fun px(v: Int) = (v * scale).toInt()
            val canvas = FrameLayout(this)
            frame.addView(canvas, FrameLayout.LayoutParams(px(800), px(600), Gravity.CENTER))

            val panelBitmap = try { uiAssets?.prgUse(160) } catch (_: Exception) { null }
            if (panelBitmap == null) {
                canvas.addView(TextView(this).apply {
                    text = "原版选区素材 WMainImages[160] 未加载：${uiAssetError ?: "请检查 Prguse.wil/.wix"}"
                    gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 15f
                }, FrameLayout.LayoutParams(-1, -1))
                return@post
            }
            val panelX = (800 - panelBitmap.width) / 2
            val panelY = (600 - panelBitmap.height) / 2
            canvas.addView(ImageView(this).apply {
                setImageBitmap(panelBitmap); scaleType = ImageView.ScaleType.FIT_XY
            }, FrameLayout.LayoutParams(px(panelBitmap.width), px(panelBitmap.height), Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = px(panelX); topMargin = px(panelY)
            })

            // Delphi FState.pas attaches these buttons to DSelServerDlg; positions are relative to the dialog image.
            val positions = arrayOf(134 to 102, 236 to 101, 87 to 190, 280 to 190, 134 to 280, 236 to 280)
            val activeServerCount = 1 // 当前 jootm2 服务端只配置一个游戏区
            for (i in 0 until activeServerCount) {
                val bmp = try { uiAssets?.prgUse(161 + i) } catch (_: Exception) { null } ?: continue
                val (x, y) = positions[i]
                val button = FrameLayout(this)
                button.addView(ImageView(this).apply {
                    setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_XY
                }, FrameLayout.LayoutParams(-1, -1))
                button.addView(TextView(this).apply {
                    text = "东夷蛮荒一区"; gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * scale); typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(255, 232, 185)); setShadowLayer(3f * scale, scale, 2f * scale, Color.BLACK)
                }, FrameLayout.LayoutParams(-1, -1))
                button.setOnTouchListener { v, e ->
                    when (e.action) {
                        android.view.MotionEvent.ACTION_DOWN -> v.alpha = 0.68f
                        android.view.MotionEvent.ACTION_UP -> {
                            v.alpha = 1f
                            serverChosen = true
                            connection.send("selectServer", JSONObject().put("name", "东夷蛮荒一区"))
                            return@setOnTouchListener true
                        }
                        android.view.MotionEvent.ACTION_CANCEL -> v.alpha = 1f
                    }
                    true
                }
                canvas.addView(button, FrameLayout.LayoutParams(px(bmp.width), px(bmp.height), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = px(x); topMargin = px(y)
                })
            }

            val closeBmp = try { uiAssets?.prgUse(64) } catch (_: Exception) { null }
            if (closeBmp != null) {
                val close = ImageButton(this).apply {
                    setImageBitmap(closeBmp); scaleType = ImageView.ScaleType.FIT_XY
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnTouchListener { v, e ->
                        when (e.action) {
                            android.view.MotionEvent.ACTION_DOWN -> v.alpha = 0.7f
                            android.view.MotionEvent.ACTION_UP -> { v.alpha = 1f; finish(); return@setOnTouchListener true }
                            android.view.MotionEvent.ACTION_CANCEL -> v.alpha = 1f
                        }
                        true
                    }
                }
                canvas.addView(close, FrameLayout.LayoutParams(px(closeBmp.width), px(closeBmp.height), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = px(panelX + 448); topMargin = px(panelY + 33)
                })
            }
        }
    }

    /** Original Delphi login composition: ChrSel[22] + Prguse[60,61,62,53,64]. */
    private fun showLogin() {
        // Original 800x600 login scene: ChrSel[22] background, Prguse[60] login panel.
        // Build EditTexts synchronously because the caller fills the demo credentials immediately.
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(frame)
        val assets = uiAssets
        username = edit("账号")
        password = edit("密码").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        status = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) return@post
            fun px(v: Int) = (v * scale).toInt()
            val canvas = FrameLayout(this)
            frame.addView(canvas, FrameLayout.LayoutParams(px(800), px(600), Gravity.CENTER))

            val bg = try { assets?.chrSel(22) } catch (_: Exception) { null }
            if (bg != null) {
                canvas.addView(ImageView(this).apply {
                    setImageBitmap(bg); scaleType = ImageView.ScaleType.FIT_XY
                }, FrameLayout.LayoutParams(px(bg.width), px(bg.height), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = px((800 - bg.width) / 2)
                    topMargin = px((600 - bg.height) / 2)
                })
            } else statusToast("登录背景 ChrSel[22] 未加载")

            val panel = try { assets?.prgUse(60) } catch (_: Exception) { null }
            val panelX = if (panel != null) (800 - panel.width) / 2 else 0
            val panelY = if (panel != null) (600 - panel.height) / 2 else 0
            if (panel != null) {
                canvas.addView(ImageView(this).apply {
                    setImageBitmap(panel); scaleType = ImageView.ScaleType.FIT_XY
                }, FrameLayout.LayoutParams(px(panel.width), px(panel.height), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = px(panelX); topMargin = px(panelY)
                })
            } else statusToast("登录面板 Prguse[60] 未加载")

            fun editField(view: EditText, x: Int, y: Int) {
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, 12f * scale)
                view.setPadding(px(3), 0, px(3), 0)
                view.setBackgroundColor(Color.BLACK)
                view.setTextColor(Color.WHITE)
                canvas.addView(view, FrameLayout.LayoutParams(px(137), px(18), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = px(panelX + x); topMargin = px(panelY + y)
                })
            }
            editField(username, 98, 86)
            editField(password, 98, 118)
            username.setOnEditorActionListener { _, _, _ -> password.requestFocus(); true }
            password.setOnEditorActionListener { _, _, _ -> submitLogin(); true }

            fun loginButton(index: Int, x: Int, y: Int, action: () -> Unit) {
                val bitmap = try { assets?.prgUse(index) } catch (_: Exception) { null } ?: return
                canvas.addView(ImageButton(this).apply {
                    setImageBitmap(bitmap)
                    scaleType = ImageView.ScaleType.FIT_XY
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnClickListener { action() }
                }, FrameLayout.LayoutParams(px(bitmap.width), px(bitmap.height), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = px(panelX + x); topMargin = px(panelY + y)
                })
            }
            loginButton(62, 90, 558) { submitLogin() }
            loginButton(61, 447, 558) { showRegisterDialog() }
            loginButton(53, 268, 558) { status.text = "原版改密入口已保留" }
            loginButton(64, 613, 558) { finish() }

            status.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11f * scale)
            status.text = "原版登录素材已加载，正在连接模拟服务…"
            canvas.addView(status, FrameLayout.LayoutParams(px(420), px(24), Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = px(190); topMargin = px(500)
            })
        }
    }

    private fun addOriginalButton(
        panel: FrameLayout, assets: Mir2UiAssets?, imageIndex: Int, x: Int, y: Int, action: () -> Unit
    ) {
        val bitmap = try { assets?.prgUse(imageIndex) } catch (_: Exception) { null } ?: return
        val density = resources.displayMetrics.density
        fun d(v: Int) = (v * density).toInt()
        val button = ImageButton(this).apply {
            setImageBitmap(bitmap)
            scaleType = android.widget.ImageView.ScaleType.FIT_XY
            setBackgroundColor(Color.TRANSPARENT)
            alpha = 1f
            setOnTouchListener { view, event ->
                when (event.action) {
                    android.view.MotionEvent.ACTION_DOWN -> view.alpha = 0.72f
                    android.view.MotionEvent.ACTION_UP -> { view.alpha = 1f; action(); return@setOnTouchListener true }
                    android.view.MotionEvent.ACTION_CANCEL -> view.alpha = 1f
                }
                true
            }
        }
        panel.addView(button, FrameLayout.LayoutParams(d(bitmap.width), d(bitmap.height), Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = d(x); topMargin = d(y)
        })
    }

    private fun submitLogin() {
        account = username.text.toString().trim()
        secret = password.text.toString()
        if (account.isBlank() || secret.isBlank()) status.text = "请输入账号和密码"
        else requestAccount("login")
    }

    private fun showRegisterDialog() {
        val u = edit("账号（至少 3 位）")
        val p = edit("密码（至少 4 位）").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val c = edit("确认密码").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(u); addView(p); addView(c)
        }
        AlertDialog.Builder(this).setTitle("创建账号").setView(panel)
            .setPositiveButton("注册") { _, _ ->
                account = u.text.toString().trim()
                secret = p.text.toString()
                if (account.length < 3 || secret.length < 4 || secret != c.text.toString()) {
                    status.text = "账号或密码格式不正确"
                } else requestAccount("register")
            }.setNegativeButton("取消", null).show()
    }

    private fun requestAccount(type: String) {
        pendingAction = type
        if (connection.connected) sendAccount(type) else {
            status.text = "正在连接游戏服务…"
            connection.connectSimulated()
        }
    }

    private fun sendAccount(type: String) {
        connection.send(type, JSONObject().put("username", account).put("password", secret))
        status.text = if (type == "register") "正在注册…" else "正在登录…"
    }

    private val characterAnimHandler = Handler(Looper.getMainLooper())
    private var characterAnimTask: Runnable? = null

    /** Native port of TSelectChrScene.PlayScene: Main[65], ChrSel character frame ranges and two slots. */
    /** Original IntroScn.PlayScene + FState.Initialize character selection layout. */
    private fun showCharacters() {
        characterAnimTask?.let { characterAnimHandler.removeCallbacks(it) }
        characterAnimTask = null
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(frame)
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) return@post
            val textScale = scale
            fun pxX(v: Int) = (v * scale).toInt()
            fun pxY(v: Int) = (v * scale).toInt()
            val canvas = FrameLayout(this)
            frame.addView(canvas, FrameLayout.LayoutParams(pxX(800), pxY(600), Gravity.CENTER))

            // Original Share.pas maps Main/WMainImages to Data/Prguse.wil; index 65 is the scene backdrop.
            val background = try { uiAssets?.main(65) } catch (_: Exception) { null }
            if (background != null) {
                canvas.addView(ImageView(this).apply {
                    setImageBitmap(background); scaleType = ImageView.ScaleType.FIT_XY
                }, FrameLayout.LayoutParams(pxX(background.width), pxY(background.height),
                    Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = pxX((800 - background.width) / 2)
                    topMargin = pxY((600 - background.height) / 2)
                })
            } else {
                canvas.setBackgroundColor(Color.rgb(25, 21, 16))
                statusToast("角色选择背景 Prguse[65] 未加载")
            }

            val models = mutableListOf<Pair<ImageView, Int>>()
            for (slot in 0..1) {
                val character = characters.optJSONObject(slot)
                // Original client leaves an invalid character slot visually empty.
                if (character == null) continue
                val name = character.optString("name")
                val job = character.optInt("job").coerceIn(0, 2)
                val sex = character.optInt("sex").coerceIn(0, 1)
                val selected = name == selectedName

                // Delphi PlayScene's per-job/sex actor anchors and 340px second-slot offset.
                val anchor = when (job) {
                    0 -> if (sex == 0) (71 to 52) else (65 to 55)
                    1 -> if (sex == 0) (77 to 46) else (171 to 97)
                    else -> if (sex == 0) (85 to 63) else (164 to 103)
                }
                val actorX = anchor.first + if (slot == 1) 340 else 0
                val actorY = anchor.second + if (slot == 1) 2 else 0
                // IntroScn.pas: selected living pose starts at 120-80 (40); frozen
                // unselected pose starts at 140-80 (60). The selected pose has 16 frames.
                val base = (if (selected) 40 else 60) + job * 40 + sex * 120
                val bitmap = try { uiAssets?.chrSel(base) } catch (_: Exception) { null }
                if (bitmap != null) {
                    val actor = ImageView(this).apply {
                        setImageBitmap(bitmap)
                        scaleType = ImageView.ScaleType.FIT_XY
                    }
                    canvas.addView(actor, FrameLayout.LayoutParams(pxX(bitmap.width), pxY(bitmap.height),
                        Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = pxX(actorX)
                        topMargin = pxY(actorY)
                    })
                    if (selected) models.add(actor to base)
                } else {
                    statusToast("角色帧 ChrSel[$base] 未加载")
                }

                val infoFields = if (slot == 0) listOf(
                    Triple(136, 476, name),
                    Triple(136, 513, character.optInt("level", 1).toString()),
                    Triple(136, 548, if (job == 0) "战士" else if (job == 1) "法师" else "道士")
                ) else listOf(
                    Triple(586, 476, name),
                    Triple(666, 513, character.optInt("level", 1).toString()),
                    Triple(638, 548, if (job == 0) "战士" else if (job == 1) "法师" else "道士")
                )
                for ((x, y, value) in infoFields) {
                    canvas.addView(TextView(this).apply {
                        text = value
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, 12f * scale)
                        gravity = Gravity.TOP or Gravity.LEFT
                        includeFontPadding = false
                        setTextColor(Color.WHITE)
                        typeface = Typeface.DEFAULT_BOLD
                        setShadowLayer(2f * scale, scale, scale, Color.BLACK)
                    }, FrameLayout.LayoutParams(pxX(125), pxY(18),
                        Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = pxX(x)
                        topMargin = pxY(y - 12)
                    })
                }

                val selectHit = View(this).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnClickListener {
                        selectedName = name
                        showCharacters()
                    }
                }
                canvas.addView(selectHit, FrameLayout.LayoutParams(pxX(300), pxY(350),
                    Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = pxX(if (slot == 0) 20 else 360)
                    topMargin = pxY(80)
                })
            }

            status = TextView(this).apply {
                text = if (selectedName.isBlank()) "请选择角色，或创建一个新角色" else "已选择：" + selectedName
                textSize = 13f * textScale
                gravity = Gravity.CENTER
                setTextColor(TEXT)
                setShadowLayer(2f * textScale, textScale, textScale, Color.BLACK)
            }
            // Keep status for interaction feedback only; original character scene has no status banner.

            fun originalControl(imageIndex: Int, x: Int, y: Int, action: () -> Unit) {
                val bitmap = try { uiAssets?.prgUse(imageIndex) } catch (_: Exception) { null } ?: return
                val control = ImageButton(this).apply {
                    setImageBitmap(bitmap)
                    scaleType = ImageView.ScaleType.FIT_XY
                    setBackgroundColor(Color.TRANSPARENT)
                    contentDescription = when (imageIndex) {
                        66, 67 -> "选择角色"
                        68 -> "开始"
                        69 -> "创建人物"
                        70 -> "删除人物"
                        72 -> "退出"
                        else -> "原版按钮"
                    }
                    setOnClickListener { action() }
                }
                canvas.addView(control, FrameLayout.LayoutParams(pxX(bitmap.width), pxY(bitmap.height),
                    Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = pxX(x); topMargin = pxY(y)
                })
            }
            originalControl(66, 134, 424) {
                val first = characters.optJSONObject(0)
                if (first != null) { selectedName = first.optString("name"); showCharacters() }
            }
            originalControl(67, 602, 424) {
                val second = characters.optJSONObject(1)
                if (second != null) { selectedName = second.optString("name"); showCharacters() }
            }
            originalControl(68, 374, 427) {
                if (selectedName.isBlank()) status.text = "请先创建并选择角色"
                else {
                    pendingName = selectedName
                    connection.send("enterGame", JSONObject().put("name", pendingName))
                    status.text = "正在请求进入游戏…"
                }
            }
            originalControl(69, 349, 467) {
                createSlot = if (characters.optJSONObject(0) == null) 0 else 1
                createJob = 0; createSex = 0; createHair = 1
                showCreateDialog()
            }
            originalControl(70, 349, 505) {
                if (selectedName.isBlank()) status.text = "请先选择要删除的角色"
                else AlertDialog.Builder(this).setTitle("删除角色")
                    .setMessage("确定删除角色 " + selectedName + " 吗？此操作不可恢复。")
                    .setPositiveButton("删除") { _, _ ->
                        connection.send("deleteCharacter", JSONObject().put("name", selectedName))
                        status.text = "正在删除角色…"
                        selectedName = ""
                    }.setNegativeButton("取消", null).show()
            }
            originalControl(72, 349, 543) { finish() }

            if (models.isNotEmpty()) {
                val (image, base) = models.first()
                var index = 0
                val task = object : Runnable {
                    override fun run() {
                        try { image.setImageBitmap(uiAssets?.chrSel(base + index)) } catch (_: Exception) { }
                        index = (index + 1) % 16 // SELECTEDFRAME=16 in IntroScn.pas; 300ms per original frame
                        characterAnimHandler.postDelayed(this, 300L)
                    }
                }
                characterAnimTask = task
                characterAnimHandler.post(task)
            }
        }
    }

    /** Original FState.pas character creation window: Prguse 73-80, 62 and 64. */
    private fun showCreateDialog() {
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(frame)
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) return@post
            fun pxX(v: Int) = (v * scale).toInt()
            fun pxY(v: Int) = (v * scale).toInt()
            val canvas = FrameLayout(this)
            frame.addView(canvas, FrameLayout.LayoutParams(pxX(800), pxY(600), Gravity.CENTER))
            val sceneBg = try { uiAssets?.prgUse(65) } catch (_: Exception) { null }
            if (sceneBg != null) canvas.addView(ImageView(this).apply {
                setImageBitmap(sceneBg); scaleType = ImageView.ScaleType.FIT_XY
            }, FrameLayout.LayoutParams(pxX(sceneBg.width), pxY(sceneBg.height),
                Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = pxX((800 - sceneBg.width) / 2)
                topMargin = pxY((600 - sceneBg.height) / 2)
            })

            // IntroScn.pas MakeNewChar marks the new slot valid and renders its selected
            // 16-frame ChrSel actor behind the create dialog.
            val actorAnchor = when (createJob) {
                0 -> if (createSex == 0) (71 to 52) else (65 to 55)
                1 -> if (createSex == 0) (77 to 46) else (171 to 97)
                else -> if (createSex == 0) (85 to 63) else (164 to 103)
            }
            var actorX = actorAnchor.first + if (createSlot == 1) 340 else 0
            var actorY = actorAnchor.second + if (createSlot == 1) 2 else 0
            var previewBase = 40 + createJob * 40 + createSex * 120
            val preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
            canvas.addView(preview, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
            fun refreshPreview() {
                val currentAnchor = when (createJob) {
                    0 -> if (createSex == 0) (71 to 52) else (65 to 55)
                    1 -> if (createSex == 0) (77 to 46) else (171 to 97)
                    else -> if (createSex == 0) (85 to 63) else (164 to 103)
                }
                actorX = currentAnchor.first + if (createSlot == 1) 340 else 0
                actorY = currentAnchor.second + if (createSlot == 1) 2 else 0
                previewBase = 40 + createJob * 40 + createSex * 120
                val bitmap = try { uiAssets?.chrSel(previewBase) } catch (_: Exception) { null } ?: return
                preview.setImageBitmap(bitmap)
                preview.layoutParams = FrameLayout.LayoutParams(pxX(bitmap.width), pxY(bitmap.height),
                    Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = pxX(actorX); topMargin = pxY(actorY)
                }
            }
            refreshPreview()
            characterAnimTask?.let { characterAnimHandler.removeCallbacks(it) }
            var previewFrame = 0
            val previewTask = object : Runnable {
                override fun run() {
                    val bitmap = try { uiAssets?.chrSel(previewBase + previewFrame) } catch (_: Exception) { null }
                    if (bitmap != null) {
                        preview.setImageBitmap(bitmap)
                        preview.layoutParams = FrameLayout.LayoutParams(pxX(bitmap.width), pxY(bitmap.height),
                            Gravity.TOP or Gravity.LEFT).apply {
                            leftMargin = pxX(actorX); topMargin = pxY(actorY)
                        }
                    }
                    previewFrame = (previewFrame + 1) % 16 // SELECTEDFRAME=16, 300ms per frame
                    characterAnimHandler.postDelayed(this, 300L)
                }
            }
            characterAnimTask = previewTask
            characterAnimHandler.postDelayed(previewTask, 300L)

            val panel = try { uiAssets?.prgUse(73) } catch (_: Exception) { null }
            if (panel == null) {
                statusToast("创建角色窗口素材 Prguse[73] 未加载：${uiAssetError ?: "请检查 Data/Prguse.wil"}")
                return@post
            }
            // IntroScn.pas MakeNewChar: slot 0 at (469,63), slot 1 at (87,63).
            val panelX = if (createSlot == 0) 469 else 87
            val panelY = 63
            canvas.addView(ImageView(this).apply {
                setImageBitmap(panel); scaleType = ImageView.ScaleType.FIT_XY
            }, FrameLayout.LayoutParams(pxX(panel.width), pxY(panel.height),
                Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = pxX(panelX); topMargin = pxY(panelY)
            })

            val name = edit("角色名称").apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 10f * scale)
                setPadding(pxX(2), 0, pxX(2), 0)
                setBackgroundColor(Color.BLACK)
                setTextColor(Color.WHITE)
            }
            // IntroScn.pas EdChrName is panel origin + (63,79).
            canvas.addView(name, FrameLayout.LayoutParams(pxX(104), pxY(13),
                Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = pxX(panelX + 63)
                topMargin = pxY(panelY + 79)
            })

            val selectionLayer = FrameLayout(this)
            canvas.addView(selectionLayer, FrameLayout.LayoutParams(-1, -1))
            fun assetButton(index: Int, x: Int, y: Int, action: () -> Unit): ImageButton? {
                val bitmap = try { uiAssets?.prgUse(index) } catch (_: Exception) { null } ?: return null
                val b = ImageButton(this).apply {
                    setImageBitmap(bitmap)
                    scaleType = ImageView.ScaleType.FIT_XY
                    setBackgroundColor(Color.TRANSPARENT)
                    contentDescription = when (index) {
                        51 -> "确定"
                        52 -> "关闭"
                        else -> "角色素材按钮"
                    }
                    setOnClickListener { action() }
                }
                canvas.addView(b, FrameLayout.LayoutParams(pxX(bitmap.width), pxY(bitmap.height),
                    Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = pxX(panelX + x)
                    topMargin = pxY(panelY + y)
                })
                return b
            }
            fun refreshSelectedOverlays() {
                selectionLayer.removeAllViews()
                val chosen = listOf(
                    Triple(if (createJob == 0) 55 else if (createJob == 1) 56 else 57,
                        if (createJob == 0) 36 else if (createJob == 1) 103 else 168, 139),
                    Triple(if (createSex == 0) 58 else 59, if (createSex == 0) 70 else 137, 211)
                )
                for ((index, x, y) in chosen) {
                    val bitmap = try { uiAssets?.prgUse(index) } catch (_: Exception) { null } ?: continue
                    selectionLayer.addView(ImageView(this).apply {
                        setImageBitmap(bitmap); scaleType = ImageView.ScaleType.FIT_XY
                    }, FrameLayout.LayoutParams(pxX(bitmap.width), pxY(bitmap.height),
                        Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = pxX(panelX + x)
                        topMargin = pxY(panelY + y)
                    })
                }
            }
            assetButton(74, 36, 139) { createJob = 0; refreshSelectedOverlays(); refreshPreview() }
            assetButton(75, 103, 139) { createJob = 1; refreshSelectedOverlays(); refreshPreview() }
            assetButton(76, 168, 139) { createJob = 2; refreshSelectedOverlays(); refreshPreview() }
            assetButton(77, 70, 211) { createSex = 0; refreshSelectedOverlays(); refreshPreview() }
            assetButton(78, 137, 211) { createSex = 1; refreshSelectedOverlays(); refreshPreview() }

            assetButton(51, 46, 273) {
                val n = name.text.toString().trim()
                if (n.isBlank()) {
                    statusToast("请输入角色名称")
                } else {
                    connection.send("createCharacter", JSONObject().put("name", n)
                        .put("job", createJob).put("sex", createSex).put("hair", createHair))
                    statusToast("正在创建角色…")
                }
            }
            assetButton(52, 138, 273) { showCharacters() }
            // Delphi DccCloseDirectPaint draws the selected-state frame above the base button.
            selectionLayer.bringToFront()
            refreshSelectedOverlays()
        }
    }

    /** Original FState.pas notice dialog: WMainImages/Prguse 360-367. */
    private fun showNotice(lines: JSONArray) {
        // DMsgDlg is a modal TDWindow in FState.pas, not a scene replacement.
        // Attach a transparent overlay to the existing Activity content so the current
        // login/character scene remains visible behind the native notice panel.
        val host = findViewById<FrameLayout>(android.R.id.content)
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        host.addView(frame, FrameLayout.LayoutParams(-1, -1))
        frame.post {
            val scale = minOf(frame.width / 800f, frame.height / 600f)
            if (scale <= 0f) return@post
            fun pxX(v: Int) = (v * scale).toInt()
            fun pxY(v: Int) = (v * scale).toInt()
            val canvas = FrameLayout(this)
            frame.addView(canvas, FrameLayout.LayoutParams(pxX(800), pxY(600), Gravity.CENTER))
            val panel = try { uiAssets?.prgUse(360) } catch (_: Exception) { null }
            if (panel == null) {
                statusToast("公告窗口素材 Prguse[360] 未加载：${uiAssetError ?: "请检查 Data/Prguse.wil"}")
                return@post
            }
            val left = (800 - panel.width) / 2
            val top = (600 - panel.height) / 2
            canvas.addView(ImageView(this).apply {
                setImageBitmap(panel); scaleType = ImageView.ScaleType.FIT_XY
            }, FrameLayout.LayoutParams(pxX(panel.width), pxY(panel.height),
                Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = pxX(left); topMargin = pxY(top)
            })
            val message = (0 until lines.length()).joinToString("\n") { lines.optString(it) }
                .ifBlank { "欢迎进入游戏" }
            canvas.addView(TextView(this).apply {
                text = message
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * scale)
                gravity = Gravity.TOP or Gravity.LEFT
                setTextColor(Color.WHITE)
                setShadowLayer(2f, 1f, 1f, Color.BLACK)
            }, FrameLayout.LayoutParams(pxX(panel.width - 40), pxY(panel.height - 66),
                Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = pxX(left + 20)
                topMargin = pxY(top + 28)
            })
            val ok = try { uiAssets?.prgUse(361) } catch (_: Exception) { null }
            if (ok != null) {
                canvas.addView(ImageButton(this).apply {
                    setImageBitmap(ok)
                    scaleType = ImageView.ScaleType.FIT_XY
                    setBackgroundColor(Color.TRANSPARENT)
                    contentDescription = "确定"
                    setOnClickListener {
                        host.removeView(frame)
                        connection.send("noticeOk", JSONObject().put("name", pendingName))
                        statusToast("公告已确认，正在进入游戏…")
                    }
                }, FrameLayout.LayoutParams(pxX(ok.width), pxY(ok.height),
                    Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = pxX(left + 28)
                    topMargin = pxY(top + 126)
                })
            } else {
                statusToast("公告确认按钮 Prguse[361] 未加载")
            }
        }
    }

    private fun showGame(snapshot: JSONObject) {
        base("东夷蛮荒", "服务端已返回游戏场景快照")
        val player = snapshot.optJSONObject("player") ?: JSONObject()
        val map = snapshot.optJSONObject("map") ?: JSONObject()
        val nearby = snapshot.optJSONArray("nearby") ?: JSONArray()
        val detail = TextView(this).apply {
            textSize = 16f; gravity = Gravity.CENTER; setTextColor(TEXT)
            text = "角色：" + player.optString("name", pendingName) +
                "\n地图：" + map.optString("name", "未知") +
                "\n坐标：" + player.optInt("x") + ", " + player.optInt("y") +
                "\n周围实体：" + nearby.length() +
                "\n\n通信流程已跑通；下一阶段接入原生地图与人物渲染。"
        }
        root.addView(detail, LinearLayout.LayoutParams(-1, dp(190)))
        val inspect = button("查看服务端场景数据")
        root.addView(inspect, row())
        inspect.setOnClickListener {
            AlertDialog.Builder(this).setTitle("enterGame 快照")
                .setMessage(snapshot.toString(2)).setPositiveButton("关闭", null).show()
        }
    }

    override fun onConnected() = runOnUiThread {
        status.text = "离线模拟连接成功（未连接真实服务器）"
        val action = pendingAction
        pendingAction = "idle"
        if (action != "idle") sendAccount(action)
    }

    override fun onMessage(message: JSONObject) = runOnUiThread {
        when (message.optString("type")) {
            "registerResult" -> {
                if (message.optBoolean("ok")) sendAccount("login")
                else status.text = "注册失败：" + message.optString("error", "未知错误")
            }
            "loginResult" -> {
                if (message.optBoolean("ok")) {
                    status.text = "模拟登录成功，正在选择单机服务器…"
                    serverChosen = true
                    connection.send("selectServer", JSONObject().put("name", "东夷蛮荒单机区"))
                } else status.text = "登录失败：" + message.optString("error", "账号或密码错误")
            }
            "serverSelectionResult" -> {
                status.text = "已收到选区成功响应（SM_SELECTSERVER_OK / 530），播放十帧石门开启动画…"
                playGateOpening {
                    status.text = "石门开启完成，正在查询角色列表…"
                    connection.send("listCharacters")
                }
            }
            "characterList" -> {
                characters = message.optJSONArray("characters") ?: JSONArray()
                if ((0 until characters.length()).none { characters.optJSONObject(it)?.optString("name") == selectedName }) {
                    selectedName = characters.optJSONObject(0)?.optString("name") ?: ""
                }
                showCharacters()
            }
            "createCharacterResult" -> {
                status.text = if (message.optBoolean("ok")) "创建成功，刷新列表…" else "创建失败：" + message.optString("error")
                connection.send("listCharacters")
            }
            "deleteCharacterResult" -> connection.send("listCharacters")
            "enterGameResult" -> if (!message.optBoolean("ok")) status.text = "进入游戏失败：" + message.optString("error")
            "startPlay" -> {
                status.text = "已收到进入游戏响应（SM_STARTPLAY / 525），正在完成游戏服务器握手…"
                if (!connection.completeRunServerLogin()) {
                    status.text = "游戏服务器握手阶段状态不正确，请返回角色选择重试"
                }
            }
            "gameLogon" -> {
                status.text = "已收到游戏登录确认（SM_LOGON / 50），正在初始化地图…"
            }
            "notice" -> showNotice(message.optJSONArray("lines") ?: JSONArray())
            "enterGame" -> {
                // Server has acknowledged entry: hand off to the native resource-backed game viewport.
                val character=(0 until characters.length()).mapNotNull { characters.optJSONObject(it) }
                    .firstOrNull { it.optString("name")==pendingName }
                val snapshot=message.optJSONObject("snapshot")
                val player=snapshot?.optJSONObject("player")
                val intent = android.content.Intent(this, Mir2GameActivity::class.java)
                    .putExtra("mir2.enterGame.snapshot", message.toString())
                    .putExtra("mir2.character.name", pendingName)
                    .putExtra("mir2.character.sex", character?.optInt("sex") ?: 0)
                    .putExtra("mir2.character.hair", character?.optInt("hair") ?: 0)
                    .putExtra("mir2.character.job", character?.optInt("job") ?: 0)
                    .putExtra("mir2.player.x", player?.optInt("x") ?: 330)
                    .putExtra("mir2.player.y", player?.optInt("y") ?: 270)
                startActivity(intent)
            }
            "systemMessage" -> status.text = message.optString("message")
        }
    }

    override fun onDisconnected(reason: String) = runOnUiThread { status.text = "连接断开：" + reason }
    override fun onError(reason: String) = runOnUiThread { status.text = "连接失败：" + reason }

    private fun edit(hintText: String) = EditText(this).apply {
        hint = hintText; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
        textSize = 15f; setSingleLine(true); setPadding(dp(12), 0, dp(12), 0)
        setBackgroundColor(Color.rgb(53, 45, 34))
    }
    private fun button(label: String) = Button(this).apply {
        text = label; textSize = 15f; setTextColor(TEXT); setBackgroundColor(Color.rgb(89, 64, 34))
    }
    private fun spinner(values: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@Mir2LoginActivity, android.R.layout.simple_spinner_dropdown_item, values)
    }
    private fun row() = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(7) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (::connection.isInitialized) connection.close()
        super.onDestroy()
    }
}
