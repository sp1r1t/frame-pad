package com.marvinformatics.frameremote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.marvinformatics.frameremote.TvViewModel
import com.marvinformatics.frameremote.UiState

/** All apps found on the TV: tap to launch, star to pin to the remote. */
@Composable
fun AppsScreen(vm: TvViewModel, state: UiState, onClose: () -> Unit) {
    var newId by rememberSaveable { mutableStateOf("") }
    val icons = rememberPhoneIcons()
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                "Apps",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (state.scanningApps) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
            } else {
                IconButton(onClick = { vm.scanApps() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Search the TV again")
                }
            }
        }
        Text(
            "Tap an app to open it on the TV. Star it to put it on the remote.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            if (state.shelf.apps.isEmpty()) {
                item {
                    Text(
                        if (state.scanningApps) "Searching the TV…" else "No apps found yet. Turn the TV on and search again.",
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(state.shelf.apps, key = { it.id }) { app ->
                val pinned = app.id in state.shelf.pinned
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.launchApp(app); onClose() }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(app, icons.forApp(app), 36.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(app.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.togglePin(app) }) {
                        Icon(
                            if (pinned) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = if (pinned) "Unpin ${app.name}" else "Pin ${app.name}",
                            tint = if (pinned) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider()
            }
            item {
                Spacer(Modifier.height(24.dp))
                Text("Missing an app?", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newId,
                    onValueChange = { newId = it.trim() },
                    label = { Text("Tizen app ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.addAppById(newId); newId = "" }, enabled = newId.isNotBlank()) {
                    Text("Add")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
