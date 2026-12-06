package com.marvinformatics.frameremote.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.marvinformatics.frameremote.bluetooth.BluetoothMouse
import com.marvinformatics.frameremote.bluetooth.BluetoothMouseState
import com.marvinformatics.frameremote.bluetooth.MouseStatus

internal val BluetoothMouseState.deviceName: String?
    get() = hosts.firstOrNull { it.address == selected }?.name

/**
 * Top corner of the mouse pad: shows what the pad is controlling. Tap switches
 * between the Bluetooth device and the TV, hold opens the device list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PointerTargetChip(
    state: BluetoothMouseState,
    usingBluetooth: Boolean,
    onToggle: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val name = when {
        usingBluetooth -> state.deviceName ?: "Bluetooth"
        else -> "TV"
    }
    val hint = when {
        usingBluetooth -> "tap for TV · hold for devices"
        state.connected -> "tap for ${state.deviceName ?: "Bluetooth"} · hold for devices"
        else -> "hold to connect Bluetooth"
    }
    Surface(
        shape = CircleShape,
        color = if (usingBluetooth) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        modifier = Modifier
            .padding(12.dp)
            .widthIn(max = 260.dp)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = if (state.connected) "Switch between TV and Bluetooth device" else "Choose a Bluetooth device",
                onLongClickLabel = "Choose a Bluetooth device",
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpenDevices()
                },
                onClick = { if (state.connected) onToggle() else onOpenDevices() },
            ),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                when {
                    usingBluetooth -> Icons.Filled.BluetoothConnected
                    else -> Icons.Filled.Tv
                },
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Quick connect sheet for Bluetooth devices, reached by holding the target chip. */
@RequiresApi(Build.VERSION_CODES.P)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BluetoothSheet(mouse: BluetoothMouse, onDismiss: () -> Unit) {
    val state by mouse.state.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        mouse.start()
    }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        mouse.start()
    }
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        mouse.refresh()
    }
    val on = state.status != MouseStatus.Off
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bluetooth", style = MaterialTheme.typography.titleLarge)
                    Text(
                        statusText(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = on,
                    onCheckedChange = { if (it) mouse.start() else mouse.turnOff() },
                )
            }
            when (state.status) {
                MouseStatus.PermissionNeeded -> OutlinedButton(onClick = {
                    permissions.launch(BluetoothMouse.requiredPermissions)
                }) { Text("Allow Nearby devices") }
                MouseStatus.BluetoothOff -> OutlinedButton(onClick = {
                    enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                }) { Text("Turn on phone Bluetooth") }
                MouseStatus.Unavailable -> OutlinedButton(onClick = mouse::start) { Text("Try again") }
                else -> Unit
            }
            if (state.hosts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Paired devices", style = MaterialTheme.typography.titleSmall)
                state.hosts.forEach { host ->
                    val current = host.address == state.selected
                    TextButton(
                        onClick = { mouse.select(host.address) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(host.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (current) {
                            Text(
                                if (state.connected) "Connected" else "Connecting…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.size(6.dp))
                            Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (state.status == MouseStatus.Ready || state.status == MouseStatus.Connecting || state.connected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        discoverable.launch(
                            Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120),
                        )
                    }) { Text("Pair a new device") }
                    TextButton(onClick = mouse::refresh) { Text("Refresh") }
                }
                Text(
                    "To pair, make this phone visible, then pick it in the other device's Bluetooth list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (on) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Bluetooth keyboard", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Lets the device receive key presses. The connection restarts when you change it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.keyboardEnabled, onCheckedChange = mouse::setKeyboardEnabled)
                }
            }
        }
    }
}

private fun statusText(state: BluetoothMouseState): String = when (state.status) {
    MouseStatus.Off -> "Off. Turn on to use your phone as a mouse for another device."
    MouseStatus.NoBluetooth -> "This phone has no Bluetooth adapter."
    MouseStatus.PermissionNeeded -> "Needs permission for Nearby devices."
    MouseStatus.BluetoothOff -> "Phone Bluetooth is off."
    MouseStatus.Starting -> "Starting…"
    MouseStatus.Ready -> "Choose a device to connect to."
    MouseStatus.Connecting -> "Connecting to ${state.deviceName ?: "device"}…"
    MouseStatus.Connected ->
        if (state.hasWheel) "Connected to ${state.deviceName ?: "device"}."
        else "Connected to ${state.deviceName ?: "device"} in basic mode, without a scroll wheel."
    MouseStatus.Unavailable -> "Couldn't start. Close other Bluetooth mouse apps and try again."
}
