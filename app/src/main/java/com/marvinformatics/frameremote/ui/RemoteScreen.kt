package com.marvinformatics.frameremote.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Cast
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.marvinformatics.frameremote.data.PadPicture
import com.marvinformatics.frameremote.data.TvApp
import com.marvinformatics.frameremote.bluetooth.BluetoothMouse
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val PadHeight = 320.dp
private val AppGap = 8.dp
private val PowerGap = 24.dp
private const val APPS_PER_ROW = 3

@Composable
internal fun RemoteScreen(
    vm: TvViewModel,
    state: UiState,
    mouse: BluetoothMouse?,
    onOpenSettings: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenArt: () -> Unit,
    onOpenCast: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        var pad by rememberSaveable { mutableStateOf(PadMode.Touch) }
        var typing by rememberSaveable { mutableStateOf(false) }
        var showBluetooth by rememberSaveable { mutableStateOf(false) }
        val keyboard = LocalSoftwareKeyboardController.current
        fun closeKeyboard() {
            keyboard?.hide()
            typing = false
        }
        BackHandler(enabled = typing || pad != PadMode.Touch) {
            if (typing) closeKeyboard() else pad = PadMode.Touch
        }

        // Follow the TV between swipe and pointer screens, without overriding
        // a mode the user chose for numbers or typing.
        LaunchedEffect(state.tvPointer) {
            if (typing) return@LaunchedEffect
            if (state.tvPointer && pad == PadMode.Touch) pad = PadMode.Pointer
            else if (!state.tvPointer && pad == PadMode.Pointer) pad = PadMode.Touch
        }

        Header(vm, state, onOpenApps, onOpenCast, onOpenArt, onOpenSettings)

        Spacer(Modifier.height(12.dp))

        TvTextField(vm, state.tvInput, visible = typing, onDone = ::closeKeyboard)
        if (typing) {
            Spacer(Modifier.height(8.dp))
        } else if (pad != PadMode.Keys) {
            AppLaunchRow(vm, state, onOpenApps)
            Spacer(Modifier.height(12.dp))
            // Below the apps, so they do not jump when the TV answers.
            if (state.config.isConfigured && !state.reachable) {
                if (state.searching) ConnectingButton() else WakeTvButton(vm)
                Spacer(Modifier.height(12.dp))
            }
        }

        // Keep the pad below the editor as the phone keyboard resizes the screen.
        Column(
            Modifier.weight(1f),
            verticalArrangement = if (typing) Arrangement.Top else Arrangement.Bottom,
        ) {
            PadModeRow(
                pad,
                typing = typing,
                textFieldOpen = state.tvInput.open,
                onToggleKeyboard = { if (typing) closeKeyboard() else typing = true },
                onSelect = { pad = it },
            )

            Spacer(Modifier.height(if (typing) 8.dp else 12.dp))

            val padModifier = Modifier
                .weight(1f, fill = false)
                .heightIn(max = if (pad == PadMode.Keys) Dp.Infinity else PadHeight)
                .fillMaxHeight()
                .fillMaxWidth()
            val picture = state.config.padPicture
            val art = state.artwork?.takeIf { picture != PadPicture.Off }?.let {
                PadArt(it, alpha = if (state.artMode == true) 0.35f else 0.12f, fill = picture == PadPicture.Fill)
            }
            when (pad) {
                PadMode.Numbers -> NumberPad(vm, padModifier)
                PadMode.Keys -> RemoteKeys(vm, state.config.inputNames, padModifier)
                PadMode.Pointer -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && mouse != null) {
                        val bluetooth by mouse.state.collectAsStateWithLifecycle()
                        // Tapping the chip sends the pad to the TV even while a Bluetooth
                        // device is connected; a new connection takes the pad back.
                        var tvChosen by rememberSaveable { mutableStateOf(false) }
                        LaunchedEffect(bluetooth.connected, bluetooth.selected) { tvChosen = false }
                        val useBluetooth = bluetooth.connected && !tvChosen
                        PointerPad(
                            vm, art, padModifier,
                            bluetooth = useBluetooth,
                            onMove = if (useBluetooth) mouse::move else vm::movePointer,
                            onClick = if (useBluetooth) mouse::click else vm::click,
                            onRightClick = if (useBluetooth) mouse::rightClick else null,
                            onWheel = if (useBluetooth && bluetooth.hasWheel) mouse::scroll else null,
                            badge = {
                                PointerTargetChip(
                                    bluetooth, useBluetooth,
                                    onToggle = { tvChosen = !tvChosen },
                                    onOpenDevices = { showBluetooth = true },
                                )
                            },
                        )
                        if (showBluetooth) BluetoothSheet(mouse, onDismiss = { showBluetooth = false })
                    } else {
                        PointerPad(vm, art, padModifier)
                    }
                }
                else -> Touchpad(vm, art, padModifier)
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
    onOpenCast: () -> Unit,
    onOpenArt: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column {
        HeaderBar(vm, state, onOpenApps, onOpenCast, onOpenArt, onOpenSettings)
        StatusLine(state)
    }
}

