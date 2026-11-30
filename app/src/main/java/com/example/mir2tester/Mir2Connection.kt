package com.example.mir2tester

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Native transport for jootm2's {type,...payload} JSON protocol. */
class Mir2Connection(
    private val listener: Listener
) {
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

    @Volatile private var socket: WebSocket? = null
    @Volatile var connected: Boolean = false
        private set

    fun connect(serverHttpUrl: String) {
        close()
        val wsUrl = serverHttpUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws"
        val request = Request.Builder().url(wsUrl).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connected = true
                listener.onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    listener.onMessage(JSONObject(text))
                } catch (e: Exception) {
                    listener.onError("服务端返回了无法解析的 JSON：${e.message}")
                }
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

    /** Sends the same message envelope as frontend/net/Connection.mjs. */
    fun send(type: String, payload: JSONObject = JSONObject()): Boolean {
        val ws = socket ?: return false
        if (!connected) return false
        payload.put("type", type)
        return ws.send(payload.toString())
    }

    fun close() {
        connected = false
        socket?.close(1000, "client close")
        socket = null
    }
}
