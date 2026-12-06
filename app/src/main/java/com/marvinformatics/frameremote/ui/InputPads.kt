package com.marvinformatics.frameremote.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marvinformatics.frameremote.TvInput
import com.marvinformatics.frameremote.TvViewModel

/** What occupies the middle of the remote. */
enum class PadMode { Touch, Pointer, Numbers, Keys }

@Composable
fun PadModeRow(
    mode: PadMode,
    typing: Boolean,
    textFieldOpen: Boolean,
    onToggleKeyboard: () -> Unit,
    onSelect: (PadMode) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun ModeButton(
            icon: ImageVector,
            label: String,
            active: Boolean,
            onClick: () -> Unit,
        ) {
            FilledTonalButton(
                onClick = onClick,
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .semantics { selected = active },
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(0.dp),
                colors = if (active) {
                    ButtonDefaults.filledTonalButtonColors()
                } else {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(32.dp))
            }
        }
        ModeButton(Icons.Filled.TouchApp, "Directional pad", mode == PadMode.Touch) { onSelect(PadMode.Touch) }
        ModeButton(Icons.Filled.Mouse, "Mouse pointer", mode == PadMode.Pointer) { onSelect(PadMode.Pointer) }
        ModeButton(Icons.Filled.Dialpad, "Number pad", mode == PadMode.Numbers) { onSelect(PadMode.Numbers) }
        ModeButton(Icons.Filled.SettingsRemote, "Inputs and more keys", mode == PadMode.Keys) { onSelect(PadMode.Keys) }
        val colors = MaterialTheme.colorScheme
        val keyboardAccent = typing || textFieldOpen
        OutlinedButton(
            onClick = onToggleKeyboard,
            modifier = Modifier.weight(1f).height(56.dp).semantics { selected = typing },
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(0.dp),
            border = BorderStroke(
                if (keyboardAccent) 2.dp else 1.dp,
                if (keyboardAccent) colors.primary else colors.outline,
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (typing) colors.primary.copy(alpha = 0.16f) else Color.Transparent,
                contentColor = if (keyboardAccent) colors.primary else colors.onSurfaceVariant,
            ),
        ) {
            Icon(
                if (typing) Icons.Filled.KeyboardHide else Icons.Filled.Keyboard,
                contentDescription = when {
                    typing -> "Hide keyboard"
                    textFieldOpen -> "Show keyboard, the TV is waiting for text"
                    else -> "Show keyboard"
                },
                modifier = Modifier.size(32.dp),
            )
        }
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
fun TvTextField(vm: TvViewModel, input: TvInput, visible: Boolean, onDone: () -> Unit) {
    var value by remember(input.session) { mutableStateOf(TextFieldValue()) }
    var typed by remember(input.session) { mutableStateOf(false) }
    // Until the user types, mirror what the TV's field already holds.
    LaunchedEffect(input.session, input.text) {
        if (!typed) value = TextFieldValue(input.text, TextRange(input.text.length))
    }
    if (!visible) return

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
            keyboardActions = KeyboardActions(onDone = {
                vm.endText()
                onDone()
            }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Select a text field on the TV, then type.",
            modifier = if (input.open) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
