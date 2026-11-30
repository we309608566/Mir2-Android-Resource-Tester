package com.example.mir2tester

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/**
 * First native client milestone: connect to the local jootm2 server and perform
 * the same login/register JSON exchange as the HTML5 client's LoginScene.
 */
class Mir2LoginActivity : Activity(), Mir2Connection.Listener {
    private lateinit var connection: Mir2Connection
    private lateinit var status: TextView
    private lateinit var host: EditText
    private lateinit var username: EditText
    private lateinit var password: EditText
    private lateinit var login: Button
    private lateinit var register: Button
    private var loginPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(20, 17, 13)
        window.navigationBarColor = Color.rgb(20, 17, 13)
        connection = Mir2Connection(this)
        buildLoginUi()
    }

    private fun buildLoginUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(20), dp(32), dp(20))
            setBackgroundColor(Color.rgb(25, 21, 16))
        }
        val title = TextView(this).apply {
            text = "龍"
            textSize = 66f
            gravity = Gravity.CENTER
            typeface = Typeface.create("serif", Typeface.BOLD)
            setTextColor(Color.rgb(190, 151, 83))
        }
        root.addView(title, lp(-1, dp(84)))
        root.addView(text("东夷蛮荒", 26f, Color.rgb(231, 207, 159)), lp(-1, dp(42)))
        root.addView(text("连接本机传奇服务端", 14f, Color.LTGRAY), lp(-1, dp(32)))

        host = field("服务端地址（默认 http://127.0.0.1:8080）").apply {
            setText("http://127.0.0.1:8080")
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        username = field("账号")
        password = field("密码").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        root.addView(host, lp(-1, dp(50)))
        root.addView(username, lp(-1, dp(50)))
        root.addView(password, lp(-1, dp(50)))

        status = text("尚未连接。请确认 Termux 服务端已在 8080 端口运行。", 13f, Color.rgb(206, 181, 139))
        status.gravity = Gravity.CENTER
        root.addView(status, lp(-1, dp(54)))

        login = actionButton("连接并登录")
        register = actionButton("注册账号")
        root.addView(login, lp(-1, dp(48)))
        root.addView(register, lp(-1, dp(48)))
        login.setOnClickListener { connectThenLogin(false) }
        register.setOnClickListener { connectThenLogin(true) }

        setContentView(root)
    }

    private fun connectThenLogin(isRegister: Boolean) {
        val u = username.text.toString().trim()
        val p = password.text.toString()
        if (u.isBlank() || p.isBlank()) {
            toast("请输入账号和密码")
            return
        }
        loginPending = !isRegister
        login.isEnabled = false
        register.isEnabled = false
        status.text = "正在连接 ${host.text} ..."
        if (connection.connected) {
            sendCredentials(isRegister)
        } else {
            connection.connect(host.text.toString().trim())
            pendingRegister = isRegister
        }
    }

    private var pendingRegister = false

    override fun onConnected() = runOnUiThread {
        status.text = "WebSocket 已连接，正在发送请求…"
        sendCredentials(pendingRegister)
    }

    private fun sendCredentials(isRegister: Boolean) {
        val data = JSONObject().put("username", username.text.toString().trim())
            .put("password", password.text.toString())
        val sent = connection.send(if (isRegister) "register" else "login", data)
        if (!sent) {
            status.text = "连接尚未就绪，请重试。"
            setButtonsEnabled(true)
        }
    }

    override fun onMessage(message: JSONObject) = runOnUiThread {
        when (message.optString("type")) {
            "registerResult" -> {
                if (message.optBoolean("ok")) {
                    status.text = "注册成功，正在自动登录…"
                    sendCredentials(false)
                } else {
                    status.text = "注册失败：${message.optString("error", "未知错误")}"
                    setButtonsEnabled(true)
                }
            }
            "loginResult" -> {
                if (message.optBoolean("ok")) {
                    status.text = "登录成功。正在请求角色列表…"
                    connection.send("listCharacters")
                    toast("登录成功")
                } else {
                    status.text = "登录失败：${message.optString("error", "账号或密码错误")}"
                    setButtonsEnabled(true)
                }
            }
            "characterList" -> {
                val chars = message.optJSONArray("characters")
                status.text = "已连接服务端，角色列表已返回（${chars?.length() ?: 0} 个角色）。下一阶段接入原生选角/创建/进入游戏。"
                setButtonsEnabled(true)
            }
            else -> status.text = "收到服务端消息：${message.optString("type")}"
        }
    }

    override fun onDisconnected(reason: String) = runOnUiThread {
        status.text = "连接断开：$reason"
        setButtonsEnabled(true)
    }

    override fun onError(reason: String) = runOnUiThread {
        status.text = "连接失败：$reason"
        setButtonsEnabled(true)
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        login.isEnabled = enabled
        register.isEnabled = enabled
    }

    override fun onDestroy() {
        connection.close()
        super.onDestroy()
    }

    private fun field(hintText: String) = EditText(this).apply {
        hint = hintText
        setHintTextColor(Color.GRAY)
        setTextColor(Color.WHITE)
        textSize = 15f
        setSingleLine(true)
        setPadding(dp(12), 0, dp(12), 0)
        setBackgroundColor(Color.rgb(53, 45, 34))
    }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        typeface = Typeface.create("serif", Typeface.NORMAL)
    }

    private fun actionButton(label: String) = Button(this).apply {
        text = label
        textSize = 16f
        setTextColor(Color.rgb(255, 232, 190))
        setBackgroundColor(Color.rgb(89, 64, 34))
    }

    private fun lp(width: Int, height: Int) = LinearLayout.LayoutParams(width, height).apply {
        bottomMargin = dp(9)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
}
