package com.marvinformatics.frameremote.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.marvinformatics.frameremote.art.Pictures
import com.marvinformatics.frameremote.tv.AvTransport
import com.marvinformatics.frameremote.tv.RestApi
import com.marvinformatics.frameremote.tv.YouTubeCast
import com.marvinformatics.frameremote.tv.YouTubeVideo
import com.marvinformatics.frameremote.tv.MediaKind
import com.marvinformatics.frameremote.tv.Upnp
import com.marvinformatics.frameremote.tv.WifiNet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.InetAddress

data class CastUi(
    /** What was sent to the TV, null when nothing was. */
    val title: String? = null,
    val starting: Boolean = false,
    val playing: Boolean = false,
    val position: Int = 0,
    val duration: Int = 0,
    val error: String? = null,
    /** What happened, when there is nothing here to control. */
    val note: String? = null,
)

private const val YOUTUBE_APP_ID = "111299001912"

/** Sends files from this phone, or web links, to the TV's media player. */
class CastController(
    private val context: Context,
    private val scope: CoroutineScope,
    upnp: Upnp,
    private val tvIp: () -> String?,
) {
    private val av = AvTransport(upnp)
    private val youTube = YouTubeCast()
    private val rest = RestApi()
    private val _state = MutableStateFlow(CastUi())
    val state: StateFlow<CastUi> = _state
    private var watch: Job? = null

    fun castFile(uri: Uri) = start { ip ->
        val resolver = context.contentResolver
        val name = withContext(Dispatchers.IO) {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } ?: uri.lastPathSegment ?: "Media"
        var mime = resolver.getType(uri) ?: mimeOf(name) ?: error("Unknown kind of file")
        val kind = kindOf(mime) ?: error("The TV plays video, music and photos only")
        val hosted: Hosted
        if (kind == MediaKind.PHOTO) {
            // Phone formats such as HEIC are unknown to the TV; send a JPEG.
            val file = File(context.cacheDir, "cast.jpg")
            val bytes = Pictures.jpeg(context, uri, fill = false)
            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
            mime = "image/jpeg"
            hosted = Hosted(mime, file.length()) { FileInputStream(file) }
        } else {
            val size = withContext(Dispatchers.IO) { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } } ?: -1L
            if (size > 0) {
                hosted = Hosted(mime, size) {
                    val descriptor = resolver.openFileDescriptor(uri, "r") ?: error("The file is gone")
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor)
                }
            } else {
                val file = File(context.cacheDir, "cast.bin")
                withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)!!.use { input -> file.outputStream().use(input::copyTo) }
                }
                hosted = Hosted(mime, file.length()) { FileInputStream(file) }
            }
        }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
        val url = MediaHost.serve(phoneAddress(), ip, extension, hosted)
        CastService.start(context, name)
        send(ip, url, name, mime, kind)
    }

    /** A YouTube address plays in the TV's own app; anything else must be a media file. */
    fun castLink(url: String) = start { ip ->
        stopSharing()
        val video = YouTubeVideo.parse(url)
        if (video != null) {
            youTube.play(ip, video) { rest.closeApp(ip, YOUTUBE_APP_ID) }
            _state.value = CastUi(note = "Playing in YouTube on the TV")
            return@start
        }
        val path = Uri.parse(url).lastPathSegment ?: url
        val mime = mimeOf(path) ?: "video/mp4"
        if (kindOf(mime) == null) error("That is a web page. Only YouTube links and direct video, music or picture files play.")
        send(ip, url, path, mime, kindOf(mime) ?: MediaKind.VIDEO)
    }

    private suspend fun send(ip: String, url: String, title: String, mime: String, kind: MediaKind) {
        if (!av.play(ip, url, title, mime, kind)) {
            stopSharing()
            error("The TV would not play this")
        }
        _state.update { CastUi(title = title, playing = true) }
        follow()
    }

    private fun start(block: suspend (ip: String) -> Unit) {
        scope.launch {
            val ip = tvIp() ?: return@launch
            watch?.cancel()
            _state.value = CastUi(starting = true)
            try {
                block(ip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = CastUi(error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun follow() {
        watch?.cancel()
        watch = scope.launch {
            while (true) {
                delay(1000)
                val ip = tvIp() ?: continue
                val now = av.playback(ip) ?: continue
                _state.update {
                    it.copy(
                        playing = now.state == "PLAYING" || now.state == "TRANSITIONING",
                        position = now.positionSeconds,
                        duration = now.durationSeconds,
                    )
                }
            }
        }
    }

    fun togglePlay() {
        scope.launch {
            val ip = tvIp() ?: return@launch
            val ok = if (_state.value.playing) av.pause(ip) else av.resume(ip)
            if (ok) _state.update { it.copy(playing = !it.playing) }
        }
    }

    fun seek(seconds: Int) {
        scope.launch { tvIp()?.let { av.seek(it, seconds) } }
    }

    fun stop() {
        watch?.cancel()
        scope.launch {
            tvIp()?.let { av.stop(it) }
            stopSharing()
            _state.value = CastUi()
        }
    }

    private fun stopSharing() {
        MediaHost.stop()
        CastService.stop(context)
    }

    private fun phoneAddress(): InetAddress {
        val network = WifiNet(context).wifiNetwork() ?: error("Not on Wi-Fi")
        return context.getSystemService(ConnectivityManager::class.java)
            .getLinkProperties(network)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }
            ?: error("The phone has no address on this Wi-Fi")
    }

    private fun mimeOf(name: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())

    private fun kindOf(mime: String): MediaKind? = when {
        mime.startsWith("video/") -> MediaKind.VIDEO
        mime.startsWith("audio/") -> MediaKind.AUDIO
        mime.startsWith("image/") -> MediaKind.PHOTO
        else -> null
    }
}
