package com.marvinformatics.frameremote.tv

data class Playback(
    /** PLAYING, PAUSED_PLAYBACK, TRANSITIONING, STOPPED or NO_MEDIA_PRESENT. */
    val state: String,
    val positionSeconds: Int,
    val durationSeconds: Int,
)

enum class MediaKind(val upnpClass: String) {
    VIDEO("object.item.videoItem"),
    PHOTO("object.item.imageItem.photo"),
    AUDIO("object.item.audioItem.musicTrack"),
}

/** UPnP AVTransport on port 9197: the TV fetches a URL and plays it. */
class AvTransport(private val upnp: Upnp) {

    private suspend fun call(ip: String, action: String, args: String = ""): String? =
        upnp.soap(ip, "AVTransport", "AVTransport1", action, "<InstanceID>0</InstanceID>$args")

    suspend fun play(ip: String, url: String, title: String, mime: String, kind: MediaKind): Boolean {
        // A previous item must be stopped before a new one is accepted.
        call(ip, "Stop")
        val didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${escape(title)}</dc:title>" +
            "<upnp:class>${kind.upnpClass}</upnp:class>" +
            "<res protocolInfo=\"http-get:*:${escape(mime)}:$DLNA_FEATURES\">${escape(url)}</res>" +
            "</item></DIDL-Lite>"
        val set = call(
            ip,
            "SetAVTransportURI",
            "<CurrentURI>${escape(url)}</CurrentURI><CurrentURIMetaData>${escape(didl)}</CurrentURIMetaData>",
        )
        return set != null && resume(ip)
    }

    suspend fun resume(ip: String) = call(ip, "Play", "<Speed>1</Speed>") != null

    suspend fun pause(ip: String) = call(ip, "Pause") != null

    suspend fun stop(ip: String) = call(ip, "Stop") != null

    suspend fun seek(ip: String, seconds: Int): Boolean {
        val at = "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        return call(ip, "Seek", "<Unit>REL_TIME</Unit><Target>$at</Target>") != null
    }

    suspend fun playback(ip: String): Playback? {
        val state = call(ip, "GetTransportInfo")?.let { tag(it, "CurrentTransportState") } ?: return null
        val position = call(ip, "GetPositionInfo")
        return Playback(
            state = state,
            positionSeconds = seconds(position?.let { tag(it, "RelTime") }),
            durationSeconds = seconds(position?.let { tag(it, "TrackDuration") }),
        )
    }

    private fun tag(xml: String, name: String) = Regex("<$name>([^<]*)").find(xml)?.groupValues?.get(1)

    private fun seconds(clock: String?): Int =
        clock?.substringBefore('.')?.split(':')?.fold(0) { total, part -> total * 60 + (part.toIntOrNull() ?: 0) } ?: 0

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
    }
}
