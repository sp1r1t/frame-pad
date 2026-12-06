package com.marvinformatics.frameremote.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

/** One video as a YouTube address names it. */
data class YouTubeVideo(val id: String, val startSeconds: Int = 0) {

    companion object {
        private val ID = Regex("[A-Za-z0-9_-]{11}")

        /** Null when the address is not a single YouTube video. */
        fun parse(url: String): YouTubeVideo? {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
            val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("music.") ?: return null
            val path = uri.path.orEmpty().trim('/').split('/')
            val query = uri.rawQuery.orEmpty().split('&')
                .mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                .toMap()
            val id = when (host) {
                "youtu.be" -> path.first()
                "youtube.com" -> when (path.first()) {
                    "watch" -> query["v"]
                    "shorts", "live", "embed" -> path.getOrNull(1)
                    else -> null
                }
                else -> null
            }
            if (id == null || !ID.matches(id)) return null
            return YouTubeVideo(id, seconds(query["t"] ?: query["start"]))
        }

        /** "90", "90s" or "1m30s". */
        private fun seconds(value: String?): Int {
            if (value == null) return 0
            value.toIntOrNull()?.let { return it }
            val match = Regex("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?").matchEntire(value) ?: return 0
            val (h, m, s) = match.destructured
            return (h.toIntOrNull() ?: 0) * 3600 + (m.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0)
        }
    }
}

/** The values YouTube's replies carry, which are not all plain JSON. */
internal object LoungeReplies {
    fun screenId(dialStatus: String) = find(dialStatus, "<screenId>([^<]+)</screenId>")
    fun loungeToken(reply: String) = find(reply, "\"loungeToken\"\\s*:\\s*\"([^\"]+)\"")
    fun sessionId(bind: String) = find(bind, "\"c\",\\s*\"([^\"]+)\"")
    fun gsessionId(bind: String) = find(bind, "\"S\",\\s*\"([^\"]+)\"")
    private fun find(text: String, pattern: String) = Regex(pattern).find(text)?.groupValues?.get(1)
}

/**
 * Starts a video in the TV's YouTube app the way the cast button does.
 * DIAL on the TV (port 8080) opens the app, which then publishes a screen id;
 * the video itself is sent to that screen through youtube.com. This is the one
 * thing this app does over the internet: the TV ignores a video named in the
 * DIAL request alone.
 */
class YouTubeCast {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /** [restart] closes the TV's YouTube app, for when it publishes no screen. */
    suspend fun play(ip: String, video: YouTubeVideo, restart: suspend () -> Unit) = withContext(Dispatchers.IO) {
        launch(ip)
        val screen = awaitScreen(ip) ?: run {
            restart()
            delay(2000)
            launch(ip)
            awaitScreen(ip)
        } ?: error("YouTube on the TV did not get ready")
        try {
            send(screen, video)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error("YouTube could not send the video to the TV: ${e.message}")
        }
    }

    private fun dial(ip: String, path: String) = Request.Builder()
        .url("http://$ip:8080/ws/$path")
        // Without this origin the TV answers 403.
        .header("Origin", ORIGIN)

    private fun launch(ip: String) {
        val request = dial(ip, "app/YouTube")
            .post(ByteArray(0).toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use {
            if (!it.isSuccessful) error("The TV would not open YouTube (HTTP ${it.code})")
        }
    }

    private suspend fun awaitScreen(ip: String): String? {
        repeat(12) {
            delay(1000)
            val status = runCatching {
                client.newCall(dial(ip, "apps/YouTube").build()).execute().use { it.body!!.string() }
            }.getOrNull()
            status?.let(LoungeReplies::screenId)?.let { return it }
        }
        return null
    }

    private fun send(screen: String, video: YouTubeVideo) {
        val tokens = post(LOUNGE + "pairing/get_lounge_token_batch", mapOf("screen_ids" to screen))
        val token = LoungeReplies.loungeToken(tokens) ?: error("no token")
        val bind = LOUNGE + "bc/bind"
        val session = post(
            bind.toHttpUrl().newBuilder()
                .addQueryParameter("RID", "0")
                .addQueryParameter("VER", "8")
                .addQueryParameter("CVER", "1")
                .toString(),
            mapOf(
                "device" to "REMOTE_CONTROL",
                "id" to UUID.randomUUID().toString(),
                "name" to "Frame Pad",
                "mdx-version" to "3",
                "pairing_type" to "cast",
                "app" to "android-phone-13.14.55",
            ),
            token,
        )
        post(
            bind.toHttpUrl().newBuilder()
                .addQueryParameter("SID", LoungeReplies.sessionId(session) ?: error("no session"))
                .addQueryParameter("gsessionid", LoungeReplies.gsessionId(session) ?: error("no session"))
                .addQueryParameter("RID", "1")
                .addQueryParameter("VER", "8")
                .addQueryParameter("CVER", "1")
                .toString(),
            mapOf(
                "count" to "1",
                "req0__sc" to "setPlaylist",
                "req0_videoId" to video.id,
                "req0_listId" to "",
                "req0_currentTime" to video.startSeconds.toString(),
                "req0_currentIndex" to "-1",
                "req0_audioOnly" to "false",
            ),
            token,
        )
    }

    private fun post(url: String, form: Map<String, String>, token: String? = null): String {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val request = Request.Builder().url(url).header("Origin", ORIGIN).post(body)
        if (token != null) request.header("X-YouTube-LoungeId-Token", token)
        return client.newCall(request.build()).execute().use {
            if (!it.isSuccessful) error("HTTP ${it.code}")
            it.body!!.string()
        }
    }

    private companion object {
        const val ORIGIN = "https://www.youtube.com"
        const val LOUNGE = "$ORIGIN/api/lounge/"
    }
}
