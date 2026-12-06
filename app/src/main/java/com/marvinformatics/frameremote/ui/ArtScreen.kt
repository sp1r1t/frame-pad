package com.marvinformatics.frameremote.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.marvinformatics.frameremote.TvViewModel
import com.marvinformatics.frameremote.UiState
import com.marvinformatics.frameremote.art.ArtItem
import com.marvinformatics.frameremote.art.ArtUi
import com.marvinformatics.frameremote.art.Level

private enum class ArtFilter(val label: String) { All("All"), Mine("My photos"), Favourites("Favourites") }

/** The Frame's pictures: browse, show, upload, and how Art Mode behaves. */
@Composable
fun ArtScreen(vm: TvViewModel, state: UiState, onClose: () -> Unit) {
    val art by vm.art.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(ArtFilter.All) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        picked = uri?.toString()
    }
    LaunchedEffect(state.config.ip, state.reachable) { if (state.reachable) vm.art.refresh() }

    val items = art.items.filter {
        when (filter) {
            ArtFilter.All -> true
            ArtFilter.Mine -> it.mine
            ArtFilter.Favourites -> it.favourite
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ScreenTitle("Art", onClose) }
            Text("Art Mode", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            Switch(checked = state.artMode == true, onCheckedChange = vm.art::setArtMode, enabled = state.reachable)
        }
        if (art.loading || art.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        art.busy?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        art.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = art.busy == null,
                        ) { Text("Upload photo") }
                        OutlinedButton(onClick = { settings = !settings }) { Text(if (settings) "Hide settings" else "Settings") }
                    }
                    if (settings) ArtSettings(vm, art)
                    ChipRow(ArtFilter.entries.map { it to it.label }, filter) { filter = it }
                    if (items.isEmpty() && !art.loading) {
                        Text(
                            if (state.reachable) "No pictures here yet." else "Waiting for the TV…",
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
            }
            items(items, key = { it.id }) { item ->
                LaunchedEffect(item.id) { vm.art.loadThumb(item.id) }
                Thumb(art, item, current = item.id == art.currentId) { openId = item.id }
            }
        }
    }
    picked?.let { uri ->
        UploadDialog(
            onDismiss = { picked = null },
            onUpload = { fill -> picked = null; vm.art.upload(android.net.Uri.parse(uri), fill) },
        )
    }
    art.items.firstOrNull { it.id == openId }?.let { item ->
        ArtDetails(vm, art, item, artModeOn = state.artMode == true) { openId = null }
    }
}

@Composable
private fun Thumb(art: ArtUi, item: ArtItem, current: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (current) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClickLabel = "Picture options", onClick = onClick),
    ) {
        art.thumbs[item.id]?.let {
            Image(it, contentDescription = item.id, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (item.favourite) {
            Icon(
                Icons.Filled.Star,
                contentDescription = "Favourite",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
            )
        }
    }
}

@Composable
private fun ArtDetails(vm: TvViewModel, art: ArtUi, item: ArtItem, artModeOn: Boolean, onDismiss: () -> Unit) {
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    val matteType = item.matte.substringBefore('_')
    val matteColor = item.matte.substringAfter('_', art.matteColors.firstOrNull().orEmpty())
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                art.thumbs[item.id]?.let {
                    Image(it, contentDescription = null, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                }
                Button(onClick = { vm.art.select(item.id, show = true); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Show on the TV now")
                }
                if (!artModeOn) {
                    OutlinedButton(onClick = { vm.art.select(item.id, show = false); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Use next time in Art Mode")
                    }
                }
                OutlinedButton(onClick = { vm.art.setFavourite(item.id, !item.favourite) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (item.favourite) "Remove from favourites" else "Add to favourites")
                }
                if (art.matteTypes.isNotEmpty()) {
                    Text("Mat", style = MaterialTheme.typography.titleSmall)
                    ChipRow(art.matteTypes.map { it to it }, matteType) { type ->
                        vm.art.setMatte(item.id, if (type == "none") type else "${type}_$matteColor")
                    }
                    if (matteType != "none") {
                        ChipRow(art.matteColors.map { it to it }, matteColor) { vm.art.setMatte(item.id, "${matteType}_$it") }
                    }
                }
                if (art.filters.isNotEmpty() && item.mine) {
                    Text("Photo filter", style = MaterialTheme.typography.titleSmall)
                    ChipRow(art.filters.map { it to it }, null) { vm.art.setFilter(item.id, it) }
                }
                if (item.mine) {
                    TextButton(onClick = {
                        if (confirmDelete) { vm.art.delete(item.id); onDismiss() } else confirmDelete = true
                    }) {
                        Text(
                            if (confirmDelete) "Tap again to delete from the TV" else "Delete from the TV",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun ArtSettings(vm: TvViewModel, art: ArtUi) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        art.brightness?.let { LevelSlider("Brightness", it, vm.art::setBrightness) }
        art.colorTone?.let { LevelSlider("Colour tone", it, vm.art::setColorTone) }
        Label("Adjust brightness to the room")
        ChipRow(listOf(true to "On", false to "Off"), null, vm.art::setBrightnessSensor)
        art.rotation?.let { rotation ->
            Label("Slideshow of my photos")
            ChipRow(
                listOf("off" to "Off", "3" to "3 min", "15" to "15 min", "60" to "1 h", "720" to "12 h", "1440" to "1 day"),
                rotation,
            ) { vm.art.setRotation(it, art.shuffle) }
            if (rotation != "off") {
                ChipRow(listOf(true to "Shuffled", false to "In order"), art.shuffle) { vm.art.setRotation(rotation, it) }
            }
        }
        Label("Turn off when nobody moves for")
        ChipRow(
            listOf("off" to "Never", "5" to "5 min", "15" to "15 min", "30" to "30 min", "60" to "1 h", "240" to "4 h"),
            null,
            vm.art::setMotionTimer,
        )
        Label("Motion sensitivity")
        ChipRow(listOf("1" to "Low", "2" to "Medium", "3" to "High"), null, vm.art::setMotionSensitivity)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LevelSlider(label: String, level: Level, onSet: (Int) -> Unit) {
    var drag by remember(level) { mutableStateOf<Float?>(null) }
    Label("$label: ${drag?.toInt() ?: level.value}")
    Slider(
        value = drag ?: level.value.toFloat(),
        onValueChange = { drag = it },
        onValueChangeFinished = { drag?.let { onSet(Math.round(it)) } },
        valueRange = level.min.toFloat()..level.max.toFloat(),
        steps = (level.max - level.min - 1).coerceAtLeast(0),
    )
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}
