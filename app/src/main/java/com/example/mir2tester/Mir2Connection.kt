package com.example.mir2tester

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Client protocol boundary. Phase 1 exclusively uses connectSimulated(): it does
 * not perform DNS, HTTP, WebSocket, or any other network operation.
 * connect() is reserved for a later real-server integration phase.
 */
class Mir2Connection(private val listener: Listener) {
    interface Listener {
        fun onConnected()
        fun onDisconnected(reason: String)
        fun onMessage(message: JSONObject)
        fun onError(reason: String)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var socket: WebSocket? = null
    @Volatile var connected: Boolean = false
        private set
    @Volatile private var simulated = false
    private val characters = JSONArray()
    private var activeCharacter = ""

    fun connectSimulated() {
        close()
        simulated = true
        main.postDelayed({
            if (!simulated) return@postDelayed
            connected = true
            listener.onConnected()
        }, 180L)
    }

    /** Future transport only. Do not call from the phase-1 screens. */
    fun connect(serverHttpUrl: String) {
        close()
        simulated = false
        val wsUrl = serverHttpUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws"
        socket = client.newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connected = true
                listener.onConnected()
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                try { listener.onMessage(JSONObject(text)) }
                catch (e: Exception) { listener.onError("服务端 JSON 无法解析：${e.message}") }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                listener.onDisconnected(reason.ifBlank { "连接已关闭（$code）" })
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                listener.onError(t.message ?: "WebSocket 连接失败")
            }
        })
    }

    fun send(type: String, payload: JSONObject = JSONObject()): Boolean {
        if (!connected) return false
        if (!simulated) {
            val ws = socket ?: return false
            payload.put("type", type)
            return ws.send(payload.toString())
        }

        val response = when (type) {
            "register" -> JSONObject().put("type", "registerResult").put("ok", true)
            "login" -> JSONObject().put("type", "loginResult").put("ok", true)
            "listCharacters" -> JSONObject().put("type", "characterList").put("characters", copyCharacters())
            "createCharacter" -> {
                val name = payload.optString("name").trim()
                val exists = (0 until characters.length()).any {
                    characters.optJSONObject(it)?.optString("name") == name
                }
                if (name.isNotEmpty() && !exists) {
                    characters.put(JSONObject()
                        .put("name", name).put("job", payload.optInt("job"))
                        .put("sex", payload.optInt("sex")).put("hair", payload.optInt("hair"))
                        .put("level", 1))
                    JSONObject().put("type", "createCharacterResult").put("ok", true)
                } else JSONObject().put("type", "createCharacterResult")
                    .put("ok", false).put("error", "角色名称为空或已存在")
            }
            "deleteCharacter" -> {
                val name = payload.optString("name")
                val kept = JSONArray()
                for (i in 0 until characters.length()) {
                    val item = characters.optJSONObject(i) ?: continue
                    if (item.optString("name") != name) kept.put(item)
                }
                while (characters.length() > 0) characters.remove(characters.length() - 1)
                for (i in 0 until kept.length()) characters.put(kept.getJSONObject(i))
                JSONObject().put("type", "deleteCharacterResult").put("ok", true)
            }
            "enterGame" -> {
                activeCharacter = payload.optString("name", activeCharacter)
                JSONObject().put("type", "notice").put("lines",
                    JSONArray().put("欢迎进入东夷蛮荒。")
                        .put("第一阶段为离线模拟，不会连接真实服务器。"))
            }
            "noticeOk" -> {
                val snapshot = JSONObject()
                    .put("player", JSONObject().put("name", activeCharacter).put("x", 330).put("y", 270))
                    .put("map", JSONObject().put("name", "比奇省").put("id", 0))
                    .put("nearby", JSONArray())
                JSONObject().put("type", "enterGame").put("snapshot", snapshot)
            }
            else -> JSONObject().put("type", "systemMessage").put("message", "离线模拟器暂不支持消息：$type")
        }
        main.post { if (simulated && connected) listener.onMessage(response) }
        return true
    }

    private fun copyCharacters(): JSONArray {
        val result = JSONArray()
        for (i in 0 until characters.length()) {
            val item = characters.optJSONObject(i) ?: continue
            result.put(JSONObject(item.toString()))
        }
        return result
    }

    fun close() {
        connected = false
        simulated = false
        socket?.close(1000, "client close")
        socket = null
    }
}
