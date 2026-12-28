package com.marvinformatics.frameremote.tv

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID
import kotlin.random.Random

class ArtException(message: String) : Exception(message)

/** Where and as whom to open the art channel. */
data class ArtTarget(val ip: String, val token: String, val clientName: String)

/**
 * The Frame's art-app WebSocket channel (com.samsung.art-app on 8002).
 * Wire format matches samsungtvws: requests go out as ms.channel.emit /
 * art_app_request with a JSON-string payload, replies come back as
 * d2d_service_message events.
 *
 * Pictures do not travel over the WebSocket: the TV answers with a one-shot
 * TCP endpoint. Each file on it is framed as
 *   [4-byte big-endian header length]{"fileID":..,"fileLength":..,"num":0,"total":1}[file bytes]
 */
class ArtClient(
    private val target: () -> ArtTarget?,
    private val onEvent: (event: String, payload: JSONObject) -> Unit,
    /** The TV granted (or repeated) a pairing token on this channel. */
    private val onToken: (String) -> Unit = {},
) {
    private class Waiter(
        val matches: (JSONObject) -> Boolean,
        val reply: CompletableDeferred<JSONObject> = CompletableDeferred(),
        val id: String,
    )

    private var client: OkHttpClient? = null
    private var openFor: ArtTarget? = null
    private var ws: WebSocket? = null
    private var ready = CompletableDeferred<Unit>()
    private val waiters = mutableListOf<Waiter>()
    private val lock = Any()

    /** Opens the channel if needed; replies arrive once the TV reports ready. */
    fun ensureConnected() {
        val t = target() ?: return
        synchronized(lock) {
            if (ws != null && openFor == t) return
            close()
            if (openFor?.ip != t.ip) client = TvTls.clientFor(t.ip)
            openFor = t
            ready = CompletableDeferred()
            val name = Base64.encodeToString(t.clientName.toByteArray(), Base64.NO_WRAP or Base64.NO_PADDING)
            var url = "wss://${t.ip}:8002/api/v2/channels/com.samsung.art-app?name=$name"
            if (t.token.isNotBlank()) url += "&token=${t.token}"
            ws = client!!.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val msg = JSONObject(text)
                        when (msg.optString("event")) {
                            "ms.channel.connect" ->
                                msg.optJSONObject("data")?.optString("token")
                                    ?.takeIf { it.isNotBlank() }?.let(onToken)
                            "ms.channel.ready" -> {
                                synchronized(lock) { ready.complete(Unit) }
                                onEvent("ready", JSONObject())
                            }
                            "d2d_service_message" -> dispatch(JSONObject(msg.optString("data")))
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dropped(webSocket)
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dropped(webSocket)
            })
        }
    }

    private fun dispatch(payload: JSONObject) {
        val event = payload.optString("event")
        if (event == "error") {
            val failedId = runCatching { JSONObject(payload.optString("request_data")).optString("id") }.getOrDefault("")
            val code = payload.optString("error_code")
            synchronized(lock) { waiters.filter { it.id == failedId } }
                .forEach { it.reply.completeExceptionally(ArtException("The TV refused this (error $code)")) }
            return
        }
        synchronized(lock) { waiters.filter { it.matches(payload) } }
            .forEach { it.reply.complete(payload) }
        onEvent(event, payload)
    }

    private fun dropped(socket: WebSocket) {
        val failed: List<Waiter>
        synchronized(lock) {
            if (ws !== socket) return
            ws = null
            ready.completeExceptionally(ArtException("The TV closed the art connection"))
            failed = waiters.toList()
        }
        failed.forEach { it.reply.completeExceptionally(ArtException("The TV closed the art connection")) }
    }

    fun disconnect() {
        synchronized(lock) { close() }
    }

    private fun close() {
        ws?.close(1000, null)
        ws = null
        ready.completeExceptionally(ArtException("Disconnected"))
        waiters.toList().forEach { it.reply.completeExceptionally(ArtException("Disconnected")) }
    }

    private suspend fun awaitReady() {
        ensureConnected()
        val signal = synchronized(lock) { ready }
        withTimeoutOrNull(6000) { signal.await() } ?: throw ArtException("The TV's art service did not answer")
    }

    private fun emit(inner: JSONObject) {
        val outer = JSONObject()
            .put("method", "ms.channel.emit")
            .put("params", JSONObject()
                .put("event", "art_app_request")
                .put("to", "host")
                .put("data", inner.toString()))
        val sent = synchronized(lock) { ws?.send(outer.toString()) } ?: false
        if (!sent) throw ArtException("Not connected to the TV")
    }

    private fun body(request: String, id: String, params: Map<String, Any?>): JSONObject {
        val o = JSONObject().put("request", request).put("id", id).put("request_id", id)
        params.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        return o
    }

    private fun waiter(id: String, event: String?): Waiter = Waiter(
        id = id,
        matches = { p ->
            if (event != null) p.optString("event") == event
            else p.optString("request_id").ifBlank { p.optString("id") } == id
        },
    ).also { synchronized(lock) { waiters.add(it) } }

    private suspend fun Waiter.get(timeoutMs: Long): JSONObject = try {
        withTimeoutOrNull(timeoutMs) { reply.await() } ?: throw ArtException("The TV did not answer")
    } finally {
        synchronized(lock) { waiters.remove(this) }
    }

    /** Sends a request without waiting for anything back. */
    fun post(request: String, params: Map<String, Any?> = emptyMap()) {
        if (synchronized(lock) { !ready.isCompleted || ws == null }) return
        runCatching { emit(body(request, UUID.randomUUID().toString(), params)) }
    }

    /**
     * Sends a request and returns the reply carrying its id, or, when
     * [replyEvent] is given, the next reply of that kind.
     */
    suspend fun request(
        request: String,
        params: Map<String, Any?> = emptyMap(),
        replyEvent: String? = null,
        timeoutMs: Long = 8000,
    ): JSONObject {
        awaitReady()
        val id = UUID.randomUUID().toString()
        val w = waiter(id, replyEvent)
        emit(body(request, id, params))
        return w.get(timeoutMs)
    }

    private fun connInfo(id: String) = JSONObject()
        .put("d2d_mode", "socket")
        .put("connection_id", Random.nextLong(4L * 1024 * 1024 * 1024))
        .put("id", id)

    private fun connInfoOf(payload: JSONObject): JSONObject =
        payload.optJSONObject("conn_info") ?: JSONObject(payload.getString("conn_info"))

    private fun socket(info: JSONObject) = TvTls.socketTo(
        tvIp = openFor?.ip ?: throw ArtException("Disconnected"),
        ip = info.getString("ip"),
        port = info.getString("port").toInt(),
        secured = info.optBoolean("secured"),
        timeoutMs = 15000,
    )

    /**
     * Firmwares differ: art API 2.03 answers only the single-picture request
     * (the list form fails with error -1), others only the list form.
     */
    suspend fun thumbnail(contentId: String): ByteArray = try {
        picture("get_thumbnail", mapOf("content_id" to contentId))
    } catch (single: ArtException) {
        picture(
            "get_thumbnail_list",
            mapOf("content_id_list" to JSONArray().put(JSONObject().put("content_id", contentId))),
        )
    }

    private suspend fun picture(request: String, params: Map<String, Any?>): ByteArray {
        awaitReady()
        val id = UUID.randomUUID().toString()
        val w = waiter(id, null)
        emit(body(request, id, params + ("conn_info" to connInfo(id))))
        val info = connInfoOf(w.get(8000))
        return withContext(Dispatchers.IO) {
            socket(info).use { s ->
                val input = DataInputStream(s.getInputStream())
                val header = ByteArray(boundedLength(input.readInt(), 64 * 1024)).also(input::readFully)
                val length = JSONObject(String(header)).getInt("fileLength")
                ByteArray(boundedLength(length, MAX_THUMBNAIL)).also(input::readFully)
            }
        }
    }

    /** Stores a JPEG on the TV and returns its content id. */
    suspend fun upload(jpeg: ByteArray, matte: String, date: String): String {
        awaitReady()
        val id = UUID.randomUUID().toString()
        val readyReply = waiter(id, "ready_to_use")
        val added = waiter(id, "image_added")
        try {
            emit(body("send_image", id, mapOf(
                "file_type" to "jpg",
                "file_size" to jpeg.size,
                "image_date" to date,
                "matte_id" to matte,
                "portrait_matte_id" to matte,
                "conn_info" to connInfo(id),
            )))
            val info = connInfoOf(readyReply.get(15000))
            withContext(Dispatchers.IO) {
                socket(info).use { s ->
                    val header = JSONObject()
                        .put("num", 0)
                        .put("total", 1)
                        .put("fileLength", jpeg.size)
                        .put("fileName", "image")
                        .put("fileType", "jpg")
                        .put("secKey", info.getString("key"))
                        .put("version", "0.0.1")
                        .toString().toByteArray()
                    DataOutputStream(s.getOutputStream()).run {
                        writeInt(header.size)
                        write(header)
                        write(jpeg)
                        flush()
                    }
                }
            }
            return added.get(60000).getString("content_id")
        } finally {
            synchronized(lock) { waiters.removeAll { it.id == id } }
        }
    }

    /** Sizes come off the network; never allocate whatever they claim. */
    private fun boundedLength(length: Int, max: Int): Int {
        if (length < 0 || length > max) throw ArtException("The TV sent an implausible file size")
        return length
    }

    private companion object {
        const val MAX_THUMBNAIL = 8 * 1024 * 1024
    }
}
