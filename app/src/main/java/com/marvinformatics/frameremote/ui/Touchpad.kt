package com.marvinformatics.frameremote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.marvinformatics.frameremote.TvViewModel
import kotlin.math.abs

/** Finger travel that turns a touch into a swipe. */
private val SwipeDistance = 28.dp
/** How long a finger rests after a swipe before the arrow starts repeating. */
private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_INTERVAL_MS = 150L
/** How long a resting finger takes to become a held OK. */
private const val HOLD_OK_MS = 500L

/**
 * The navigation surface: swipe = one arrow step, swipe and keep the finger
 * down = repeat, tap = OK, touch and hold = long-press OK.
 */
@Composable
fun Touchpad(vm: TvViewModel, art: PadArt?, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val model by rememberUpdatedState(vm)
    fun buzz() = view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    fun press(key: String) {
        buzz()
        model.sendKey(key)
    }
    PadSurface(
        icon = Icons.Filled.ControlCamera,
        art = art,
        modifier = modifier
            .semantics {
                contentDescription = "Touchpad. Swipe to move, tap for OK."
                onClick(label = "OK") { press("KEY_ENTER"); true }
                customActions = listOf(
                    CustomAccessibilityAction("Up") { press("KEY_UP"); true },
                    CustomAccessibilityAction("Down") { press("KEY_DOWN"); true },
                    CustomAccessibilityAction("Left") { press("KEY_LEFT"); true },
                    CustomAccessibilityAction("Right") { press("KEY_RIGHT"); true },
                )
            }
            .pointerInput(Unit) {
                val threshold = SwipeDistance.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var key: String? = null
                    var lifted = false
                    // Phase 1: tap, swipe, or hold.
                    val decided = withTimeoutOrNull(HOLD_OK_MS) {
                        while (key == null && !lifted) {
                            val change = nextChange(down.id)
                            if (change == null) return@withTimeoutOrNull false
                            key = swipeKey(change.position - down.position, threshold)
                            lifted = !change.pressed
                        }
                        true
                    }
                    val swipe = key
                    when {
                        decided == false -> Unit // gesture taken away
                        swipe != null -> {
                            press(swipe)
                            if (!lifted) {
                                var wait = REPEAT_DELAY_MS
                                while (true) {
                                    val ended = withTimeoutOrNull(wait) { awaitLift(down.id) }
                                    if (ended != null) break
                                    press(swipe)
                                    wait = REPEAT_INTERVAL_MS
                                }
                            }
                        }
                        lifted -> press("KEY_ENTER")
                        else -> {
                            // Resting finger: hold OK until it lifts. A swipe is no
                            // longer possible, so Release is owed on every exit.
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            model.holdKey("KEY_ENTER", down = true)
                            try {
                                awaitLift(down.id)
                            } finally {
                                model.holdKey("KEY_ENTER", down = false)
                            }
                        }
                    }
                }
            },
    )
}

/** The artwork behind a pad; [fill] crops it to cover the whole field. */
class PadArt(val picture: ImageBitmap, val alpha: Float, val fill: Boolean)

/** The pad's look: a rounded field with its mode icon and the artwork behind. */
@Composable
internal fun PadSurface(icon: ImageVector, art: PadArt?, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize()) {
            art?.let {
                Image(
                    bitmap = it.picture,
                    contentDescription = null,
                    contentScale = if (it.fill) ContentScale.Crop else ContentScale.Fit,
                    alpha = it.alpha,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (it.fill) 0.dp else 12.dp),
                )
            }
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(20.dp)
                    .size(28.dp),
            )
        }
    }
}

/** The tracked finger's next event, consumed; null when it vanished. */
private suspend fun AwaitPointerEventScope.nextChange(id: PointerId): PointerInputChange? =
    awaitPointerEvent().changes.firstOrNull { it.id == id }?.also { it.consume() }

private suspend fun AwaitPointerEventScope.awaitLift(id: PointerId) {
    while (nextChange(id)?.pressed == true) Unit
}

private fun swipeKey(travel: Offset, threshold: Float): String? {
    if (travel.getDistance() < threshold) return null
    return if (abs(travel.x) > abs(travel.y)) {
        if (travel.x > 0) "KEY_RIGHT" else "KEY_LEFT"
    } else {
        if (travel.y > 0) "KEY_DOWN" else "KEY_UP"
    }
}
