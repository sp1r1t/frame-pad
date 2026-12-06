package com.marvinformatics.frameremote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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
private const val BLUETOOTH_INTERVAL_MS = 12L
/** TV pixels per dp of finger travel when moving slowly. */
private const val GAIN = 2.0f
/** Extra gain for each dp per millisecond of finger speed, and its ceiling. */
private const val ACCELERATION = 1.5f
private const val MAX_BOOST = 3.0f
private const val MAX_STEPS = 5
/** Two-finger travel for one scroll step. */
private val ScrollStep = 36.dp
private val WheelStep = 16.dp

/**
 * Drives the TV's mouse pointer like a laptop trackpad: drag to move, tap to
 * click, drag two fingers for wheel events or Wi-Fi arrow navigation.
 */
@Composable
fun PointerPad(
    vm: TvViewModel,
    art: PadArt?,
    modifier: Modifier = Modifier,
    bluetooth: Boolean = false,
    onMove: (Int, Int) -> Unit = vm::movePointer,
    onClick: () -> Unit = vm::click,
    onRightClick: (() -> Unit)? = null,
    onWheel: ((Int) -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
) {
    val view = LocalView.current
    val model by rememberUpdatedState(vm)
    val move by rememberUpdatedState(onMove)
    val tap by rememberUpdatedState(onClick)
    val rightTap by rememberUpdatedState(onRightClick)
    val wheel by rememberUpdatedState(onWheel)
    val hasWheel = onWheel != null
    val hasRightClick = onRightClick != null
    fun click(action: () -> Unit) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        action()
    }
    PadSurface(
        icon = if (bluetooth) Icons.Filled.Bluetooth else Icons.Filled.Mouse,
        art = art,
        badge = badge,
        modifier = modifier
            .semantics {
                contentDescription = when {
                    hasWheel -> "Bluetooth mouse pad. Drag to move, tap to click, drag two fingers to scroll, tap with two fingers to right-click."
                    hasRightClick -> "Bluetooth mouse pad. Drag to move, tap to click, tap with two fingers to right-click."
                    else -> "Mouse pad. Drag to move the pointer, tap to click."
                }
                onClick(label = "Click") { click(tap); true }
                if (hasRightClick) customActions = listOf(CustomAccessibilityAction("Right click") {
                    rightTap?.let(::click) != null
                })
            }
            .pointerInput(bluetooth, hasWheel, hasRightClick) {
                val slop = TapSlop.toPx()
                val scrollStep = ScrollStep.toPx()
                val wheelStep = WheelStep.toPx()
                val sendInterval = if (bluetooth) BLUETOOTH_INTERVAL_MS else SEND_INTERVAL_MS
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var travel = Offset.Zero
                    var unsent = Offset.Zero
                    var scrolled = Offset.Zero
                    var wheelTravel = 0f
                    var lastSent = down.uptimeMillis - if (bluetooth) sendInterval else 0L
                    var lastTime = down.uptimeMillis
                    var moved = false
                    var twoFingers = false
                    val touchStarts = if (hasRightClick) mutableMapOf(down.id to down.position) else null
                    var rightClickPossible = hasRightClick
                    fun flush() {
                        val x = unsent.x.roundToInt()
                        val y = unsent.y.roundToInt()
                        if (x != 0 || y != 0) {
                            move(x, y)
                            unsent -= Offset(x.toFloat(), y.toFloat())
                        }
                    }
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.filter { it.pressed && it.previousPressed }
                        val time = event.changes.first().uptimeMillis
                        if (event.changes.count { it.pressed } > 1) twoFingers = true
                        if (rightClickPossible && touchStarts != null) {
                            for (touch in event.changes) {
                                if (!touch.pressed && !touch.previousPressed) continue
                                val start = touchStarts.getOrPut(touch.id) { touch.position }
                                if (touchStarts.size > 2 || (touch.position - start).getDistance() > slop) {
                                    rightClickPossible = false
                                    break
                                }
                            }
                        }
                        if (fingers.isNotEmpty()) {
                            val delta = fingers.fold(Offset.Zero) { sum, c -> sum + c.positionChange() } /
                                fingers.size.toFloat()
                            if (twoFingers) {
                                // One finger left behind after a scroll must not move the pointer.
                                if (fingers.size > 1 && hasWheel) {
                                    wheelTravel += delta.y
                                    val ticks = (wheelTravel / wheelStep).toInt().coerceIn(-127, 127)
                                    if (ticks != 0) {
                                        wheel?.invoke(ticks)
                                        wheelTravel -= ticks * wheelStep
                                    }
                                } else if (fingers.size > 1 && !bluetooth) {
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
                                        val remaining = along % scrollStep
                                        scrolled = if (vertical) Offset(0f, remaining) else Offset(remaining, 0f)
                                    }
                                }
                            } else {
                                travel += delta
                                val gain = if (bluetooth) GAIN else {
                                    val elapsed = (time - lastTime).coerceAtLeast(1L)
                                    val speed = delta.getDistance() / density / elapsed
                                    GAIN * (1f + speed * ACCELERATION).coerceAtMost(MAX_BOOST)
                                }
                                unsent += delta / density * gain
                                if (travel.getDistance() > slop) moved = true
                                if (moved && time - lastSent >= sendInterval) {
                                    flush()
                                    lastSent = time
                                }
                            }
                        }
                        lastTime = time
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) {
                            if (!twoFingers && moved) flush()
                            if (!moved && time - down.uptimeMillis < TAP_MS) {
                                if (!twoFingers) click(tap)
                                else if (rightClickPossible) rightTap?.let(::click)
                            }
                            break
                        }
                    }
                }
            },
    )
}
