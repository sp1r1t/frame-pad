package com.marvinformatics.frameremote.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.marvinformatics.frameremote.data.TvApp
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed interface AppLookup {
    data class Found(val app: TvApp) : AppLookup
    data object Missing : AppLookup
    /** The TV did not give a usable answer; says nothing about the app. */
    data object Unknown : AppLookup
}

data class DeviceInfo(
    val name: String,
    val modelName: String,
    val powerState: String,
    val wifiMac: String,
    val tokenAuthSupport: Boolean,
)

/**
 * Samsung Tizen REST API on port 8001. Unauthenticated on-LAN endpoints.
 *
 * Firmware quirk (API 2.0.25): the applications *list* endpoint is 404, but
 * per-app GET (status) and POST (launch) both work.
 */
class RestApi {

    /** Message from the most recent failed call; null after a success. */
    @Volatile
    var lastError: String? = null
        private set

    private val client = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    suspend fun deviceInfo(ip: String): DeviceInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("http://$ip:8001/api/v2/").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastError = "HTTP ${resp.code}"
                    return@runCatching null
                }
                val device = JSONObject(resp.body!!.string()).getJSONObject("device")
                DeviceInfo(
                    name = device.optString("name").replace("&quot;", "\""),
                    modelName = device.optString("modelName"),
                    powerState = device.optString("PowerState", "unknown"),
                    wifiMac = device.optString("wifiMac"),
                    tokenAuthSupport = device.optString("TokenAuthSupport") == "true",
                ).also { lastError = null }
            }
        }.onFailure { lastError = it.message ?: it.javaClass.simpleName }.getOrNull()
    }

    /**
     * Foreground state of one app. Keys off "visible", NOT "running" — apps
     * stay running:true loaded in the background, so running would light
     * every button permanently. Returns null on any error or timeout: this
     * feeds a purely decorative highlight, so failures must stay silent and
     * must not disturb [lastError] (which diagnostics reads).
     */
    suspend fun appVisible(ip: String, appId: String): Boolean? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("http://$ip:8001/api/v2/applications/$appId").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                JSONObject(resp.body!!.string()).optBoolean("visible")
            }
        }.getOrNull()
    }

    /** Asks whether one app id is installed, and under which name. */
    suspend fun lookupApp(ip: String, appId: String): AppLookup = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("http://$ip:8001/api/v2/applications/$appId").build()
            client.newCall(req).execute().use { resp ->
                when {
                    resp.code == 404 -> AppLookup.Missing
                    !resp.isSuccessful -> AppLookup.Unknown
                    else -> {
                        val name = JSONObject(resp.body!!.string()).optString("name")
                        if (name.isBlank()) AppLookup.Unknown else AppLookup.Found(TvApp(appId, name))
                    }
                }
            }
        }.getOrDefault(AppLookup.Unknown)
    }

    suspend fun closeApp(ip: String, appId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("http://$ip:8001/api/v2/applications/$appId").delete().build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /** Launch an app by Tizen id. Returns true when the TV acknowledged. */
    suspend fun launchApp(ip: String, appId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("http://$ip:8001/api/v2/applications/$appId")
                .post(ByteArray(0).toRequestBody(null))
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}
