package com.marvinformatics.frameremote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.marvinformatics.frameremote.TvViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

/** Travel below this is still a tap. */
private val TapSlop = 8.dp
private const val TAP_MS = 300L
/** Pointer motion is batched so the socket is not flooded. */
private const val SEND_INTERVAL_MS = 25L
/** TV pixels per dp of finger travel when moving slowly. */
private const val GAIN = 2.0f
/** Extra gain for each dp per millisecond of finger speed, and its ceiling. */
private const val ACCELERATION = 1.5f
private const val MAX_BOOST = 3.0f
private const val MAX_STEPS = 5
/** Two-finger travel for one scroll step. */
private val ScrollStep = 36.dp

/**
 * Drives the TV's mouse pointer like a laptop trackpad: drag to move, tap to
 * click, drag two fingers to scroll. The TV protocol has no scroll message,
 * so scrolling is sent as arrow keys.
 */
@Composable
fun PointerPad(vm: TvViewModel, artwork: ImageBitmap?, artworkAlpha: Float, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val model by rememberUpdatedState(vm)
    fun click() {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        model.click()
    }
    PadSurface(
        icon = Icons.Filled.Mouse,
        artwork = artwork,
        artworkAlpha = artworkAlpha,
        modifier = modifier
            .semantics {
                contentDescription = "Mouse pad. Drag to move the pointer, tap to click."
                onClick(label = "Click") { click(); true }
            }
            .pointerInput(Unit) {
                val slop = TapSlop.toPx()
                val scrollStep = ScrollStep.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var travel = Offset.Zero
                    var unsent = Offset.Zero
                    var scrolled = Offset.Zero
                    var lastSent = down.uptimeMillis
                    var lastTime = down.uptimeMillis
                    var moved = false
                    var twoFingers = false
                    fun flush() {
                        val x = unsent.x.roundToInt()
                        val y = unsent.y.roundToInt()
                        if (x != 0 || y != 0) {
                            model.movePointer(x, y)
                            unsent -= Offset(x.toFloat(), y.toFloat())
                        }
                    }
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.filter { it.pressed && it.previousPressed }
                        val time = event.changes.first().uptimeMillis
                        if (event.changes.count { it.pressed } > 1) twoFingers = true
                        if (fingers.isNotEmpty()) {
                            val delta = fingers.fold(Offset.Zero) { sum, c -> sum + c.positionChange() } /
                                fingers.size.toFloat()
                            if (twoFingers) {
                                // One finger left behind after a scroll must not move the pointer.
                                if (fingers.size > 1) {
                                    scrolled += delta
                                    val vertical = abs(scrolled.y) >= abs(scrolled.x)
                                    val along = if (vertical) scrolled.y else scrolled.x
                                    // A fast flick can cover several steps in one event.
                                    val steps = (abs(along) / scrollStep).toInt().coerceAtMost(MAX_STEPS)
                                    if (steps > 0) {
                                        // Content follows the fingers.
                                        val key = when {
                                            vertical && along < 0 -> "KEY_DOWN"
                                            vertical -> "KEY_UP"
                                            along < 0 -> "KEY_RIGHT"
                                            else -> "KEY_LEFT"
                                        }
                                        repeat(steps) { model.sendKey(key) }
                                        scrolled = Offset.Zero
                                    }
                                }
                            } else {
                                travel += delta
                                val elapsed = (time - lastTime).coerceAtLeast(1L)
                                val speed = delta.getDistance() / density / elapsed
                                val gain = GAIN * (1f + speed * ACCELERATION).coerceAtMost(MAX_BOOST)
                                unsent += delta / density * gain
                                if (travel.getDistance() > slop) moved = true
                                if (moved && time - lastSent >= SEND_INTERVAL_MS) {
                                    flush()
                                    lastSent = time
                                }
                            }
                        }
                        lastTime = time
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) {
                            if (!twoFingers && moved) flush()
                            if (!twoFingers && !moved && time - down.uptimeMillis < TAP_MS) click()
                            break
                        }
                    }
                }
            },
    )
}
