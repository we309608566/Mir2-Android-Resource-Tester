package com.example.mir2tester

import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Transport boundary.
 * Phase one uses an in-memory server which receives and replies with the original
 * Delphi packet IDs and EDcode 6-bit envelope. No DNS, HTTP, TCP, or WebSocket is
 * opened by connectSimulated(). connect() remains a future transport adapter.
 */
class Mir2Connection(private val listener: Listener) {
    interface Listener {
        fun onConnected()
        fun onDisconnected(reason: String)
        fun onMessage(message: JSONObject)
        fun onError(reason: String)
    }

    private enum class Phase { DISCONNECTED, LOGIN, CHARACTER, GAME_PENDING, GAME_CONNECTING, GAME }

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

    // Local server memory: account -> password and two original character slots.
    private val accounts = mutableMapOf("mir2demo" to "mir2demo")
    private val characterStore = mutableMapOf<String, MutableList<JSONObject>>()
    private var phase = Phase.DISCONNECTED
    private var currentAccount = ""
    private var activeCharacter = ""
    private var selectedServer = ""
    private var certification = 1
    private var serverPlayerX = 330
    private var serverPlayerY = 270
    private var packetSequence = 1

    fun connectSimulated() {
        close()
        simulated = true
        activeSession = this
        phase = Phase.LOGIN
        main.postDelayed({
            if (!simulated) return@postDelayed
            connected = true
            Log.i(TAG, "LOCAL_SERVER_CONNECTED phase=LOGIN protocol=Delphi-6bit")
            listener.onConnected()
        }, 180L)
    }

