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
/** How long a resting finger takes to become a held OK. */
private const val HOLD_OK_MS = 500L

/**
 * Each interval of drag travel sends one arrow click. Tap for OK or hold for a long press.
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
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val steps = DirectionalSteps(threshold)
                    var position = down.position
                    var dragging = false
                    var lifted = false
                    fun track(change: PointerInputChange) {
                        val delta = change.position - position
                        position = change.position
                        if ((position - down.position).getDistance() >= touchSlop) dragging = true
                        steps.move(delta.x, delta.y) { key ->
                            dragging = true
                            press(key)
                        }
                        lifted = !change.pressed
                    }
                    val decided = withTimeoutOrNull(HOLD_OK_MS) {
                        while (!dragging && !lifted) {
                            val change = nextChange(down.id)
                            if (change == null) return@withTimeoutOrNull false
                            track(change)
                        }
                        true
                    }
                    when {
                        decided == false -> Unit // gesture taken away
                        dragging -> {
                            while (!lifted) {
                                track(nextChange(down.id) ?: break)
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
internal fun PadSurface(
    icon: ImageVector,
    art: PadArt?,
    modifier: Modifier,
    badge: (@Composable () -> Unit)? = null,
) {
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
            if (badge != null) {
                Box(Modifier.align(Alignment.TopStart)) { badge() }
            } else {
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
}

/** The tracked finger's next event, consumed; null when it vanished. */
private suspend fun AwaitPointerEventScope.nextChange(id: PointerId): PointerInputChange? =
    awaitPointerEvent().changes.firstOrNull { it.id == id }?.also { it.consume() }

private suspend fun AwaitPointerEventScope.awaitLift(id: PointerId) {
    while (nextChange(id)?.pressed == true) Unit
}

internal class DirectionalSteps(private val distance: Float) {
    private var x = 0f
    private var y = 0f

    fun move(dx: Float, dy: Float, emit: (String) -> Unit) {
        x += dx
        y += dy
        val horizontal = abs(x) > abs(y)
        val travel = if (horizontal) x else y
        val steps = (abs(travel) / distance).toInt()
        if (steps == 0) return

        val key = if (horizontal) {
            if (travel > 0) "KEY_RIGHT" else "KEY_LEFT"
        } else {
            if (travel > 0) "KEY_DOWN" else "KEY_UP"
        }
        val remaining = travel % distance
        x = if (horizontal) remaining else 0f
        y = if (horizontal) 0f else remaining
        repeat(steps) { emit(key) }
    }
}
