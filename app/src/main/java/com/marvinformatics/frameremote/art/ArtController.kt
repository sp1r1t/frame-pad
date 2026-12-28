package com.marvinformatics.frameremote.art

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.marvinformatics.frameremote.tv.ArtClient
import com.marvinformatics.frameremote.tv.ArtTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MY_PHOTOS = "MY-C0002"
private const val FAVOURITES = "MY-C0004"

data class ArtItem(
    val id: String,
    val matte: String,
    val mine: Boolean,
    val favourite: Boolean,
)

data class Level(val value: Int, val min: Int, val max: Int)

data class ArtUi(
    val loading: Boolean = false,
    val items: List<ArtItem> = emptyList(),
    val thumbs: Map<String, ImageBitmap> = emptyMap(),
    val currentId: String? = null,
    val brightness: Level? = null,
    val colorTone: Level? = null,
    val matteTypes: List<String> = emptyList(),
    val matteColors: List<String> = emptyList(),
    val filters: List<String> = emptyList(),
    /** Minutes between pictures as the TV writes it, "off" when not rotating. */
    val rotation: String? = null,
    val shuffle: Boolean = true,
    /** What is being done right now, for the progress line. */
    val busy: String? = null,
    val error: String? = null,
)

/** Everything the Art screen does, over the TV's art channel. */
class ArtController(
    private val context: Context,
    private val scope: CoroutineScope,
    target: () -> ArtTarget?,
    private val onArtMode: (Boolean) -> Unit,
    private val onArtwork: (ImageBitmap) -> Unit,
    private val artModeOn: () -> Boolean,
    private val toast: (String) -> Unit,
    onToken: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(ArtUi())
    val state: StateFlow<ArtUi> = _state
    private val client = ArtClient(target, ::onEvent, onToken)
    private val thumbPermits = Semaphore(2)
    private val requested = mutableSetOf<String>()
    private var previewId: String? = null

    private fun onEvent(event: String, payload: JSONObject) {
        val value = payload.optString("value")
        when {
            event == "ready" -> poll()
            event.contains("artmode") && (value == "on" || value == "off") -> onArtMode(value == "on")
            event == "current_artwork" || event == "get_current_artwork" || event == "image_selected" ->
                payload.optString("content_id").takeIf { it.isNotBlank() }?.let(::showPreview)
        }
    }

    /** Keeps the remote's art state and preview fresh. */
    fun poll() {
        client.ensureConnected()
        client.post("get_artmode_status")
        client.post("get_current_artwork")
    }

    fun disconnect() = client.disconnect()

    /** Forgets everything about a TV the app no longer talks to. */
    fun reset() {
        client.disconnect()
        requested.clear()
        previewId = null
        _state.value = ArtUi()
    }

    private fun showPreview(id: String) {
        _state.update { it.copy(currentId = id) }
        if (id == previewId) return
        previewId = id
        scope.launch {
            val picture = fetch(id)
            if (picture == null) previewId = null else onArtwork(picture)
        }
    }

    private suspend fun fetch(id: String): ImageBitmap? = try {
        val bytes = thumbPermits.withPermit { client.thumbnail(id) }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun loadThumb(id: String) {
        if (!requested.add(id)) return
        scope.launch {
            val picture = fetch(id)
            if (picture == null) requested.remove(id)
            else _state.update { it.copy(thumbs = it.thumbs + (id to picture)) }
        }
    }

    /** Runs one user action, reporting its failure instead of swallowing it. */
    private fun act(label: String?, userAction: Boolean = true, block: suspend () -> Unit) {
        scope.launch {
            if (userAction) _state.update { it.copy(busy = label ?: it.busy, error = null) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                _state.update { it.copy(error = message) }
                toast(message)
            } finally {
                if (label != null) _state.update { it.copy(busy = null) }
            }
        }
    }

    fun refresh() = act(null, userAction = false) {
        _state.update { it.copy(loading = true) }
        try {
            loadContent()
            optional { level("get_brightness") }?.let { l -> _state.update { it.copy(brightness = l) } }
            optional { level("get_color_temperature") }?.let { l -> _state.update { it.copy(colorTone = l) } }
            optional { client.request("get_matte_list") }?.let { r ->
                _state.update {
                    it.copy(
                        matteTypes = names(r.optString("matte_type_list").ifBlank { r.optString("matte_list") }, "matte_type"),
                        matteColors = names(r.optString("matte_color_list"), "color"),
                    )
                }
            }
            optional { client.request("get_photo_filter_list") }?.let { r ->
                _state.update { it.copy(filters = names(r.optString("filter_list"), "filter_id")) }
            }
            optional { client.request("get_auto_rotation_status") }?.let { r ->
                _state.update {
                    it.copy(
                        rotation = r.optString("value").ifBlank { null },
                        shuffle = r.optString("type") != "slideshow",
                    )
                }
            }
            poll()
        } finally {
            _state.update { it.copy(loading = false) }
        }
    }

    /** A feature this firmware lacks just stays hidden. */
    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun loadContent() {
        val reply = client.request("get_content_list", mapOf("category" to null), timeoutMs = 15000)
        val list = objects(reply.getString("content_list"))
        val favourites = list.filter { it.optString("category_id") == FAVOURITES }.map { it.optString("content_id") }.toSet()
        val items = list.distinctBy { it.optString("content_id") }.map { o ->
            val id = o.optString("content_id")
            ArtItem(
                id = id,
                matte = o.optString("matte_id", "none"),
                mine = id.startsWith("MY"),
                favourite = id in favourites,
            )
        }
        _state.update { it.copy(items = items) }
    }

    private suspend fun level(request: String): Level {
        val r = client.request(request)
        return Level(r.getString("value").toInt(), r.getString("min").toInt(), r.getString("max").toInt())
    }

    private fun objects(json: String): List<JSONObject> {
        if (json.isBlank()) return emptyList()
        val array = JSONArray(json)
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    private fun names(json: String, key: String) = objects(json).map { it.optString(key) }.filter { it.isNotBlank() }

    fun setArtMode(on: Boolean) = act(null) {
        client.request("set_artmode_status", mapOf("value" to if (on) "on" else "off"))
        client.post("get_artmode_status")
    }

    /** Picking a picture must not pull the TV out of what is being watched. */
    fun select(id: String, show: Boolean = artModeOn()) = act(null) {
        client.request("select_image", mapOf("category_id" to null, "content_id" to id, "show" to show))
        showPreview(id)
        toast(if (show) "Showing it on the TV" else "Selected for Art Mode")
    }

    fun upload(uri: Uri, fill: Boolean) = act("Uploading to the Frame…") {
        val jpeg = Pictures.jpeg(context, uri, fill)
        val date = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
        val id = client.upload(jpeg, if (fill) "none" else "shadowbox_polar", date)
        loadContent()
        client.request("select_image", mapOf("category_id" to null, "content_id" to id, "show" to artModeOn()))
        showPreview(id)
        toast("Uploaded to the Frame")
    }

    fun delete(id: String) = act("Deleting…") {
        client.request("delete_image_list", mapOf("content_id_list" to JSONArray().put(JSONObject().put("content_id", id))))
        loadContent()
    }

    fun setFavourite(id: String, on: Boolean) = act(null) {
        client.request(
            "change_favorite",
            mapOf("content_id" to id, "status" to if (on) "on" else "off"),
            replyEvent = "favorite_changed",
        )
        loadContent()
    }

    fun setMatte(id: String, matte: String) = act(null) {
        client.request("change_matte", mapOf("content_id" to id, "matte_id" to matte))
        loadContent()
        refetch(id)
    }

    fun setFilter(id: String, filter: String) = act(null) {
        client.request("set_photo_filter", mapOf("content_id" to id, "filter_id" to filter))
        refetch(id)
    }

    private fun refetch(id: String) {
        requested.remove(id)
        if (previewId == id) previewId = null
        loadThumb(id)
    }

    fun setBrightness(value: Int) = act(null) {
        client.request("set_brightness", mapOf("value" to value))
        _state.update { it.copy(brightness = it.brightness?.copy(value = value)) }
    }

    fun setColorTone(value: Int) = act(null) {
        client.request("set_color_temperature", mapOf("value" to value))
        _state.update { it.copy(colorTone = it.colorTone?.copy(value = value)) }
    }

    /** Rotates through the user's own photos every [minutes]; "off" stops. */
    fun setRotation(minutes: String, shuffle: Boolean) = act(null) {
        client.request(
            "set_auto_rotation_status",
            mapOf(
                "value" to minutes,
                "category_id" to MY_PHOTOS,
                "type" to if (shuffle) "shuffleslideshow" else "slideshow",
            ),
        )
        _state.update { it.copy(rotation = minutes, shuffle = shuffle) }
    }

    fun setMotionTimer(value: String) = act(null) {
        client.request("set_motion_timer", mapOf("value" to value))
        toast("Motion timer set")
    }

    fun setMotionSensitivity(value: String) = act(null) {
        client.request("set_motion_sensitivity", mapOf("value" to value))
        toast("Motion sensitivity set")
    }

    fun setBrightnessSensor(on: Boolean) = act(null) {
        client.request("set_brightness_sensor_setting", mapOf("value" to if (on) "on" else "off"))
        toast(if (on) "Brightness sensor on" else "Brightness sensor off")
    }
}
