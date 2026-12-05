package com.marvinformatics.frameremote.data

import org.json.JSONArray
import org.json.JSONObject

/** One app on the TV. [deepLink] selects the launch action over the WebSocket. */
data class TvApp(
    val id: String,
    val name: String,
    val deepLink: Boolean = false,
) {
    companion object {
        /** Ids end up in request paths, so only the characters Tizen ids use. */
        private val ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{2,63}")

        fun isValidId(id: String): Boolean = ID.matches(id)

        fun listToJson(apps: List<TvApp>): String = JSONArray().apply {
            apps.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("deepLink", it.deepLink)) }
        }.toString()

        fun listFromJson(json: String?): List<TvApp> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                (0 until array.length()).map { i ->
                    val o = array.getJSONObject(i)
                    TvApp(o.getString("id"), o.getString("name"), o.optBoolean("deepLink"))
                }
            }.getOrDefault(emptyList())
        }
    }
}