    /** Future transport only. Phase-one screens must not call this method. */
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
        return try {
            val response = processLocalPacket(type, payload)
            main.post { if (simulated && connected) listener.onMessage(response) }
            true
        } catch (e: Exception) {
            Log.e(TAG, "LOCAL_PROTOCOL_ERROR type=$type", e)
            main.post { listener.onError("本地协议模拟失败：${e.message}") }
            false
        }
    }

    /** Encode, frame, decode, process by numeric ID, then encode/decode the reply. */
    private fun processLocalPacket(type: String, payload: JSONObject): JSONObject {
        val request = when (type) {
            "register" -> request(Mir2LegacyProtocol.Id.CM_ADD_NEW_USER,
                "${payload.optString("username")}/${payload.optString("password")}")
            "login" -> request(Mir2LegacyProtocol.Id.CM_ID_PASSWORD,
                "${payload.optString("username")}/${payload.optString("password")}")
            "selectServer" -> request(Mir2LegacyProtocol.Id.CM_SELECT_SERVER,
                payload.optString("name", "东夷蛮荒一区"))
            "listCharacters" -> request(Mir2LegacyProtocol.Id.CM_QUERY_CHR,
                "$currentAccount/$certification")
            "createCharacter" -> request(Mir2LegacyProtocol.Id.CM_NEW_CHR,
                "$currentAccount/${payload.optString("name").trim()}/${payload.optInt("hair")}/${payload.optInt("job")}/${payload.optInt("sex")}")
            "deleteCharacter" -> request(Mir2LegacyProtocol.Id.CM_DEL_CHR,
                "$currentAccount/${payload.optString("name")}")
            "enterGame" -> request(Mir2LegacyProtocol.Id.CM_SEL_CHR,
                "$currentAccount/${payload.optString("name", activeCharacter)}")
            "noticeOk" -> request(Mir2LegacyProtocol.Id.CM_LOGIN_NOTICE_OK, "")
            "move", "walk", "run" -> {
                val running = type == "run" || payload.optBoolean("run")
                request(if (running) Mir2LegacyProtocol.Id.CM_RUN else Mir2LegacyProtocol.Id.CM_WALK,
                    "${payload.optInt("direction", payload.optInt("dir"))}")
            }
            else -> return JSONObject().put("type", "systemMessage").put("message", "本地原版协议模拟器暂不支持：$type")
        }

        val decodedRequest = request
        Log.d(TAG, "TX #${decodedRequest.sequence} CM=${decodedRequest.message.ident} phase=$phase body=${decodedRequest.bodyText()}")
        val response = when (decodedRequest.message.ident) {
            Mir2LegacyProtocol.Id.CM_ADD_NEW_USER -> handleRegister(decodedRequest.bodyText())
            Mir2LegacyProtocol.Id.CM_ID_PASSWORD -> handleLogin(decodedRequest.bodyText())
            Mir2LegacyProtocol.Id.CM_SELECT_SERVER -> handleSelectServer(decodedRequest.bodyText())
            Mir2LegacyProtocol.Id.CM_QUERY_CHR -> handleQueryCharacters()
            Mir2LegacyProtocol.Id.CM_NEW_CHR -> handleCreateCharacter(decodedRequest.bodyText())
            Mir2LegacyProtocol.Id.CM_DEL_CHR -> handleDeleteCharacter(decodedRequest.bodyText())
            Mir2LegacyProtocol.Id.CM_SEL_CHR -> handleSelectCharacter(decodedRequest.bodyText())
            Mir2LegacyProtocol.Id.CM_LOGIN_NOTICE_OK -> handleNoticeConfirmed()
            Mir2LegacyProtocol.Id.CM_WALK, Mir2LegacyProtocol.Id.CM_RUN -> handleGameMove(decodedRequest.message.ident, decodedRequest.bodyText())
            else -> serverReply(0, "未知命令")
        }
        Log.d(TAG, "RX #${response.sequence} SM=${response.message.ident} phase=$phase")
        return adaptResponse(response)
    }

    private fun request(id: Int, body: String): Mir2LegacyProtocol.Packet =
        loopback(Mir2LegacyProtocol.DefaultMessage(ident = id), Mir2LegacyProtocol.encodeText(body))

    private fun loopback(message: Mir2LegacyProtocol.DefaultMessage, body: ByteArray = ByteArray(0)): Mir2LegacyProtocol.Packet =
        Mir2LegacyProtocol.decodeFrame(Mir2LegacyProtocol.frame(nextSequence(), message, body))

    private fun serverReply(id: Int, body: String = "", recog: Int = 0, series: Int = 0): Mir2LegacyProtocol.Packet =
        loopback(Mir2LegacyProtocol.DefaultMessage(recog = recog, ident = id, series = series), Mir2LegacyProtocol.encodeText(body))

    private fun nextSequence(): Int {
        val current = packetSequence
        packetSequence = if (packetSequence >= 9) 1 else packetSequence + 1
        return current
    }

    // Phase-one account payload is a local shorthand. Real CM_ADDNEWUSER carries
    // Delphi TUserEntry + TUserEntryAdd records; wire compatibility is not claimed.
    private fun handleRegister(body: String): Mir2LegacyProtocol.Packet {
        val p = body.split('/', limit = 2)
        val user = p.getOrNull(0)?.trim().orEmpty()
        val pass = p.getOrNull(1).orEmpty()
        if (user.length < 3 || pass.length < 4 || accounts.containsKey(user)) {
            return serverReply(Mir2LegacyProtocol.Id.SM_NEWID_FAIL, "账号已存在或格式不正确", 1)
        }
        accounts[user] = pass
        characterStore[user] = mutableListOf()
        return serverReply(Mir2LegacyProtocol.Id.SM_NEWID_SUCCESS, "OK")
    }

    private fun handleLogin(body: String): Mir2LegacyProtocol.Packet {
        val p = body.split('/', limit = 2)
        val user = p.getOrNull(0)?.trim().orEmpty()
        val pass = p.getOrNull(1).orEmpty()
        if (accounts[user] != pass || user.isBlank()) {
            return serverReply(Mir2LegacyProtocol.Id.SM_PASSWD_FAIL, "账号或密码错误", 1)
        }
        currentAccount = user
        phase = Phase.LOGIN
        certification = 1
        return serverReply(Mir2LegacyProtocol.Id.SM_PASS_OK_SELECT_SERVER, "东夷蛮荒一区/1", series = 1)
    }

    private fun handleSelectServer(body: String): Mir2LegacyProtocol.Packet {
        if (phase != Phase.LOGIN || currentAccount.isBlank()) {
            return serverReply(Mir2LegacyProtocol.Id.SM_PASSWD_FAIL, "请先完成账号登录", 1)
        }
        selectedServer = body.ifBlank { "东夷蛮荒一区" }
        certification = 1
        phase = Phase.CHARACTER
        // Acknowledge SM_SELECTSERVER_OK (530) first; the client then sends CM_QUERYCHR (100).
        val selected = serverReply(Mir2LegacyProtocol.Id.SM_SELECT_SERVER_OK, "127.0.0.1/7000/$certification")
        Log.d(TAG, "LOCAL_PHASE_SWITCH LOGIN -> CHARACTER server=$selectedServer SM=" + selected.message.ident)
        return selected
    }

    private fun handleQueryCharacters(): Mir2LegacyProtocol.Packet {
        if (phase != Phase.CHARACTER) return serverReply(Mir2LegacyProtocol.Id.SM_QUERY_CHR_FAIL, "角色服务器尚未连接", 1)
        return serverReply(Mir2LegacyProtocol.Id.SM_QUERY_CHR, encodeCharacterSlots())
    }

    private fun encodeCharacterSlots(): String {
        val chars = characterStore[currentAccount] ?: mutableListOf()
        val fields = ArrayList<String>(10)
        for (i in 0..1) {
            val c = chars.getOrNull(i)
            fields.add(c?.optString("name").orEmpty())
            fields.add(c?.optInt("job", 0)?.toString().orEmpty())
            fields.add(c?.optInt("hair", 0)?.toString().orEmpty())
            fields.add(c?.optInt("level", 1)?.toString().orEmpty())
            fields.add(c?.optInt("sex", 0)?.toString().orEmpty())
        }
        return fields.joinToString("/")
    }

    private fun handleCreateCharacter(body: String): Mir2LegacyProtocol.Packet {
        if (phase != Phase.CHARACTER) return serverReply(Mir2LegacyProtocol.Id.SM_NEW_CHR_FAIL, "角色服务器尚未连接", 1)
        val p = body.split('/', limit = 5)
        val name = p.getOrNull(1)?.trim().orEmpty()
        val hair = p.getOrNull(2)?.toIntOrNull() ?: 0
        val job = p.getOrNull(3)?.toIntOrNull() ?: 0
        val sex = p.getOrNull(4)?.toIntOrNull() ?: 0
        val chars = characterStore.getOrPut(currentAccount) { mutableListOf() }
        if (name.isBlank() || name.length > 14 || chars.size >= 2 || chars.any { it.optString("name") == name }) {
            return serverReply(Mir2LegacyProtocol.Id.SM_NEW_CHR_FAIL, "角色名无效、重复或角色槽已满", 1)
        }
        chars.add(JSONObject().put("name", name).put("job", job).put("sex", sex).put("hair", hair).put("level", 1))
        return serverReply(Mir2LegacyProtocol.Id.SM_NEW_CHR_SUCCESS, "OK")
    }

    private fun handleDeleteCharacter(body: String): Mir2LegacyProtocol.Packet {
        if (phase != Phase.CHARACTER) return serverReply(Mir2LegacyProtocol.Id.SM_DEL_CHR_FAIL, "角色服务器尚未连接", 1)
        val name = body.substringAfter('/', "").trim()
        val chars = characterStore[currentAccount] ?: mutableListOf()
        val removed = chars.removeAll { it.optString("name") == name }
        return if (removed) serverReply(Mir2LegacyProtocol.Id.SM_DEL_CHR_SUCCESS, "OK")
        else serverReply(Mir2LegacyProtocol.Id.SM_DEL_CHR_FAIL, "角色不存在", 1)
    }

    private fun handleSelectCharacter(body: String): Mir2LegacyProtocol.Packet {
        if (phase != Phase.CHARACTER) return serverReply(Mir2LegacyProtocol.Id.SM_START_PLAY, "角色服务器尚未连接", 1)
        val name = body.substringAfter('/', "").trim()
        val exists = characterStore[currentAccount]?.any { it.optString("name") == name } == true
        if (!exists) return serverReply(Mir2LegacyProtocol.Id.SM_START_PLAY, "角色不存在", 1)
        activeCharacter = name
        phase = Phase.GAME_PENDING
        val start = serverReply(Mir2LegacyProtocol.Id.SM_START_PLAY, "local-run-server/7001/$certification")
        Log.d(TAG, "LOCAL_PHASE_SWITCH CHARACTER -> GAME_PENDING; SM_STARTPLAY=${start.bodyText()}")
        // SM_STARTPLAY is the official boundary before the run-server login handshake.
        return start
    }

    private fun handleGameMove(commandId: Int, body: String): Mir2LegacyProtocol.Packet {
        if (phase != Phase.GAME) return serverReply(600, "还未进入游戏", 1)
        val dir=body.toIntOrNull() ?: return serverReply(600, "无效方向", 1)
        if(dir !in 0..7)return serverReply(600, "无效方向", 1)
        val dx=intArrayOf(0,1,1,1,0,-1,-1,-1)
        val dy=intArrayOf(-1,-1,0,1,1,1,0,-1)
        val distance=if(commandId==Mir2LegacyProtocol.Id.CM_RUN)2 else 1
        serverPlayerX+=dx[dir]*distance
        serverPlayerY+=dy[dir]*distance
        val responseId=if(distance==2)Mir2LegacyProtocol.Id.SM_RUN else Mir2LegacyProtocol.Id.SM_WALK
        return serverReply(responseId,"$serverPlayerX/$serverPlayerY/$dir")
    }

    /** Synchronous local-server step used by the native viewport; still passes through the legacy packet codec. */
    fun sendGameMove(direction: Int, run: Boolean): JSONObject? {
        if(!connected || !simulated || phase!=Phase.GAME)return null
        return try {
            processLocalPacket(if(run)"run" else "walk",JSONObject().put("direction",direction))
        } catch(e:Exception) {
            Log.e(TAG,"LOCAL_MOVE_PROTOCOL_ERROR",e)
            null
        }
    }

    /**
     * Start the simulated GameGate connection after SM_STARTPLAY.
     *
     * This deliberately models the missing transport boundary as a separate phase.
     * The exact Delphi SendRunLogin wire record is not guessed here: it must be
     * ported from the target 10th-anniversary client/server source before this
     * local handshake can be called wire-compatible.
     */
    fun completeRunServerLogin(): Boolean {
        if (!connected || !simulated || phase != Phase.GAME_PENDING) return false
        phase = Phase.GAME_CONNECTING
        Log.i(TAG, "LOCAL_PHASE_SWITCH GAME_PENDING -> GAME_CONNECTING")
        main.postDelayed({
            if (!simulated || !connected || phase != Phase.GAME_CONNECTING) return@postDelayed
            Log.i(TAG, "LOCAL_GAME_GATE_CONNECTED host=local-run-server port=7001")
            val accepted = sendRunLoginHandshake()
            if (!accepted) listener.onError("本地游戏服握手阶段未能完成")
        }, 180L)
        return true
    }

    /**
     * Deterministic local equivalent of SendRunLogin -> GameGate authentication.
     * It is intentionally logged as SIMULATED, not represented as a verified
     * Delphi packet ID or payload.
     */
    private fun sendRunLoginHandshake(): Boolean {
        if (!connected || !simulated || phase != Phase.GAME_CONNECTING) return false
        // ClMain.pas SendRunLogin sends EncodeString("**LoginId/CharName/Certification/CLIENT_VERSION_NUMBER/RUNLOGINCODE")
        // without a TDefaultMessage envelope. Share.pas defines RUNLOGINCODE=9;
        // Grobal2.pas defines CLIENT_VERSION_NUMBER=120040918 in this source tree.
        val runLoginText = "**$currentAccount/$activeCharacter/$certification/$CLIENT_VERSION_NUMBER/$RUN_LOGIN_CODE"
        val encodedRunLogin = Mir2LegacyProtocol.encode6Bit(Mir2LegacyProtocol.encodeText(runLoginText))
        val decodedRunLogin = Mir2LegacyProtocol.decode6Bit(encodedRunLogin)
        if (!decodedRunLogin.contentEquals(Mir2LegacyProtocol.encodeText(runLoginText))) {
            Log.e(TAG, "SIM_SEND_RUN_LOGIN codec round-trip failed")
            return false
        }
        Log.i(TAG, "SIM_SEND_RUN_LOGIN raw=$runLoginText encodedChars=${encodedRunLogin.length}")
        // The in-memory GameGate accepts this source-shaped login string deterministically.
        phase = Phase.GAME
        serverPlayerX = 330
        serverPlayerY = 270
        val login = serverReply(Mir2LegacyProtocol.Id.SM_LOGON, activeCharacter)
        val notice = serverReply(Mir2LegacyProtocol.Id.SM_SEND_NOTICE, "欢迎进入东夷蛮荒。")
        Log.i(TAG, "LOCAL_PHASE_SWITCH GAME_CONNECTING -> GAME; SIM_GAME_AUTH=ACCEPTED")
        main.post {
            if (simulated && connected && phase == Phase.GAME) {
                Log.i(TAG, "LOCAL_GAME_INIT RX SM_LOGON=" + login.message.ident)
                listener.onMessage(adaptResponse(login))
            }
        }
        main.postDelayed({
            if (simulated && connected && phase == Phase.GAME) {
                Log.i(TAG, "LOCAL_GAME_INIT RX SM_SENDNOTICE=" + notice.message.ident)
                listener.onMessage(adaptResponse(notice))
            }
        }, 120L)
        return true
    }

    private fun handleNoticeConfirmed(): Mir2LegacyProtocol.Packet {
        if (phase != Phase.GAME) return serverReply(Mir2LegacyProtocol.Id.SM_LOGON, "尚未完成游戏登录", 1)
        Log.d(TAG, "LOCAL_PHASE_NOTICE_CONFIRMED character=$activeCharacter; sending initial map")
        return serverReply(Mir2LegacyProtocol.Id.SM_NEW_MAP, "0/$serverPlayerX/$serverPlayerY")
    }

    private fun adaptResponse(packet: Mir2LegacyProtocol.Packet): JSONObject {
        val body = packet.bodyText()
        return when (packet.message.ident) {
            Mir2LegacyProtocol.Id.SM_NEWID_SUCCESS -> JSONObject().put("type", "registerResult").put("ok", true)
            Mir2LegacyProtocol.Id.SM_NEWID_FAIL -> JSONObject().put("type", "registerResult").put("ok", false).put("error", body)
            Mir2LegacyProtocol.Id.SM_PASS_OK_SELECT_SERVER -> JSONObject().put("type", "loginResult").put("ok", true)
                .put("serverCount", packet.message.series)
            Mir2LegacyProtocol.Id.SM_PASSWD_FAIL -> JSONObject().put("type", "loginResult").put("ok", false).put("error", body)
            Mir2LegacyProtocol.Id.SM_SELECT_SERVER_OK -> JSONObject().put("type", "serverSelectionResult")
                .put("address", body.substringBefore('/')).put("port", body.split('/').getOrNull(1)?.toIntOrNull() ?: 0)
                .put("certification", body.split('/').getOrNull(2)?.toIntOrNull() ?: 0)
            Mir2LegacyProtocol.Id.SM_QUERY_CHR -> JSONObject().put("type", "characterList").put("characters", decodeCharacterSlots(body))
            Mir2LegacyProtocol.Id.SM_NEW_CHR_SUCCESS -> JSONObject().put("type", "createCharacterResult").put("ok", true)
            Mir2LegacyProtocol.Id.SM_NEW_CHR_FAIL -> JSONObject().put("type", "createCharacterResult").put("ok", false).put("error", body)
            Mir2LegacyProtocol.Id.SM_DEL_CHR_SUCCESS -> JSONObject().put("type", "deleteCharacterResult").put("ok", true)
            Mir2LegacyProtocol.Id.SM_DEL_CHR_FAIL -> JSONObject().put("type", "deleteCharacterResult").put("ok", false).put("error", body)
            Mir2LegacyProtocol.Id.SM_START_PLAY -> JSONObject().put("type", "startPlay")
                .put("runServer", body.substringBefore('/')).put("port", body.split('/').getOrNull(1)?.toIntOrNull() ?: 0)
            Mir2LegacyProtocol.Id.SM_LOGON -> JSONObject().put("type", "gameLogon")
                .put("character", body.ifBlank { activeCharacter })
            Mir2LegacyProtocol.Id.SM_SEND_NOTICE -> JSONObject().put("type", "notice")
                .put("lines", JSONArray().put("欢迎进入东夷蛮荒。").put("本阶段通过原版协议帧模拟服务器状态。"))
            Mir2LegacyProtocol.Id.SM_WALK, Mir2LegacyProtocol.Id.SM_RUN -> {
                val p=body.split('/')
                JSONObject().put("type","moveResult").put("ok",true)
                    .put("x",p.getOrNull(0)?.toIntOrNull()?:serverPlayerX)
                    .put("y",p.getOrNull(1)?.toIntOrNull()?:serverPlayerY)
                    .put("direction",p.getOrNull(2)?.toIntOrNull()?:0)
            }
            600 -> JSONObject().put("type","moveResult").put("ok",false).put("error",body)
            Mir2LegacyProtocol.Id.SM_NEW_MAP -> {
                val p = body.split('/')
                val snapshot = JSONObject()
                    .put("player", JSONObject().put("name", activeCharacter)
                        .put("x", p.getOrNull(1)?.toIntOrNull() ?: 330)
                        .put("y", p.getOrNull(2)?.toIntOrNull() ?: 270))
                    .put("map", JSONObject().put("name", "比奇省").put("id", p.getOrNull(0)?.toIntOrNull() ?: 0))
                    .put("nearby", JSONArray())
                JSONObject().put("type", "enterGame").put("snapshot", snapshot)
            }
            else -> JSONObject().put("type", "systemMessage").put("message", body.ifBlank { "服务器消息：${packet.message.ident}" })
        }
    }

    private fun decodeCharacterSlots(body: String): JSONArray {
        val fields = body.split('/', limit = 10)
        val result = JSONArray()
        for (slot in 0..1) {
            val offset = slot * 5
            val name = fields.getOrNull(offset).orEmpty()
            if (name.isBlank()) continue
            result.put(JSONObject()
                .put("name", name)
                .put("job", fields.getOrNull(offset + 1)?.toIntOrNull() ?: 0)
                .put("hair", fields.getOrNull(offset + 2)?.toIntOrNull() ?: 0)
                .put("level", fields.getOrNull(offset + 3)?.toIntOrNull() ?: 1)
                .put("sex", fields.getOrNull(offset + 4)?.toIntOrNull() ?: 0))
        }
        return result
    }

    fun close() {
        connected = false
        simulated = false
        phase = Phase.DISCONNECTED
        socket?.close(1000, "client close")
        socket = null
        if(activeSession===this)activeSession=null
    }

    companion object {
        private const val TAG = "Mir2LegacySession"
        private const val CLIENT_VERSION_NUMBER = 120040918
        private const val RUN_LOGIN_CODE = 9
        @Volatile @JvmField var activeSession: Mir2Connection? = null
    }
}
