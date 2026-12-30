package com.auranotes.android

import com.auranotes.android.feature.ink.Cancellable
import com.auranotes.android.feature.ink.GestureScheduler
import com.auranotes.android.feature.ink.SpenGestureController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpenGestureControllerTest {

    private class FakeScheduler : GestureScheduler {
        var time = 0L
        private data class Task(val runAt: Long, val action: () -> Unit, var cancelled: Boolean = false)
        private val tasks = mutableListOf<Task>()

        override fun nowMs(): Long = time

        override fun schedule(delayMs: Long, action: () -> Unit): Cancellable {
            val task = Task(time + delayMs, action)
            tasks.add(task)
            return object : Cancellable {
                override fun cancel() { task.cancelled = true }
            }
        }

        fun advanceBy(ms: Long) {
            val target = time + ms
            while (true) {
                val next = tasks
                    .filter { !it.cancelled && it.runAt <= target }
                    .minByOrNull { it.runAt } ?: break
                time = next.runAt
                next.cancelled = true
                next.action()
            }
            time = target
        }
    }

    @Test
    fun holdPastThresholdArmsMomentaryEraserAndReleases() {
        val sched = FakeScheduler()
        var eraser = false
        var doublePresses = 0
        var clicks = 0
        val ctrl = SpenGestureController(
            holdMs = { 250L },
            onEraser = { eraser = it },
            onDoublePress = { doublePresses++ },
            onHoverClick = { clicks++ },
            scheduler = sched
        )

        ctrl.onKeyDown()
        sched.advanceBy(249)
        assertFalse(eraser)
        sched.advanceBy(1)
        assertTrue(eraser)
        ctrl.onKeyUp()
        assertFalse(eraser)
        assertEquals(0, doublePresses)
        assertEquals(0, clicks)
    }

    @Test
    fun singleHoverClickTogglesAfterWindow() {
        val sched = FakeScheduler()
        var clicks = 0
        val ctrl = SpenGestureController(
            holdMs = { 250L },
            onEraser = {},
            onDoublePress = {},
            onHoverClick = { clicks++ },
            scheduler = sched
        )

        ctrl.onKeyDown()
        sched.advanceBy(80)
        ctrl.onKeyUp()
        assertEquals(0, clicks)
        sched.advanceBy(450)
        assertEquals(1, clicks)
    }

    @Test
    fun doublePressOpensQuickPalette() {
        val sched = FakeScheduler()
        var doublePresses = 0
        var clicks = 0
        val ctrl = SpenGestureController(
            holdMs = { 250L },
            onEraser = {},
            onDoublePress = { doublePresses++ },
            onHoverClick = { clicks++ },
            scheduler = sched
        )

        ctrl.onKeyDown()
        sched.advanceBy(60)
        ctrl.onKeyUp()
        sched.advanceBy(150)
        ctrl.onKeyDown()
        sched.advanceBy(60)
        ctrl.onKeyUp()

        assertEquals(1, doublePresses)
        assertEquals(0, clicks)
    }

    @Test
    fun keySourceIgnoresConflictingPointerSamples() {
        val sched = FakeScheduler()
        var eraser = false
        val ctrl = SpenGestureController(
            holdMs = { 200L },
            onEraser = { eraser = it },
            onDoublePress = {},
            onHoverClick = {},
            scheduler = sched
        )

        ctrl.onKeyDown()
        ctrl.onStylusEvent(SpenGestureController.EventKind.MOVE, barrelPressed = false, pressure = 0.5f)
        sched.advanceBy(220)
        assertTrue(eraser)
        ctrl.onKeyUp()
        assertFalse(eraser)
    }
}
