package com.marvinformatics.frameremote.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DirectionalStepsTest {
    @Test
    fun emitsOnlyAfterEachThresholdAndKeepsLeftoverTravel() {
        val steps = DirectionalSteps(28f)
        val keys = mutableListOf<String>()
        steps.move(20f, 0f, keys::add)
        assertEquals(emptyList<String>(), keys)
        steps.move(12f, 0f, keys::add)
        steps.move(0f, 0f, keys::add)
        assertEquals(listOf("KEY_RIGHT"), keys)
        steps.move(24f, 0f, keys::add)
        steps.move(56f, 0f, keys::add)
        assertEquals(List(4) { "KEY_RIGHT" }, keys)
    }

    @Test
    fun canTurnAndReverseWithinTheSameGesture() {
        val steps = DirectionalSteps(28f)
        val keys = mutableListOf<String>()
        steps.move(28f, 4f, keys::add)
        steps.move(3f, -28f, keys::add)
        steps.move(0f, 28f, keys::add)
        steps.move(-28f, 0f, keys::add)
        assertEquals(listOf("KEY_RIGHT", "KEY_UP", "KEY_DOWN", "KEY_LEFT"), keys)
    }
}
