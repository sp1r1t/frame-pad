package com.marvinformatics.frameremote.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.marvinformatics.frameremote.TvViewModel
import com.marvinformatics.frameremote.cast.CastUi

/** Plays photos, videos, music or web links on the TV. */
@Composable
fun CastScreen(vm: TvViewModel, onClose: () -> Unit) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(vm.cast::castFile)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm.cast::castFile)
    }
    // Only for the "casting" notification; casting works without it.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle("Cast", onClose)
        NowPlaying(vm, cast)
        Button(
            onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Photo or video") }
        Button(
            onClick = { files.launch(arrayOf("audio/*", "video/*", "image/*")) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Music or file") }
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = link,
            onValueChange = { link = it.trim() },
            label = { Text("YouTube or media file link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { vm.cast.castLink(link) }, enabled = link.startsWith("http")) { Text("Play on TV") }
        Text(
            "You can also use Share in any app and pick Frame Pad. Files stream from this phone, " +
                "so keep it on the same Wi-Fi while they play.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NowPlaying(vm: TvViewModel, cast: CastUi) {
    if (cast.title == null && !cast.starting && cast.error == null && cast.note == null) return
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            when {
                cast.starting -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Sending to the TV…")
                }
                cast.error != null -> Text(cast.error, color = MaterialTheme.colorScheme.error)
                cast.note != null -> Text(cast.note)
                else -> {
                    Text(cast.title.orEmpty(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (cast.duration > 0) {
                        var drag by remember { mutableStateOf<Float?>(null) }
                        Slider(
                            value = drag ?: cast.position.toFloat().coerceAtMost(cast.duration.toFloat()),
                            onValueChange = { drag = it },
                            onValueChangeFinished = { drag?.let { vm.cast.seek(it.toInt()) }; drag = null },
                            valueRange = 0f..cast.duration.toFloat(),
                        )
                        Text("${clock(cast.position)} / ${clock(cast.duration)}", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalIconButton(onClick = { vm.cast.togglePlay() }) {
                            Icon(
                                if (cast.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (cast.playing) "Pause" else "Play",
                            )
                        }
                        FilledTonalIconButton(onClick = { vm.cast.stop() }) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop casting")
                        }
                    }
                }
            }
        }
    }
}

private fun clock(seconds: Int) =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
fun ScreenTitle(title: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}