@Composable
private fun HeaderBar(
    vm: TvViewModel,
    state: UiState,
    onOpenApps: () -> Unit,
    onOpenCast: () -> Unit,
    onOpenArt: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = state.config.name.ifBlank { "Frame Pad" },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        HeaderButton(Icons.Filled.Apps, "All apps", onOpenApps)
        HeaderButton(Icons.Filled.Cast, "Cast to the TV", onOpenCast)
        HeaderButton(Icons.Filled.Wallpaper, "Art", onOpenArt)
        HeaderButton(Icons.Filled.Settings, "Settings", onOpenSettings)
        // Set apart, so reaching for its neighbours cannot hit it.
        Spacer(Modifier.size(PowerGap))
        PowerButton(vm, state)
    }
}

/** Under the whole header, so the address never has to wrap beside the buttons. */
@Composable
private fun StatusLine(state: UiState) {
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(42.dp)) {
        Icon(icon, contentDescription = label)
    }
}

/**
 * Behaves like the real remote's power button: tap toggles Art Mode, holding
 * turns the TV off. Amber while Art Mode is on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PowerButton(vm: TvViewModel, state: UiState) {
    val artOn = state.artMode == true
    val view = LocalView.current
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (artOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                enabled = state.reachable,
                onClickLabel = "Toggle Art Mode",
                onLongClickLabel = "Turn the TV off",
                onLongClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    vm.powerOff()
                },
                onClick = { vm.toggleArtMode() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.PowerSettingsNew,
            contentDescription = "Power: tap for Art Mode, hold to turn off",
            tint = when {
                artOn -> MaterialTheme.colorScheme.onPrimary
                state.reachable -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun AppLaunchRow(vm: TvViewModel, state: UiState, onOpenApps: () -> Unit) {
    val pinned = state.shelf.pinnedApps
    val icons = rememberPhoneIcons()
    if (pinned.isEmpty()) {
        FilledTonalButton(
            onClick = onOpenApps,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
        ) { Text("Pin your apps", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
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
                            app = app,
                            icon = icons.forApp(app),
                            active = state.activeAppId == app.id,
                            modifier = Modifier.width(buttonWidth),
                            onClose = { vm.closeApp(app) },
                        ) { vm.launchApp(app) }
                    }
                }
            }
        }
    }
}

/** Tap opens the app on the TV; holding closes it there. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppButton(
    app: TvApp,
    icon: ImageBitmap?,
    active: Boolean,
    modifier: Modifier,
    onClose: () -> Unit,
    onClick: () -> Unit,
) {
    // Active = the app is the one visible on the TV right now (the per-app
    // REST status; keyed off "visible", never "running").
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .height(78.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) colors.primary else colors.secondaryContainer)
            .combinedClickable(onClick = onClick, onLongClick = onClose, onLongClickLabel = "Close on the TV")
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppIcon(app, icon, 36.dp)
        Spacer(Modifier.height(4.dp))
        Text(
            app.name,
            color = if (active) colors.onPrimary else colors.onSecondaryContainer,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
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
