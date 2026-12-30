package com.auranotes.android.feature.ink

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Scheduler interface so SpenGestureController can be deterministically unit-tested on JVM.
 */
interface GestureScheduler {
    fun nowMs(): Long
    fun schedule(delayMs: Long, action: () -> Unit): Cancellable
}

interface Cancellable {
    fun cancel()
}

/**
 * Exact Kotlin port of `src/utils/spenGesture.ts`.
 * Handles S-Pen / stylus barrel button hold-to-erase, single hover click toggle,
 * and double-press (<= 450ms) Quick Palette trigger with key-event priority.
 */
class SpenGestureController(
    private val holdMs: () -> Long,
    private val onEraser: (active: Boolean) -> Unit,
    private val onDoublePress: () -> Unit,
    private val onHoverClick: () -> Unit,
    private val scheduler: GestureScheduler
) {
    private enum class Source { KEY, BARREL }

    private data class PressState(
        var source: Source,
        val started: Long,
        val delay: Long,
        var armed: Boolean = false,
        var touched: Boolean = false
    )

    private var press: PressState? = null
    private var holdTask: Cancellable? = null
    private var releaseTask: Cancellable? = null
    private var possibleReleaseAt: Long? = null
    private var clickTask: Cancellable? = null
    private var lastClick: Long? = null
    private var sawContactBarrel = false

    var tipDown: Boolean = false
        private set

    private fun cancelClick() {
        clickTask?.cancel()
        clickTask = null
    }

    private fun flushClick() {
        if (clickTask == null) return
        cancelClick()
        lastClick = null
        onHoverClick()
    }

    private fun cancelRelease() {
        releaseTask?.cancel()
        releaseTask = null
        possibleReleaseAt = null
    }

    private fun scheduleHold() {
        holdTask?.cancel()
        val p = press ?: return
        if (p.armed) return
        val remaining = (p.delay - (scheduler.nowMs() - p.started)).coerceAtLeast(0L)
        holdTask = scheduler.schedule(remaining) {
            val active = press ?: return@schedule
            if (possibleReleaseAt != null) return@schedule
            active.armed = true
            lastClick = null
            onEraser(true)
        }
    }

    private fun finish(allowClick: Boolean) {
        val now = possibleReleaseAt ?: scheduler.nowMs()
        cancelRelease()
        holdTask?.cancel()
        holdTask = null
        val p = press ?: return
        press = null
        sawContactBarrel = false

        if (p.armed) {
            onEraser(false)
        }

        if (!allowClick || p.armed || (now - p.started) >= p.delay) {
            lastClick = null
        } else if (lastClick != null && (p.started - lastClick!!) <= DOUBLE_PRESS_WINDOW_MS) {
            lastClick = null
            onDoublePress()
        } else {
            lastClick = now
            if (!p.touched) {
                clickTask = scheduler.schedule(DOUBLE_PRESS_WINDOW_MS) { flushClick() }
            }
        }
    }

    private fun begin(source: Source) {
        val hadPossibleRelease = possibleReleaseAt != null
        cancelRelease()
        val existing = press
        if (existing != null) {
            if (source == Source.KEY) existing.source = Source.KEY
            if (hadPossibleRelease) scheduleHold()
            return
        }
        cancelClick()
        press = PressState(
            source = source,
            started = scheduler.nowMs(),
            delay = holdMs().coerceIn(120L, 600L),
            touched = tipDown
        )
        scheduleHold()
    }

    fun onKeyDown() = begin(Source.KEY)

    fun onKeyUp() {
        if (press?.source == Source.KEY) finish(allowClick = true)
    }

    fun onStylusEvent(
        kind: EventKind,
        barrelPressed: Boolean,
        pressure: Float,
        allowStart: Boolean = true
    ) {
        val wasDown = tipDown
        if (kind == EventKind.CANCEL) {
            tipDown = false
            if (possibleReleaseAt != null) {
                cancelRelease()
                scheduleHold()
            }
            return
        }

        tipDown = when (kind) {
            EventKind.DOWN -> true
            EventKind.UP -> false
            EventKind.MOVE -> pressure > 0f
            EventKind.HOVER -> false
            EventKind.CANCEL -> false
        }

        if (tipDown && press != null) press?.touched = true
        if (tipDown && !wasDown && !barrelPressed) flushClick()

        // Explicit Android 14+ hardware key edges take precedence over pointer button bits.
        if (press?.source == Source.KEY) return

        if (barrelPressed && kind != EventKind.UP) {
            if (allowStart || press != null) {
                begin(Source.BARREL)
                if (tipDown) sawContactBarrel = true
            }
            return
        }

        if (!barrelPressed && press?.source == Source.BARREL) {
            if (tipDown && wasDown && kind == EventKind.MOVE && sawContactBarrel) {
                // Debounce brief contact barrel bit drops on Samsung digitizers
                if (releaseTask == null) {
                    possibleReleaseAt = scheduler.nowMs()
                    releaseTask = scheduler.schedule(CONTACT_DROP_DEBOUNCE_MS) { finish(allowClick = true) }
                }
            } else {
                finish(allowClick = true)
            }
        }
    }

    fun reset() {
        cancelClick()
        finish(allowClick = false)
        tipDown = false
        lastClick = null
    }

    enum class EventKind { DOWN, MOVE, UP, HOVER, CANCEL }

    companion object {
        const val DOUBLE_PRESS_WINDOW_MS = 450L
        const val CONTACT_DROP_DEBOUNCE_MS = 80L
    }
}

/**
 * Synthesizes Aura's subtle 70ms S-Pen sine chime on a background thread:
 * - Eraser armed: 360Hz -> 200Hz
 * - Pen restored: 720Hz -> 980Hz
 */
object SpenAudioChime {
    private val executor = Executors.newSingleThreadExecutor()

    fun playEraserArmed() = playSweep(startHz = 360.0, endHz = 200.0)
    fun playPenRestored() = playSweep(startHz = 720.0, endHz = 980.0)

    private fun playSweep(startHz: Double, endHz: Double) {
        executor.execute {
            runCatching {
                val sampleRate = 24000
                val durationMs = 70
                val numSamples = sampleRate * durationMs / 1000
                val samples = ShortArray(numSamples)
                var phase = 0.0
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / numSamples
                    val freq = startHz + (endHz - startHz) * t
                    phase += 2.0 * PI * freq / sampleRate
                    val envelope = 0.08 * exp(-t * 4.5)
                    samples[i] = (sin(phase) * envelope * Short.MAX_VALUE).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(90)
                track.stop()
                track.release()
            }
        }
    }
}
