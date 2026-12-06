package com.marvinformatics.frameremote.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Airplay
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.marvinformatics.frameremote.data.TvApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The TV hands out no icons. An app gets the picture bundled for its id (see
 * scripts/fetch-app-icons.py), else the icon of the app with the same name on
 * this phone.
 */
class PhoneIcons(
    private val byLabel: Map<String, ImageBitmap>,
    private val byId: Map<String, ImageBitmap> = emptyMap(),
) {

    fun forApp(app: TvApp): ImageBitmap? = byId[app.id] ?: byName(app.name)

    private fun byName(tvName: String): ImageBitmap? {
        // "Spotify – Musik und Podcasts" and "simpli | Fernsehen" are named by their first part.
        val names = listOf(tvName, tvName.split('–', '|', ':').first(), tvName.substringBefore(" - "))
            .map(::normalize)
            .filter { it.isNotEmpty() && it !in Generic }
            .distinct()
        names.forEach { name -> byLabel[name]?.let { return it } }
        return names.firstNotNullOfOrNull { name ->
            byLabel.entries.firstOrNull { (label, _) ->
                minOf(label.length, name.length) >= 5 && (label.startsWith(name) || name.startsWith(label))
            }?.value
        }
    }

    companion object {
        /** Names every phone has an unrelated app for. */
        private val Generic = setOf("browser", "gallery", "camera", "internet")

        private fun normalize(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

        @Volatile
        private var cached: PhoneIcons? = null

        fun cachedOrEmpty() = cached ?: PhoneIcons(emptyMap())

        private fun bundled(context: Context): Map<String, ImageBitmap> =
            context.assets.list(BUNDLED).orEmpty().mapNotNull { file ->
                runCatching {
                    context.assets.open("$BUNDLED/$file").use(BitmapFactory::decodeStream)
                }.getOrNull()?.let { file.removeSuffix(".png") to it.asImageBitmap() }
            }.toMap()

        private const val BUNDLED = "appicons"

        suspend fun load(context: Context): PhoneIcons = cached ?: withContext(Dispatchers.IO) {
            val packages = context.packageManager
            val launchers = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val icons = HashMap<String, ImageBitmap>()
            packages.queryIntentActivities(launchers, 0).forEach { info ->
                if (info.activityInfo.packageName == context.packageName) return@forEach
                runCatching {
                    val label = normalize(info.loadLabel(packages).toString())
                    if (label.isNotEmpty()) icons.getOrPut(label) { info.loadIcon(packages).toBitmap(128, 128).asImageBitmap() }
                }
            }
            PhoneIcons(icons, bundled(context)).also { cached = it }
        }
    }
}

@Composable
fun rememberPhoneIcons(): PhoneIcons {
    val context = LocalContext.current.applicationContext
    val icons by produceState(PhoneIcons.cachedOrEmpty()) { value = PhoneIcons.load(context) }
    return icons
}

/** Symbols for the TV's own apps, which have no logo to borrow. */
private val Symbols: Map<String, ImageVector> = mapOf(
    "3202010022079" to Icons.Filled.Public, // Browser
    "3201710015037" to Icons.Filled.PhotoLibrary, // Gallery
    "3201808016735" to Icons.Filled.Airplay, // Apple AirPlay
    "3202009021877" to Icons.Filled.Security, // Security Center
    "3202006020992" to Icons.Filled.LiveTv, // Samsung TV Plus
)

/** The app's picture, else a symbol or its initial. */
@Composable
fun AppIcon(app: TvApp, icon: ImageBitmap?, size: Dp) {
    val shape = RoundedCornerShape(10.dp)
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size).clip(shape))
        return
    }
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        val symbol = Symbols[app.id]
        if (symbol != null) {
            Icon(symbol, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(size * 0.66f))
        } else {
            Text(
                app.name.take(1).uppercase(),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
