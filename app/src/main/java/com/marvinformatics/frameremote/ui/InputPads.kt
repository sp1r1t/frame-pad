package com.marvinformatics.frameremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marvinformatics.frameremote.TvInput
import com.marvinformatics.frameremote.TvViewModel

/** What occupies the middle of the remote. */
enum class PadMode { Touch, Pointer, Numbers, Keyboard, Keys }

@Composable
fun PadModeRow(mode: PadMode, textFieldOpen: Boolean, onSelect: (PadMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun ModeButton(target: PadMode, icon: ImageVector, label: String, highlight: Boolean = false) {
            val selected = mode == target
            FilledTonalButton(
                onClick = { onSelect(target) },
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(0.dp),
                colors = when {
                    highlight -> ButtonDefaults.buttonColors()
                    selected -> ButtonDefaults.filledTonalButtonColors()
                    else -> ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(32.dp))
            }
        }
        ModeButton(PadMode.Touch, Icons.Filled.TouchApp, "Swipe pad")
        ModeButton(PadMode.Pointer, Icons.Filled.Mouse, "Mouse pointer")
        ModeButton(PadMode.Numbers, Icons.Filled.Dialpad, "Number pad")
        ModeButton(
            PadMode.Keyboard,
            Icons.Filled.Keyboard,
            if (textFieldOpen) "Keyboard, the TV is waiting for text" else "Keyboard",
            highlight = textFieldOpen && mode != PadMode.Keyboard,
        )
        ModeButton(PadMode.Keys, Icons.Filled.SettingsRemote, "Inputs and more keys")
    }
}

private val NumberKeys = listOf(
    listOf("1" to "KEY_1", "2" to "KEY_2", "3" to "KEY_3"),
    listOf("4" to "KEY_4", "5" to "KEY_5", "6" to "KEY_6"),
    listOf("7" to "KEY_7", "8" to "KEY_8", "9" to "KEY_9"),
    listOf("−" to "KEY_PLUS100", "0" to "KEY_0", "OK" to "KEY_ENTER"),
)

@Composable
fun NumberPad(vm: TvViewModel, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberKeys.forEach { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { (label, key) ->
                    FilledTonalButton(
                        onClick = { vm.sendKey(key) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(label, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/**
 * Types into the TV's focused text field. Every change sends the whole text,
 * so deleting and the phone keyboard's corrections arrive as they look here.
 */
@Composable
fun TvTextField(vm: TvViewModel, input: TvInput) {
    var value by remember(input.session) { mutableStateOf(TextFieldValue()) }
    var typed by remember(input.session) { mutableStateOf(false) }
    // Until the user types, mirror what the TV's field already holds.
    LaunchedEffect(input.session, input.text) {
        if (!typed) value = TextFieldValue(input.text, TextRange(input.text.length))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column {
        OutlinedTextField(
            value = value,
            onValueChange = { next ->
                val changed = next.text != value.text
                value = next
                if (changed) {
                    typed = true
                    vm.sendText(next.text)
                }
            },
            label = { Text("Text for the TV") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.endText() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus),
        )
        if (!input.open) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Select a text field on the TV, then type.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
