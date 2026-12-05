package com.marvinformatics.frameremote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marvinformatics.frameremote.TvViewModel
import com.marvinformatics.frameremote.UiState
import com.marvinformatics.frameremote.VolumeControl

private val PadHeight = 320.dp
private val AppGap = 8.dp
private const val APPS_PER_ROW = 3

@Composable
fun RemoteScreen(
    vm: TvViewModel,
    state: UiState,
    onOpenSettings: () -> Unit,
    onOpenApps: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        var pad by rememberSaveable { mutableStateOf(PadMode.Touch) }
        BackHandler(enabled = pad != PadMode.Touch) { pad = PadMode.Touch }
        // While typing, the phone's keyboard takes half the screen: only the
        // text field and the pad stay.
        val typing = pad == PadMode.Keyboard

        // Follow the TV between swipe and pointer screens, without overriding
        // a mode the user chose for numbers or typing.
        LaunchedEffect(state.tvPointer) {
            if (state.tvPointer && pad == PadMode.Touch) pad = PadMode.Pointer
            else if (!state.tvPointer && pad == PadMode.Pointer) pad = PadMode.Touch
        }

        Header(vm, state, onOpenApps, onOpenSettings)

        Spacer(Modifier.height(12.dp))

        if (!typing) {
            AppLaunchRow(vm, state, onOpenApps)
            Spacer(Modifier.height(12.dp))
            // Below the apps, so they do not jump when the TV answers.
            if (state.config.isConfigured && !state.reachable) {
                if (state.searching) ConnectingButton() else WakeTvButton(vm)
                Spacer(Modifier.height(12.dp))
            }
        }

        // The pad sits low, within thumb reach, and stays moderately sized.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Bottom) {
            PadModeRow(pad, textFieldOpen = state.tvInput.open) { pad = it }

            Spacer(Modifier.height(12.dp))

            if (typing) {
                TvTextField(vm, state.tvInput)
                Spacer(Modifier.height(12.dp))
            }

            val padModifier = Modifier
                .weight(1f, fill = false)
                .heightIn(max = PadHeight)
                .fillMaxHeight()
                .fillMaxWidth()
            val artworkAlpha = if (state.artMode == true) 0.35f else 0.12f
            when (pad) {
                PadMode.Numbers -> NumberPad(vm, padModifier)
                PadMode.Pointer -> PointerPad(vm, state.artwork, artworkAlpha, padModifier)
                else -> Touchpad(vm, state.artwork, artworkAlpha, padModifier)
            }
        }

        if (!typing) {
            Spacer(Modifier.height(16.dp))
            BottomRow(vm)
            Spacer(Modifier.height(16.dp))
            VolumeCard(vm, state)
        }

        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun Header(
    vm: TvViewModel,
    state: UiState,
    onOpenApps: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = state.config.name.ifBlank { "Frame Remote" },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (dotColor, label) = when {
                    !state.config.isConfigured -> Color(0xFF9AA4AF) to "not configured"
                    !state.reachable && state.searching -> Color(0xFF9AA4AF) to "connecting…"
                    state.reachable && state.powerState == "on" -> Color(0xFF6BCB77) to "on"
                    state.reachable -> Color(0xFFE8B44A) to state.powerState
                    else -> Color(0xFFE57373) to "unreachable"
                }
                Box(
                    Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = if (state.config.isConfigured) "${state.config.ip} · $label" else label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onOpenApps) {
            Icon(Icons.Filled.Apps, contentDescription = "All apps")
        }
        ArtModeButton(vm, state)
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings")
        }
    }
}

