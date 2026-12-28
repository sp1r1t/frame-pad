package com.marvinformatics.frameremote.tv

import android.util.Base64
import com.marvinformatics.frameremote.data.TvApp
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/**
 * Samsung remote-control WebSocket (wss on port 8002).
 *
 * The TV presents a self-signed certificate, so certificate checks are
 * relaxed ONLY for the client built for the configured TV host — every
 * request through this client targets that one LAN IP, and the hostname
 * verifier refuses anything else. Global TLS defaults are untouched.
 *
 * Pairing: with TokenAuthSupport the first connection pops an Allow prompt
 * on the TV and the granted token arrives in the ms.channel.connect event.
 * We persist it (via [onToken]) so the prompt never comes back.
 */
class RemoteSocket(
    private val onToken: (String) -> Unit,
    private val onState: (State) -> Unit,
    private val onError: (String) -> Unit = {},
    /** The TV asked for approval and nobody chose Allow in time. */
    private val onApprovalTimeout: () -> Unit = {},
    private val onApps: (List<TvApp>) -> Unit = {},
    /** A text field gained (true) or lost (false) focus on the TV. */
    private val onTextField: (Boolean) -> Unit = {},
    /** The current content of the focused text field. */
    private val onTvText: (String) -> Unit = {},
    /** The TV started (true) or stopped (false) showing a mouse pointer context. */
    private val onPointer: (Boolean) -> Unit = {},
) {
    enum class State { DISCONNECTED, CONNECTING, CONNECTED }

    private var client: OkHttpClient? = null
    private var clientIp: String? = null
    private var ws: WebSocket? = null
    private var connected = false
    private val pending = ArrayDeque<String>()
    private val lock = Any()

    private fun clientFor(ip: String): OkHttpClient {
        client?.let { if (clientIp == ip) return it }
        return TvTls.clientFor(ip).also { client = it; clientIp = ip }
    }

    /** Opens the socket if needed. Safe to call before every send. */
    fun ensureConnected(ip: String, token: String, clientName: String) {
        synchronized(lock) {
            if (ws != null) return
            onState(State.CONNECTING)
            val name = Base64.encodeToString(clientName.toByteArray(), Base64.NO_WRAP or Base64.NO_PADDING)
            var url = "wss://$ip:8002/api/v2/channels/samsung.remote.control?name=$name"
            if (token.isNotBlank()) url += "&token=$token"
            val request = Request.Builder().url(url).build()
            ws = clientFor(ip).newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (!isCurrent(webSocket)) return
                    runCatching {
                        val msg = JSONObject(text)
                        when (msg.optString("event")) {
                            "ms.channel.connect" -> {
                                msg.optJSONObject("data")?.optString("token")
                                    ?.takeIf { it.isNotBlank() }?.let(onToken)
                                synchronized(lock) {
                                    connected = true
                                    while (pending.isNotEmpty()) webSocket.send(pending.removeFirst())
                                }
                                onState(State.CONNECTED)
                            }
                            "ed.installedApp.get" -> parseApps(msg).takeIf { it.isNotEmpty() }?.let(onApps)
                            "ms.remote.touchEnable" -> onPointer(true)
                            "ms.remote.touchDisable" -> onPointer(false)
                            "ms.remote.imeStart" -> onTextField(true)
                            "ms.remote.imeEnd" -> onTextField(false)
                            "ms.remote.imeUpdate" -> decodeText(msg.optString("data"))?.let(onTvText)
                            "ms.channel.timeOut" -> {
                                onApprovalTimeout()
                                webSocket.close(1000, null)
                                dropped(webSocket)
                            }
                            "ms.channel.unauthorized" -> {
                                onError("TV refused the pairing — use Re-pair in settings")
                                webSocket.close(1000, null)
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!isCurrent(webSocket)) return
                    onError("Remote socket: ${t.message ?: t.javaClass.simpleName}")
                    dropped(webSocket)
                }

                // OkHttp reports onClosed only once both sides have closed.
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    dropped(webSocket)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dropped(webSocket)
            })
        }
    }

    private fun isCurrent(socket: WebSocket) = synchronized(lock) { ws === socket }

    /** A late callback from a replaced socket must not discard its successor. */
    private fun dropped(socket: WebSocket) {
        synchronized(lock) {
            if (ws !== socket) return
            ws = null
            connected = false
            pending.clear()
        }
        onState(State.DISCONNECTED)
    }

    fun disconnect() {
        synchronized(lock) {
            ws?.close(1000, null)
            ws = null
            connected = false
            pending.clear()
        }
        onState(State.DISCONNECTED)
    }

    private fun send(json: String) {
        synchronized(lock) {
            val socket = ws
            if (socket != null && connected) socket.send(json) else pending.addLast(json)
        }
    }

    private fun parseApps(msg: JSONObject): List<TvApp> {
        val list = msg.optJSONObject("data")?.optJSONArray("data") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val app = list.optJSONObject(i) ?: return@mapNotNull null
            val id = app.optString("appId")
            val name = app.optString("name")
            if (!TvApp.isValidId(id) || name.isBlank()) null
            else TvApp(id, name, deepLink = app.optInt("app_type") == 2)
        }
    }

    /** Asks the TV for its app list. Not every firmware answers. */
    fun requestInstalledApps() {
        val msg = JSONObject()
            .put("method", "ms.channel.emit")
            .put("params", JSONObject()
                .put("event", "ed.installedApp.get")
                .put("to", "host"))
        send(msg.toString())
    }

    private fun decodeText(data: String): String? =
        runCatching { String(Base64.decode(data, Base64.DEFAULT), Charsets.UTF_8) }.getOrNull()

    /** Replaces the whole content of the text field focused on the TV. */
    fun sendText(text: String) {
        val msg = JSONObject()
            .put("method", "ms.remote.control")
            .put("params", JSONObject()
                .put("Cmd", Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                .put("DataOfCmd", "base64")
                .put("TypeOfRemote", "SendInputString"))
        send(msg.toString())
    }

    /** Confirms the TV's text input, like "Done" on its own keyboard. */
    fun endText() {
        val msg = JSONObject()
            .put("method", "ms.remote.control")
            .put("params", JSONObject().put("TypeOfRemote", "SendInputEnd"))
        send(msg.toString())
    }

    /**
     * Moves the TV's mouse pointer by a relative amount in screen pixels.
     * Dropped while disconnected: replaying old motion later would be wrong.
     */
    fun movePointer(dx: Int, dy: Int) {
        synchronized(lock) {
            if (!connected) return
            ws?.send(mouse("Move")
                .apply {
                    getJSONObject("params").put("Position", JSONObject()
                        .put("x", dx)
                        .put("y", dy)
                        .put("Time", System.currentTimeMillis().toString()))
                }
                .toString())
        }
    }

    fun click() = send(mouse("LeftClick").toString())

    private fun mouse(cmd: String): JSONObject = JSONObject()
        .put("method", "ms.remote.control")
        .put("params", JSONObject()
            .put("Cmd", cmd)
            .put("TypeOfRemote", "ProcessMouseDevice"))

    /** cmd is "Click", "Press" or "Release". */
    fun sendKey(key: String, cmd: String = "Click") {
        val msg = JSONObject()
            .put("method", "ms.remote.control")
            .put("params", JSONObject()
                .put("Cmd", cmd)
                .put("DataOfCmd", key)
                .put("Option", "false")
                .put("TypeOfRemote", "SendRemoteKey"))
        send(msg.toString())
    }

    /** WS-side app launch — fallback for firmwares without the REST launch. */
    fun launchApp(appId: String, actionType: String = "NATIVE_LAUNCH") {
        val msg = JSONObject()
            .put("method", "ms.channel.emit")
            .put("params", JSONObject()
                .put("event", "ed.apps.launch")
                .put("to", "host")
                .put("data", JSONObject()
                    .put("appId", appId)
                    .put("action_type", actionType)))
        send(msg.toString())
    }
}
