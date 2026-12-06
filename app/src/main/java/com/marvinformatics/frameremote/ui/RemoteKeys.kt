package com.marvinformatics.frameremote.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marvinformatics.frameremote.TvViewModel

private val GroupGap = 4.dp

/** Inputs, playback and the less frequent keys of the real remote. */
@Composable
fun RemoteKeys(vm: TvViewModel, inputNames: List<String>, modifier: Modifier = Modifier) {
    var renaming by remember { mutableStateOf<Int?>(null) }
    // Everything fits: the rows share whatever height there is, never scroll.
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        KeyRow(weight = 1.25f) {
            inputNames.forEachIndexed { i, name ->
                InputButton(
                    name = name,
                    hint = if (name == "HDMI ${i + 1}") "hold to rename" else "HDMI ${i + 1}",
                    onClick = { vm.goToInput(i + 1) },
                    onRename = { renaming = i + 1 },
                )
            }
        }
        KeyRow {
            Key("Next input") { vm.sendKey("KEY_HDMI") }
            Key("Source menu") { vm.sendKey("KEY_SOURCE") }
            Key("TV") { vm.sendKey("KEY_TV") }
        }
        Spacer(Modifier.height(GroupGap))
        KeyRow {
            IconKey(Icons.Filled.FastRewind, "Rewind") { vm.sendKey("KEY_REWIND") }
            IconKey(Icons.Filled.Stop, "Stop") { vm.sendKey("KEY_STOP") }
            IconKey(Icons.Filled.PlayArrow, "Play") { vm.sendKey("KEY_PLAY") }
            IconKey(Icons.Filled.Pause, "Pause") { vm.sendKey("KEY_PAUSE") }
            IconKey(Icons.Filled.FastForward, "Fast forward") { vm.sendKey("KEY_FF") }
        }
        Spacer(Modifier.height(GroupGap))
        KeyRow {
            Key("Subtitles") { vm.sendKey("KEY_CAPTION") }
            Key("Sleep timer") { vm.sendKey("KEY_SLEEP") }
            Key("Info") { vm.sendKey("KEY_INFO") }
        }
        KeyRow {
            Key("Guide") { vm.sendKey("KEY_GUIDE") }
            Key("Menu") { vm.sendKey("KEY_MENU") }
            Key("Tools") { vm.sendKey("KEY_TOOLS") }
        }
        KeyRow {
            Key("CH −") { vm.sendKey("KEY_CHDOWN") }
            Key("CH list") { vm.sendKey("KEY_CH_LIST") }
            Key("CH +") { vm.sendKey("KEY_CHUP") }
        }
        KeyRow(weight = 0.6f) {
            ColourKey(Color(0xFFD64545), "Red") { vm.sendKey("KEY_RED") }
            ColourKey(Color(0xFF4C9F5A), "Green") { vm.sendKey("KEY_GREEN") }
            ColourKey(Color(0xFFD9B432), "Yellow") { vm.sendKey("KEY_YELLOW") }
            ColourKey(Color(0xFF3F73C4), "Blue") { vm.sendKey("KEY_CYAN") }
        }
    }
    renaming?.let { number ->
        var name by remember(number) { mutableStateOf(inputNames[number - 1]) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("What is on HDMI $number?") },
            text = { OutlinedTextField(name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.renameInput(number, name); renaming = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ColumnScope.KeyRow(weight: Float = 1f, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().weight(weight),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun RowScope.Key(label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).fillMaxHeight(),
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
    ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun RowScope.IconKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).fillMaxHeight(),
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun RowScope.ColourKey(colour: Color, label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = label },
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = colour),
    ) {}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.InputButton(name: String, hint: String, onClick: () -> Unit, onRename: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSecondaryContainer
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .combinedClickable(onClick = onClick, onLongClick = onRename, onLongClickLabel = "Rename")
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(name, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(hint, color = ink.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 1)
    }
}