@Composable
private fun AppLaunchRow(vm: TvViewModel, state: UiState, onOpenApps: () -> Unit) {
    val pinned = state.shelf.pinnedApps
    if (pinned.isEmpty()) {
        AppButton("Pin your apps", active = false, modifier = Modifier.fillMaxWidth(), onClick = onOpenApps)
        return
    }
    // Three equal buttons fill a row. Up to six apps fit in two rows; beyond
    // that both rows grow sideways and scroll together, in pin order.
    val rows = pinned.chunked(maxOf(APPS_PER_ROW, (pinned.size + 1) / 2))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val buttonWidth = (maxWidth - AppGap * (APPS_PER_ROW - 1)) / APPS_PER_ROW
        Column(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppGap),
        ) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(AppGap)) {
                    row.forEach { app ->
                        AppButton(
                            label = app.name,
                            active = state.activeAppId == app.id,
                            modifier = Modifier.width(buttonWidth),
                        ) { vm.launchApp(app) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppButton(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    // Active = the app is the one visible on the TV right now (the per-app
    // REST status; keyed off "visible", never "running"). Purely visual —
    // tapping always just launches.
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.height(56.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = if (active) {
            ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            ButtonDefaults.filledTonalButtonColors()
        },
    ) {
        Text(
            label,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VolumeCard(vm: TvViewModel, state: UiState) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        if (state.volumeControl == VolumeControl.KEYS) {
            // UPnP refused absolute volume (e.g. HTTP 401 while the TV
            // distrusts this device) — step with TV keys instead of showing
            // a slider that silently does nothing.
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.toggleMute() }) {
                        Icon(
                            if (state.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (state.muted) "Unmute" else "Mute",
                            tint = if (state.muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(
                        onClick = { vm.volumeDown() },
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Vol −", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.size(10.dp))
                    FilledTonalButton(
                        onClick = { vm.volumeUp() },
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Vol +", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
                Text(
                    "Absolute volume unavailable (TV refused UPnP) — using TV keys. Pairing usually fixes this.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.toggleMute() }) {
                    Icon(
                        if (state.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (state.muted) "Unmute" else "Mute",
                        tint = if (state.muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = { vm.volumeDown() }) {
                    Icon(Icons.Filled.Remove, contentDescription = "Volume down")
                }
                var dragging by remember { mutableStateOf(false) }
                var dragValue by remember { mutableStateOf(0f) }
                val shown = if (dragging) dragValue else (state.volume ?: 0).toFloat()
                Slider(
                    value = shown,
                    onValueChange = {
                        dragging = true
                        dragValue = it
                        vm.setVolume(it.toInt())
                    },
                    onValueChangeFinished = { dragging = false },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.volumeUp() }) {
                    Icon(Icons.Filled.Add, contentDescription = "Volume up")
                }
                Text(
                    text = (if (dragging) dragValue.toInt() else state.volume)?.toString() ?: "–",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                )
            }
        }
    }
}

/** Holds the Wake TV button's place while the TV is still being looked for. */
@Composable
private fun ConnectingButton() {
    FilledTonalButton(
        onClick = {},
        enabled = false,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.size(10.dp))
        Text("Connecting to TV…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun WakeTvButton(vm: TvViewModel) {
    FilledTonalButton(
        onClick = { vm.wakeTv() },
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text("Wake TV (Wake-on-LAN)", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ArtModeButton(vm: TvViewModel, state: UiState) {
    // On a Frame TV, KEY_POWER toggles Art Mode — the TV never powers down
    // from software. Amber only while art mode is actually on.
    val artOn = state.artMode == true
    FilledIconButton(
        onClick = { vm.toggleArtMode() },
        enabled = state.reachable,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = if (artOn) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (artOn) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Icon(
            Icons.Filled.Wallpaper,
            contentDescription = if (artOn) "Art Mode is on" else "Toggle Art Mode",
        )
    }
}

@Composable
private fun BottomRow(vm: TvViewModel) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        RoundKey(Icons.AutoMirrored.Filled.Undo, "Back") { vm.sendKey("KEY_RETURN") }
        RoundKey(Icons.Filled.Home, "Home") { vm.sendKey("KEY_HOME") }
        RoundButton(onClick = { vm.sendKey("KEY_PLAY_BACK") }) {
            Row(Modifier.semantics { contentDescription = "Play or pause" }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(26.dp))
                Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(26.dp))
            }
        }
    }
}

@Composable
private fun RoundKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    RoundButton(onClick) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(72.dp), content = content)
}
