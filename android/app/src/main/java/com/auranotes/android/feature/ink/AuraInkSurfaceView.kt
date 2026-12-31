package com.auranotes.android.feature.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.viewinterop.AndroidView
import androidx.input.motionprediction.MotionEventPredictor
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.ArrowPoint
import com.auranotes.android.core.model.EraserMode
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.SelectMode
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokeLayer
import com.auranotes.android.core.model.StrokePoint
import com.auranotes.android.core.model.WritingOptions
import com.auranotes.android.core.ui.theme.parseHexColor
import java.util.UUID
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max

data class InkCanvasConfig(
    val notePageKey: String,
    val strokes: List<Stroke>,
    val inkBackground: InkBackground,
    val pageColor: String?,
    val pageLayout: PageLayout,
    val isDark: Boolean,
    val isTablet: Boolean,
    val activeTool: PenTool,
    val lastWritingTool: PenTool = PenTool.FOUNTAIN,
    val penColor: String,
    val penWidth: Double,
    val eraserWidth: Double,
    val eraserMode: EraserMode,
    val stylusOnly: Boolean,
    val writingOptions: WritingOptions,
    val spenHoldEraseMs: Long,
    val spenDoublePressEnabled: Boolean,
    val camera: PageCamera,
    val autoFit: Boolean,
    val arrows: List<NoteArrow> = emptyList(),
    val arrowTargets: List<ArrowTarget> = emptyList(),
    val layerOrder: List<String>? = null,
    val selectMode: SelectMode = SelectMode.RECT,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedArrowId: String? = null,
    val selectionTransform: InkTransform? = null,
    val arrowCreateKind: ArrowKind? = null,
    val pdfImageDataUri: String? = null,
    /**
     * Minimum z-rank among positioned [PageObject]s on this page (or `null` if no objects exist).
     * When non-null, `dryBitmap` only draws ink/arrows strictly below this rank so higher-ranked
     * ink/arrows interleave cleanly with images, text boxes, and tables in `PageObjectsOverlay`.
     */
    val objectsMinRank: Int? = null
)

/**
 * Flicker-free 120Hz hardware-accelerated ink canvas using a cached `dryBitmap` +
 * live active stroke overlay (replaces `CanvasFrontBufferedRenderer` which flickers on
 * MediaTek / Android 17). Features:
 * - Velocity-adaptive `StrokeSmoother` to damp 240Hz S-Pen micro-jitter and pressure spikes
 * - Pixel-identical live vs baked stroke rendering via `drawSingleStrokeInScene`
 * - Clamped `MotionEventPredictor` tip preview (never baked into saved ink)
 * - Strict palm rejection (`ACTION_POINTER_DOWN` stylus takeover, 280ms post-stylus cooldown,
 *   touchMajor palm size rejection, 8dp finger pan slop)
 */
@SuppressLint("ViewConstructor")
class AuraInkSurfaceView(context: Context) : View(context) {

    var onStrokeCommitted: ((Stroke) -> Unit)? = null
    var onEraseBatchFinished: ((before: List<Stroke>, after: List<Stroke>) -> Unit)? = null
    var onCameraChanged: ((PageCamera, manual: Boolean) -> Unit)? = null
    var onCanvasInteracted: (() -> Unit)? = null
    var onBarrelEraserChanged: ((Boolean) -> Unit)? = null
    var onBarrelDoublePress: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onBarrelHoverClick: (() -> Unit)? = null
    var onViewportMeasured: ((width: Int, height: Int) -> Unit)? = null
    var onHoverCursorChanged: ((HoverCursorUi?) -> Unit)? = null
    var onMarqueeFinished: ((MarqueeGeometry) -> Unit)? = null
    var onTapSelect: ((PagePoint) -> Unit)? = null
    var onArrowCreated: ((NoteArrow) -> Unit)? = null
    var onPageFingerTap: ((PagePoint, screenX: Float, screenY: Float) -> Unit)? = null
    var onStylusDrawStarted: (() -> Unit)? = null
    var onStylusSwitchToDraw: (() -> Unit)? = null
    var onErasePreviewChanged: ((List<Stroke>?) -> Unit)? = null

    /**
     * Optional non-touchable companion view mounted ABOVE positioned page objects so live wet ink,
     * active marquee, and draft arrows render on top of images/text/tables at 120Hz.
     */
    var liveOverlayView: AuraLiveInkOverlayView? = null
        set(value) {
            field = value
            value?.host = this
            value?.invalidate()
        }

    private val renderer = AuraCanvasRenderer()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var motionPredictor: MotionEventPredictor? = null

    private var dryBitmap: Bitmap? = null
    private var dryCanvas: Canvas? = null
    private var dryDirty: Boolean = true

    private var config: InkCanvasConfig = InkCanvasConfig(
        notePageKey = "",
        strokes = emptyList(),
        inkBackground = InkBackground.NONE,
        pageColor = null,
        pageLayout = PageLayout.PORTRAIT,
        isDark = false,
        isTablet = true,
        activeTool = PenTool.FOUNTAIN,
        penColor = "#1e293b",
        penWidth = 4.0,
        eraserWidth = 24.0,
        eraserMode = EraserMode.OBJECT,
        stylusOnly = true,
        writingOptions = WritingOptions(),
        spenHoldEraseMs = 250L,
        spenDoublePressEnabled = true,
        camera = PageCamera(),
        autoFit = true
    )

    private var localCommittedStrokes: List<Stroke> = emptyList()
    private var currentScene: RenderScene = RenderScene(
        strokes = emptyList(),
        inkBackground = InkBackground.NONE,
        pageColor = null,
        pageLayout = PageLayout.PORTRAIT,
        isDark = false,
        isTablet = true,
        camera = PageCamera(),
        pageWidth = 794f,
        pageHeight = 1123f
    )

    // Active stroke state
    private val strokeSmoother = StrokeSmoother()
    private var activeStrokePoints: MutableList<StrokePoint>? = null
    private var activeStrokePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activeStrokeIsStylus: Boolean = false
    private var activeStrokeTool: PenTool = PenTool.FOUNTAIN
    private var activeStrokeColor: String = "#1e293b"
    private var activeStrokeWidth: Double = 4.0
    private var lastRawPoint: StrokePoint? = null

    private var isMomentaryEraserActive: Boolean = false
    private var lastHoverScreenX: Float = 0f
    private var lastHoverScreenY: Float = 0f
    private var lastStylusActivityMs: Long = 0L

    // Active erase drag state (single atomic undo step per drag)
    private var erasePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var eraseIsStylus: Boolean = false
    private var eraseBeforeSnapshot: List<Stroke>? = null
    private var eraseWorkingList: List<Stroke>? = null
    private var eraseChanged: Boolean = false

    // Active marquee / arrow creation / text tap state
    private var marqueePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var marqueeDownScreenX: Float = 0f
    private var marqueeDownScreenY: Float = 0f
    private var liveMarquee: MarqueeGeometry? = null
    private var liveMarqueePoints: MutableList<PagePoint> = mutableListOf()

    private var arrowPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var liveArrowDraft: NoteArrow? = null
    private var snapHighlightTarget: ArrowTarget? = null
    private var snapHighlightPoint: PagePoint? = null

    private var fingerTapCandidate: Boolean = false
    private var fingerTapDownX: Float = 0f
    private var fingerTapDownY: Float = 0f
    private var fingerTapDownTimeMs: Long = 0L

    // Pan / Pinch gesture state
    private var isPanning: Boolean = false
    private var panEngaged: Boolean = false
    private var panPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var panDownX: Float = 0f
    private var panDownY: Float = 0f
    private var lastPanX: Float = 0f
    private var lastPanY: Float = 0f
    private var isPinching: Boolean = false
    private var pinchStartDist: Float = 0f
    private var pinchStartZoom: Float = 1f
    private var pinchAnchorPageX: Float = 0f
    private var pinchAnchorPageY: Float = 0f
    private var pinchEngaged: Boolean = false
    private var velocityTracker: VelocityTracker? = null
    private var inertiaRunning: Boolean = false
    private var inertiaVx: Float = 0f
    private var inertiaVy: Float = 0f
    private var lastInertiaTime: Long = 0L

    private val panSlopPx: Float
        get() = 8f * resources.displayMetrics.density

    private val palmTouchMajorLimitPx: Float
        get() = 28f * resources.displayMetrics.density

    private val handlerScheduler = object : GestureScheduler {
        override fun nowMs(): Long = SystemClock.uptimeMillis()
        override fun schedule(delayMs: Long, action: () -> Unit): Cancellable {
            val r = Runnable { action() }
            mainHandler.postDelayed(r, delayMs)
            return object : Cancellable {
                override fun cancel() { mainHandler.removeCallbacks(r) }
            }
        }
    }

    val spenGesture = SpenGestureController(
        holdMs = { config.spenHoldEraseMs },
        onEraser = { active ->
            isMomentaryEraserActive = active
            if (active) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                SpenAudioChime.playEraserArmed()
            } else {
                SpenAudioChime.playPenRestored()
            }
            onBarrelEraserChanged?.invoke(active)
        },
        onDoublePress = {
            if (config.spenDoublePressEnabled) {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onBarrelDoublePress?.invoke(lastHoverScreenX, lastHoverScreenY)
            }
        },
        onHoverClick = {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onBarrelHoverClick?.invoke()
        },
        scheduler = handlerScheduler
    )

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        motionPredictor = MotionEventPredictor.newInstance(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            dryBitmap?.recycle()
            dryBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            dryCanvas = Canvas(dryBitmap!!)
            dryDirty = true
            onViewportMeasured?.invoke(w, h)
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopInertia()
        releaseRenderer()
    }

    fun releaseRenderer() {
        spenGesture.reset()
        onHoverCursorChanged?.invoke(null)
        motionPredictor = null
        dryBitmap?.recycle()
        dryBitmap = null
        dryCanvas = null
    }

    private fun strokeListsEquivalent(a: List<Stroke>, b: List<Stroke>): Boolean {
        if (a === b) return true
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i].id != b[i].id || a[i].points.size != b[i].points.size) return false
        }
        return true
    }

    fun updateConfig(newConfig: InkCanvasConfig) {
        val pageChanged = config.notePageKey != newConfig.notePageKey
        val scenePropsChanged = pageChanged ||
            config.inkBackground != newConfig.inkBackground ||
            config.pageColor != newConfig.pageColor ||
            config.pageLayout != newConfig.pageLayout ||
            config.isDark != newConfig.isDark ||
            config.isTablet != newConfig.isTablet ||
            config.camera != newConfig.camera ||
            config.arrows != newConfig.arrows ||
            config.arrowTargets != newConfig.arrowTargets ||
            config.layerOrder != newConfig.layerOrder ||
            config.selectedStrokeIds != newConfig.selectedStrokeIds ||
            config.selectedArrowId != newConfig.selectedArrowId ||
            config.selectionTransform != newConfig.selectionTransform ||
            config.pdfImageDataUri != newConfig.pdfImageDataUri ||
            config.objectsMinRank != newConfig.objectsMinRank

        val strokesChanged = pageChanged || !strokeListsEquivalent(localCommittedStrokes, newConfig.strokes)
        config = newConfig

        if (strokesChanged && eraseWorkingList == null) {
            localCommittedStrokes = newConfig.strokes
        }

        if (scenePropsChanged || strokesChanged) {
            rebuildSceneDescriptor()
            dryDirty = true
            invalidate()
        }
    }

    private fun rebuildSceneDescriptor() {
        val cfg = config
        val displayStrokes = eraseWorkingList ?: localCommittedStrokes
        val (pageW, pageH) = AuraStrokeMath.getPageDimensions(cfg.pageLayout, displayStrokes)
        currentScene = RenderScene(
            strokes = displayStrokes,
            inkBackground = cfg.inkBackground,
            pageColor = cfg.pageColor,
            pageLayout = cfg.pageLayout,
            isDark = cfg.isDark,
            isTablet = cfg.isTablet,
            camera = cfg.camera,
            pageWidth = pageW,
            pageHeight = pageH,
            arrows = cfg.arrows,
            arrowTargets = cfg.arrowTargets,
            layerOrder = cfg.layerOrder,
            selectedStrokeIds = cfg.selectedStrokeIds,
            selectedArrowId = cfg.selectedArrowId,
            selectionTransform = cfg.selectionTransform,
            pdfImageDataUri = cfg.pdfImageDataUri,
            maxRankExclusive = cfg.objectsMinRank
        )
    }

    private fun invalidateLiveOverlay() {
        val overlay = liveOverlayView
        if (overlay != null) {
            overlay.invalidate()
        } else {
            invalidate()
        }
    }

    internal fun drawLiveOverlayOn(canvas: Canvas) {
        val pts = activeStrokePoints
        if (!pts.isNullOrEmpty()) {
            val liveStroke = Stroke(
                id = "__live__",
                points = pts,
                color = activeStrokeColor,
                width = activeStrokeWidth,
                tool = activeStrokeTool,
                opacity = if (activeStrokeTool == PenTool.HIGHLIGHTER) 0.4 else null,
                layer = StrokeLayer.FRONT
            )
            renderer.drawSingleStrokeInScene(canvas, currentScene, liveStroke)
        }

        if (liveMarquee != null || liveArrowDraft != null || snapHighlightTarget != null) {
            renderer.drawLiveOverlay(
                canvas = canvas,
                scene = currentScene,
                liveMarquee = liveMarquee,
                liveArrowDraft = liveArrowDraft,
                snapHighlightTarget = snapHighlightTarget,
                snapHighlightPoint = snapHighlightPoint
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = dryBitmap
        val dc = dryCanvas
        if (bmp != null && dc != null && width > 0 && height > 0) {
            if (dryDirty) {
                renderer.drawScene(dc, width, height, currentScene)
                dryDirty = false
            }
            canvas.drawBitmap(bmp, 0f, 0f, null)
        } else {
            renderer.drawScene(canvas, width, height, currentScene)
        }

        if (liveOverlayView == null) {
            drawLiveOverlayOn(canvas)
        }
    }

    private fun effectiveTool(eventToolType: Int): PenTool {
        if (eventToolType == MotionEvent.TOOL_TYPE_ERASER || isMomentaryEraserActive) {
            return PenTool.ERASER
        }
        return config.activeTool
    }

    private fun isStylusType(toolType: Int): Boolean =
        toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER

    private fun isBarrelPressed(event: MotionEvent): Boolean {
        val bs = event.buttonState
        return (bs and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
            (bs and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0 ||
            (bs and MotionEvent.BUTTON_SECONDARY) != 0
    }

    private fun findStylusPointerIndex(event: MotionEvent): Int {
        for (i in 0 until event.pointerCount) {
            if (isStylusType(event.getToolType(i))) return i
        }
        return -1
    }

    private fun isFingerPanBlocked(event: MotionEvent, index: Int): Boolean {
        if (!config.stylusOnly) return false
        val now = SystemClock.uptimeMillis()
        if (now - lastStylusActivityMs < STYLUS_COOLDOWN_MS) return true
        if (event.getTouchMajor(index) > palmTouchMajorLimitPx) return true
        return false
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(0)
        if (!isStylusType(toolType)) return super.onHoverEvent(event)

        lastStylusActivityMs = SystemClock.uptimeMillis()
        lastHoverScreenX = event.x
        lastHoverScreenY = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> {
                spenGesture.onStylusEvent(
                    kind = SpenGestureController.EventKind.HOVER,
                    barrelPressed = isBarrelPressed(event),
                    pressure = 0f
                )
                val tool = effectiveTool(toolType)
                if (tool == PenTool.ERASER) {
                    onHoverCursorChanged?.invoke(
                        HoverCursorUi(
                            screenX = event.x,
                            screenY = event.y,
                            radiusPx = config.eraserWidth.toFloat() * config.camera.zoom,
                            isEraser = true,
                            colorInt = parseHexColor(config.penColor)
                        )
                    )
                } else {
                    // Let Samsung's native S-Pen hover indicator render cleanly with zero duplicate churn
                    onHoverCursorChanged?.invoke(null)
                }
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                onHoverCursorChanged?.invoke(null)
                return true
            }
        }
        return super.onHoverEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        motionPredictor?.record(event)
        val action = event.actionMasked
        val actionIndex = event.actionIndex
        val stylusIndex = findStylusPointerIndex(event)

        // Update S-Pen gesture controller whenever any stylus pointer is present
        if (stylusIndex >= 0) {
            val sToolType = event.getToolType(stylusIndex)
            lastStylusActivityMs = SystemClock.uptimeMillis()
            lastHoverScreenX = event.getX(stylusIndex)
            lastHoverScreenY = event.getY(stylusIndex)
            val kind = when {
                action == MotionEvent.ACTION_DOWN && stylusIndex == actionIndex -> SpenGestureController.EventKind.DOWN
                action == MotionEvent.ACTION_POINTER_DOWN && stylusIndex == actionIndex -> SpenGestureController.EventKind.DOWN
                action == MotionEvent.ACTION_UP && stylusIndex == actionIndex -> SpenGestureController.EventKind.UP
                action == MotionEvent.ACTION_POINTER_UP && stylusIndex == actionIndex -> SpenGestureController.EventKind.UP
                action == MotionEvent.ACTION_CANCEL -> SpenGestureController.EventKind.CANCEL
                else -> SpenGestureController.EventKind.MOVE
            }
            spenGesture.onStylusEvent(
                kind = kind,
                barrelPressed = isBarrelPressed(event),
                pressure = event.getPressure(stylusIndex)
            )
            onHoverCursorChanged?.invoke(null)
            if (isStylusType(sToolType) && (activeStrokeIsStylus || eraseIsStylus)) {
                // Continue handling stylus stroke/erase even while palm touches screen
            }
        }

        val isCanceled = action == MotionEvent.ACTION_CANCEL ||
            ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) &&
                (event.flags and MotionEvent.FLAG_CANCELED) != 0)

        if (isCanceled) {
            cancelActiveStroke()
            finishEraseDrag(commit = false)
            cancelMarqueeAndArrow()
            cancelPanAndPinch()
            return true
        }

        // Ignore all non-stylus pointer events while a stylus stroke or erase is active
        if ((activeStrokePoints != null && activeStrokeIsStylus) ||
            (eraseBeforeSnapshot != null && eraseIsStylus)
        ) {
            when (action) {
                MotionEvent.ACTION_MOVE -> {
                    if (activeStrokePoints != null) {
                        val idx = event.findPointerIndex(activeStrokePointerId)
                        if (idx >= 0) appendStrokeSamples(event, idx)
                    } else if (eraseBeforeSnapshot != null) {
                        val idx = event.findPointerIndex(erasePointerId)
                        if (idx >= 0) applyEraseSamples(event, idx)
                    }
                }
                MotionEvent.ACTION_POINTER_UP,
                MotionEvent.ACTION_UP -> {
                    val upId = event.getPointerId(actionIndex)
                    if (upId == activeStrokePointerId && activeStrokePoints != null) {
                        commitActiveStroke()
                    } else if (upId == erasePointerId && eraseBeforeSnapshot != null) {
                        finishEraseDrag(commit = true)
                    }
                }
            }
            return true
        }

        // Stylus touchdown while a resting palm/finger was already down: immediately take over!
        if (action == MotionEvent.ACTION_POINTER_DOWN && isStylusType(event.getToolType(actionIndex))) {
            fingerTapCandidate = false
            cancelPanAndPinch()
            onCanvasInteracted?.invoke()
            var tool = effectiveTool(event.getToolType(actionIndex))
            if (tool == PenTool.TEXT) {
                onStylusSwitchToDraw?.invoke()
                tool = if (config.lastWritingTool.isWritingTool) config.lastWritingTool else PenTool.FOUNTAIN
            }
            if (tool.isWritingTool) {
                onStylusDrawStarted?.invoke()
                startStroke(event, actionIndex, tool, isStylus = true)
            } else if (tool == PenTool.ERASER) {
                onStylusDrawStarted?.invoke()
                startEraseDrag(event, actionIndex, isStylus = true)
            }
            return true
        }

        // Two-finger pinch/pan (only when no stylus is present)
        if (event.pointerCount >= 2 && stylusIndex < 0) {
            val allFingers = (0 until event.pointerCount).all { !isStylusType(event.getToolType(it)) }
            if (allFingers) {
                fingerTapCandidate = false
                cancelActiveStroke()
                finishEraseDrag(commit = false)
                cancelMarqueeAndArrow()
                handlePinch(event)
                return true
            }
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                stopInertia()
                onCanvasInteracted?.invoke()
                val toolType = event.getToolType(actionIndex)
                val stylus = isStylusType(toolType)

                // Arrow create-by-drag mode (works with both stylus and touch)
                val createKind = config.arrowCreateKind
                if (createKind != null) {
                    startArrowCreate(event, actionIndex, createKind)
                    return true
                }

                var tool = effectiveTool(toolType)
                // Match Web App: touching S-Pen in Text mode immediately resumes drawing
                if (stylus && tool == PenTool.TEXT) {
                    onStylusSwitchToDraw?.invoke()
                    tool = if (config.lastWritingTool.isWritingTool) config.lastWritingTool else PenTool.FOUNTAIN
                }
                if (tool == PenTool.SELECT) {
                    startMarquee(event, actionIndex)
                    return true
                }
                if (tool == PenTool.TEXT) {
                    if (!isFingerPanBlocked(event, actionIndex)) {
                        fingerTapCandidate = true
                        fingerTapDownX = event.getX(actionIndex)
                        fingerTapDownY = event.getY(actionIndex)
                        fingerTapDownTimeMs = event.eventTime
                        startPan(event, actionIndex)
                    }
                    return true
                }

                if (stylus || !config.stylusOnly) {
                    if (tool.isWritingTool) {
                        onStylusDrawStarted?.invoke()
                        startStroke(event, actionIndex, tool, isStylus = stylus)
                        return true
                    } else if (tool == PenTool.ERASER) {
                        onStylusDrawStarted?.invoke()
                        startEraseDrag(event, actionIndex, isStylus = stylus)
                        return true
                    }
                }
                // Finger in Draw mode (stylusOnly == true): allow smooth pan AND single/double-tap element/text interactions
                if (!isFingerPanBlocked(event, actionIndex)) {
                    fingerTapCandidate = true
                    fingerTapDownX = event.getX(actionIndex)
                    fingerTapDownY = event.getY(actionIndex)
                    fingerTapDownTimeMs = event.eventTime
                    startPan(event, actionIndex)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isPinching) {
                    handlePinch(event)
                    return true
                }
                if (liveArrowDraft != null) {
                    val idx = event.findPointerIndex(arrowPointerId)
                    if (idx >= 0) updateArrowCreate(event, idx)
                    return true
                }
                if (liveMarquee != null) {
                    val idx = event.findPointerIndex(marqueePointerId)
                    if (idx >= 0) updateMarquee(event, idx)
                    return true
                }
                if (fingerTapCandidate) {
                    val idx = event.findPointerIndex(panPointerId).takeIf { it >= 0 } ?: 0
                    if (hypot(event.getX(idx) - fingerTapDownX, event.getY(idx) - fingerTapDownY) >= panSlopPx) {
                        fingerTapCandidate = false
                    }
                }
                if (activeStrokePoints != null) {
                    val idx = event.findPointerIndex(activeStrokePointerId)
                    if (idx >= 0) appendStrokeSamples(event, idx)
                    return true
                }
                if (eraseBeforeSnapshot != null) {
                    val idx = event.findPointerIndex(erasePointerId)
                    if (idx >= 0) applyEraseSamples(event, idx)
                    return true
                }
                if (isPanning) {
                    val idx = event.findPointerIndex(panPointerId)
                    if (idx >= 0) {
                        if (config.stylusOnly && event.getTouchMajor(idx) > palmTouchMajorLimitPx) {
                            fingerTapCandidate = false
                            cancelPanAndPinch()
                        } else {
                            continuePan(event, idx)
                        }
                    }
                    return true
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upId = event.getPointerId(actionIndex)
                if (isPinching && event.pointerCount <= 2) {
                    isPinching = false
                    pinchEngaged = false
                    val remainingIdx = if (actionIndex == 0) 1 else 0
                    if (!isFingerPanBlocked(event, remainingIdx)) {
                        startPan(event, remainingIdx)
                    }
                    return true
                }
                if (upId == activeStrokePointerId && activeStrokePoints != null) {
                    commitActiveStroke()
                    return true
                }
                if (upId == erasePointerId && eraseBeforeSnapshot != null) {
                    finishEraseDrag(commit = true)
                    return true
                }
                if (upId == panPointerId && isPanning) {
                    cancelPanAndPinch()
                    return true
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (isPinching) {
                    isPinching = false
                    pinchEngaged = false
                    return true
                }
                if (liveArrowDraft != null) {
                    finishArrowCreate()
                    return true
                }
                if (liveMarquee != null) {
                    finishMarquee(event)
                    return true
                }
                if (fingerTapCandidate) {
                    val elapsed = event.eventTime - fingerTapDownTimeMs
                    val sx = fingerTapDownX
                    val sy = fingerTapDownY
                    fingerTapCandidate = false
                    cancelPanAndPinch()
                    if (elapsed <= FINGER_TAP_MAX_MS) {
                        val px = config.camera.screenToPageX(sx).toDouble()
                        val py = config.camera.screenToPageY(sy).toDouble()
                        onPageFingerTap?.invoke(PagePoint(px, py), sx, sy)
                    }
                    return true
                }
                if (activeStrokePoints != null) {
                    commitActiveStroke()
                    return true
                }
                if (eraseBeforeSnapshot != null) {
                    finishEraseDrag(commit = true)
                    return true
                }
                if (isPanning) {
                    finishPanWithInertia()
                    return true
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun toStrokePoint(x: Float, y: Float, pressure: Float, timeMs: Long): StrokePoint {
        val cam = config.camera
        val p = if (config.writingOptions.pressure) pressure.toDouble() else 0.5
        return StrokePoint(
            x = cam.screenToPageX(x).toDouble(),
            y = cam.screenToPageY(y).toDouble(),
            pressure = if (p > 0.0) p.coerceIn(0.05, 1.0) else 0.5,
            time = timeMs
        )
    }

    private fun startStroke(event: MotionEvent, index: Int, tool: PenTool, isStylus: Boolean) {
        activeStrokePointerId = event.getPointerId(index)
        activeStrokeIsStylus = isStylus
        activeStrokeTool = tool
        activeStrokeColor = config.penColor
        activeStrokeWidth = config.penWidth
        val raw = toStrokePoint(
            event.getX(index),
            event.getY(index),
            event.getPressure(index),
            event.eventTime
        )
        val first = strokeSmoother.reset(raw)
        activeStrokePoints = mutableListOf(first)
        lastRawPoint = raw
        invalidateLiveOverlay()
    }

    private fun appendStrokeSamples(event: MotionEvent, index: Int) {
        val pts = activeStrokePoints ?: return
        var added = false

        fun accept(raw: StrokePoint) {
            lastRawPoint = raw
            val smoothed = strokeSmoother.filter(raw)
            val prev = pts.lastOrNull()
            if (prev != null && hypot(smoothed.x - prev.x, smoothed.y - prev.y) < MIN_POINT_SPACING_PAGE_PX) {
                return
            }
            pts.add(smoothed)
            added = true
        }

        val hist = event.historySize
        for (h in 0 until hist) {
            accept(
                toStrokePoint(
                    event.getHistoricalX(index, h),
                    event.getHistoricalY(index, h),
                    event.getHistoricalPressure(index, h),
                    event.getHistoricalEventTime(h)
                )
            )
        }
        accept(
            toStrokePoint(
                event.getX(index),
                event.getY(index),
                event.getPressure(index),
                event.eventTime
            )
        )

        // Consume event cleanly without tip overshoot extrapolation (prevents snap-back on cursive corners)
        if (added) {
            invalidateLiveOverlay()
        }
    }

    private fun commitActiveStroke() {
        val rawPts = activeStrokePoints ?: return
        val finalRaw = lastRawPoint
        if (finalRaw != null) {
            val tail = rawPts.last()
            if (hypot(finalRaw.x - tail.x, finalRaw.y - tail.y) > 0.5) {
                rawPts.add(strokeSmoother.filter(finalRaw))
            }
        }

        activeStrokePoints = null
        activeStrokePointerId = MotionEvent.INVALID_POINTER_ID
        activeStrokeIsStylus = false
        lastRawPoint = null

        val refined = AuraStrokeMath.refineInk(rawPts, config.writingOptions, activeStrokeTool)
        val stroke = Stroke(
            id = UUID.randomUUID().toString(),
            points = refined,
            color = activeStrokeColor,
            width = activeStrokeWidth,
            tool = activeStrokeTool,
            opacity = if (activeStrokeTool == PenTool.HIGHLIGHTER) 0.4 else null,
            layer = StrokeLayer.FRONT
        )
        localCommittedStrokes = localCommittedStrokes + stroke
        rebuildSceneDescriptor()

        val dc = dryCanvas
        if (config.objectsMinRank == null &&
            stroke.tool != PenTool.HIGHLIGHTER &&
            config.pageLayout != PageLayout.CANVAS &&
            dc != null &&
            !dryDirty
        ) {
            // Fast 0.2ms incremental bake — zero full redraw flicker
            renderer.drawSingleStrokeInScene(dc, currentScene, stroke)
        } else {
            dryDirty = true
        }

        invalidate()
        liveOverlayView?.invalidate()
        onStrokeCommitted?.invoke(stroke)
    }

    private fun cancelActiveStroke() {
        if (activeStrokePoints == null) return
        activeStrokePoints = null
        activeStrokePointerId = MotionEvent.INVALID_POINTER_ID
        activeStrokeIsStylus = false
        lastRawPoint = null
        invalidateLiveOverlay()
    }

    private fun startEraseDrag(event: MotionEvent, index: Int, isStylus: Boolean) {
        erasePointerId = event.getPointerId(index)
        eraseIsStylus = isStylus
        eraseBeforeSnapshot = localCommittedStrokes
        eraseWorkingList = localCommittedStrokes
        eraseChanged = false
        applyEraseSamples(event, index)
    }

    private fun applyEraseSamples(event: MotionEvent, index: Int) {
        var list = eraseWorkingList ?: return
        val radius = config.eraserWidth
        var any = false

        val hist = event.historySize
        for (h in 0 until hist) {
            val pt = toStrokePoint(
                event.getHistoricalX(index, h),
                event.getHistoricalY(index, h),
                0.5f,
                event.getHistoricalEventTime(h)
            )
            val res = if (config.eraserMode == EraserMode.PIXEL) {
                AuraStrokeMath.eraseStrokesPartial(list, pt.x, pt.y, radius)
            } else {
                AuraStrokeMath.eraseStrokesNearPoint(list, pt.x, pt.y, radius)
            }
            if (res.hasErased) {
                list = res.remaining
                any = true
            }
        }

        val cur = toStrokePoint(event.getX(index), event.getY(index), 0.5f, event.eventTime)
        val res = if (config.eraserMode == EraserMode.PIXEL) {
            AuraStrokeMath.eraseStrokesPartial(list, cur.x, cur.y, radius)
        } else {
            AuraStrokeMath.eraseStrokesNearPoint(list, cur.x, cur.y, radius)
        }
        if (res.hasErased) {
            list = res.remaining
            any = true
        }

        if (any) {
            eraseWorkingList = list
            eraseChanged = true
            rebuildSceneDescriptor()
            dryDirty = true
            invalidate()
            onErasePreviewChanged?.invoke(list)
        }
    }

    private fun finishEraseDrag(commit: Boolean) {
        val before = eraseBeforeSnapshot ?: return
        val after = eraseWorkingList ?: before
        val changed = eraseChanged
        eraseBeforeSnapshot = null
        eraseWorkingList = null
        eraseChanged = false
        erasePointerId = MotionEvent.INVALID_POINTER_ID
        eraseIsStylus = false
        onErasePreviewChanged?.invoke(null)
        if (commit && changed) {
            localCommittedStrokes = after
            rebuildSceneDescriptor()
            dryDirty = true
            invalidate()
            onEraseBatchFinished?.invoke(before, after)
        } else {
            rebuildSceneDescriptor()
            dryDirty = true
            invalidate()
        }
    }

    private fun cancelPanAndPinch() {
        isPanning = false
        panEngaged = false
        isPinching = false
        pinchEngaged = false
        panPointerId = MotionEvent.INVALID_POINTER_ID
        velocityTracker?.recycle()
        velocityTracker = null
        stopInertia()
    }

    private fun startPan(event: MotionEvent, index: Int) {
        isPanning = true
        panEngaged = false
        panPointerId = event.getPointerId(index)
        panDownX = event.getX(index)
        panDownY = event.getY(index)
        lastPanX = panDownX
        lastPanY = panDownY
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
    }

    private fun continuePan(event: MotionEvent, index: Int) {
        velocityTracker?.addMovement(event)
        val x = event.getX(index)
        val y = event.getY(index)
        if (!panEngaged) {
            if (hypot(x - panDownX, y - panDownY) < panSlopPx) return
            panEngaged = true
            lastPanX = x
            lastPanY = y
            return
        }
        val dx = x - lastPanX
        val dy = y - lastPanY
        lastPanX = x
        lastPanY = y
        val cam = config.camera.copy(
            panX = config.camera.panX + dx,
            panY = config.camera.panY + dy
        )
        config = config.copy(camera = cam)
        rebuildSceneDescriptor()
        dryDirty = true
        onCameraChanged?.invoke(cam, true)
        invalidate()
    }

    private fun finishPanWithInertia() {
        val engaged = panEngaged
        isPanning = false
        panEngaged = false
        panPointerId = MotionEvent.INVALID_POINTER_ID
        val vt = velocityTracker
        velocityTracker = null
        if (vt != null) {
            if (engaged) {
                vt.computeCurrentVelocity(1)
                val vx = vt.xVelocity.coerceIn(-3f, 3f)
                val vy = vt.yVelocity.coerceIn(-3f, 3f)
                if (hypot(vx, vy) >= 0.06f) {
                    inertiaVx = vx
                    inertiaVy = vy
                    lastInertiaTime = SystemClock.uptimeMillis()
                    inertiaRunning = true
                    postOnAnimation(inertiaStep)
                }
            }
            vt.recycle()
        }
    }

    private val inertiaStep = object : Runnable {
        override fun run() {
            if (!inertiaRunning) return
            val now = SystemClock.uptimeMillis()
            val dt = (now - lastInertiaTime).coerceIn(1L, 40L).toFloat()
            lastInertiaTime = now
            val decay = exp(-dt / 180f)
            inertiaVx *= decay
            inertiaVy *= decay
            if (hypot(inertiaVx, inertiaVy) < 0.025f) {
                inertiaRunning = false
                return
            }
            val cam = config.camera.copy(
                panX = config.camera.panX + inertiaVx * dt,
                panY = config.camera.panY + inertiaVy * dt
            )
            config = config.copy(camera = cam)
            rebuildSceneDescriptor()
            dryDirty = true
            onCameraChanged?.invoke(cam, true)
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun stopInertia() {
        inertiaRunning = false
        removeCallbacks(inertiaStep)
    }

    private fun handlePinch(event: MotionEvent) {
        if (event.pointerCount < 2) return
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        val midX = (x0 + x1) * 0.5f
        val midY = (y0 + y1) * 0.5f
        val dist = hypot(x1 - x0, y1 - y0)

        if (!isPinching) {
            isPinching = true
            isPanning = false
            panEngaged = false
            pinchEngaged = false
            pinchStartDist = max(1f, dist)
            pinchStartZoom = config.camera.zoom
            pinchAnchorPageX = config.camera.screenToPageX(midX)
            pinchAnchorPageY = config.camera.screenToPageY(midY)
            return
        }

        val maxZoom = if (config.pageLayout == PageLayout.CANVAS) 6.0f else 4.0f
        if (!pinchEngaged && abs(dist - pinchStartDist) >= max(12f, pinchStartDist * 0.08f)) {
            pinchEngaged = true
        }
        val nextZoom = if (pinchEngaged) {
            (pinchStartZoom * (dist / pinchStartDist)).coerceIn(0.25f, maxZoom)
        } else {
            config.camera.zoom
        }
        val nextPanX = midX - pinchAnchorPageX * nextZoom
        val nextPanY = midY - pinchAnchorPageY * nextZoom
        val cam = PageCamera(zoom = nextZoom, panX = nextPanX, panY = nextPanY)
        config = config.copy(camera = cam)
        rebuildSceneDescriptor()
        dryDirty = true
        onCameraChanged?.invoke(cam, true)
        invalidate()
    }

    private fun startMarquee(event: MotionEvent, index: Int) {
        marqueePointerId = event.getPointerId(index)
        marqueeDownScreenX = event.getX(index)
        marqueeDownScreenY = event.getY(index)
        val pt = PagePoint(
            config.camera.screenToPageX(marqueeDownScreenX).toDouble(),
            config.camera.screenToPageY(marqueeDownScreenY).toDouble()
        )
        liveMarqueePoints = mutableListOf(pt)
        liveMarquee = MarqueeGeometry(config.selectMode, pt, pt, liveMarqueePoints.toList())
        invalidateLiveOverlay()
    }

    private fun updateMarquee(event: MotionEvent, index: Int) {
        val m = liveMarquee ?: return
        val pt = PagePoint(
            config.camera.screenToPageX(event.getX(index)).toDouble(),
            config.camera.screenToPageY(event.getY(index)).toDouble()
        )
        if (m.mode == SelectMode.LASSO) {
            val prev = liveMarqueePoints.lastOrNull()
            if (prev == null || hypot(pt.x - prev.x, pt.y - prev.y) >= 3.0) {
                liveMarqueePoints.add(pt)
            }
        }
        liveMarquee = m.copy(end = pt, points = liveMarqueePoints.toList())
        invalidateLiveOverlay()
    }

    private fun finishMarquee(event: MotionEvent) {
        val m = liveMarquee
        liveMarquee = null
        liveMarqueePoints = mutableListOf()
        marqueePointerId = MotionEvent.INVALID_POINTER_ID
        invalidateLiveOverlay()
        if (m == null) return
        val idx = event.actionIndex.coerceIn(0, event.pointerCount - 1)
        val dragScreen = hypot(event.getX(idx) - marqueeDownScreenX, event.getY(idx) - marqueeDownScreenY)
        if (dragScreen < panSlopPx) {
            onTapSelect?.invoke(m.start)
        } else {
            onMarqueeFinished?.invoke(m)
        }
    }

    private fun startArrowCreate(event: MotionEvent, index: Int, kind: ArrowKind) {
        arrowPointerId = event.getPointerId(index)
        val raw = PagePoint(
            config.camera.screenToPageX(event.getX(index)).toDouble(),
            config.camera.screenToPageY(event.getY(index)).toDouble()
        )
        val snap = SelectionAndArrowsMath.snapArrowPoint(raw, config.arrowTargets)
        snapHighlightTarget = snap.anchor?.objectId?.let { id -> config.arrowTargets.firstOrNull { it.id == id } }
        snapHighlightPoint = if (snap.anchor != null) snap.point else null
        liveArrowDraft = NoteArrow(
            id = "arrow-${UUID.randomUUID().toString().replace("-", "").take(10)}",
            kind = kind,
            start = ArrowPoint(snap.point.x, snap.point.y),
            end = ArrowPoint(snap.point.x, snap.point.y),
            color = config.penColor,
            width = config.penWidth.coerceIn(2.0, 10.0),
            startAnchor = snap.anchor,
            endAnchor = null
        )
        invalidateLiveOverlay()
    }

    private fun updateArrowCreate(event: MotionEvent, index: Int) {
        val draft = liveArrowDraft ?: return
        val raw = PagePoint(
            config.camera.screenToPageX(event.getX(index)).toDouble(),
            config.camera.screenToPageY(event.getY(index)).toDouble()
        )
        val snap = SelectionAndArrowsMath.snapArrowPoint(raw, config.arrowTargets)
        snapHighlightTarget = snap.anchor?.objectId?.let { id -> config.arrowTargets.firstOrNull { it.id == id } }
        snapHighlightPoint = if (snap.anchor != null) snap.point else null
        liveArrowDraft = draft.copy(
            end = ArrowPoint(snap.point.x, snap.point.y),
            endAnchor = snap.anchor
        )
        invalidateLiveOverlay()
    }

    private fun finishArrowCreate() {
        val draft = liveArrowDraft
        liveArrowDraft = null
        snapHighlightTarget = null
        snapHighlightPoint = null
        arrowPointerId = MotionEvent.INVALID_POINTER_ID
        invalidateLiveOverlay()
        if (draft == null) return
        val len = hypot(draft.end.x - draft.start.x, draft.end.y - draft.start.y)
        if (len >= 12.0) {
            onArrowCreated?.invoke(draft)
        }
    }

    private fun cancelMarqueeAndArrow() {
        liveMarquee = null
        liveMarqueePoints = mutableListOf()
        marqueePointerId = MotionEvent.INVALID_POINTER_ID
        liveArrowDraft = null
        snapHighlightTarget = null
        snapHighlightPoint = null
        arrowPointerId = MotionEvent.INVALID_POINTER_ID
        fingerTapCandidate = false
        invalidateLiveOverlay()
    }

    companion object {
        private const val MIN_POINT_SPACING_PAGE_PX = 1.0
        private const val STYLUS_COOLDOWN_MS = 280L
        private const val FINGER_TAP_MAX_MS = 450L
    }
}

/**
 * Transparent non-touchable companion view mounted above positioned page objects so live
 * S-Pen strokes, active marquee outlines, and draft arrows render at 120Hz on top of images,
 * text boxes, and tables without ever intercepting touch or stylus input.
 */
@SuppressLint("ViewConstructor")
class AuraLiveInkOverlayView(context: Context) : View(context) {
    internal var host: AuraInkSurfaceView? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false
    override fun onHoverEvent(event: MotionEvent?): Boolean = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        host?.drawLiveOverlayOn(canvas)
    }
}

@Composable
fun AuraInkCanvas(
    config: InkCanvasConfig,
    modifier: Modifier = Modifier,
    onViewReady: (AuraInkSurfaceView) -> Unit = {},
    onStrokeCommitted: (Stroke) -> Unit,
    onEraseBatchFinished: (before: List<Stroke>, after: List<Stroke>) -> Unit,
    onCameraChanged: (PageCamera, manual: Boolean) -> Unit,
    onCanvasInteracted: () -> Unit,
    onBarrelEraserChanged: (Boolean) -> Unit,
    onBarrelDoublePress: (Float, Float) -> Unit,
    onBarrelHoverClick: () -> Unit,
    onViewportMeasured: (Int, Int) -> Unit,
    onMarqueeFinished: (MarqueeGeometry) -> Unit = {},
    onTapSelect: (PagePoint) -> Unit = {},
    onArrowCreated: (NoteArrow) -> Unit = {},
    onPageFingerTap: (PagePoint, Float, Float) -> Unit = { _, _, _ -> },
    onStylusDrawStarted: () -> Unit = {},
    onStylusSwitchToDraw: () -> Unit = {},
    onErasePreviewChanged: (List<Stroke>?) -> Unit = {}
) {
    val cbCommit = rememberUpdatedState(onStrokeCommitted)
    val cbErase = rememberUpdatedState(onEraseBatchFinished)
    val cbCamera = rememberUpdatedState(onCameraChanged)
    val cbInteract = rememberUpdatedState(onCanvasInteracted)
    val cbBarrelEraser = rememberUpdatedState(onBarrelEraserChanged)
    val cbBarrelDouble = rememberUpdatedState(onBarrelDoublePress)
    val cbBarrelClick = rememberUpdatedState(onBarrelHoverClick)
    val cbViewport = rememberUpdatedState(onViewportMeasured)
    val cbViewReady = rememberUpdatedState(onViewReady)
    val cbMarquee = rememberUpdatedState(onMarqueeFinished)
    val cbTapSelect = rememberUpdatedState(onTapSelect)
    val cbArrowCreated = rememberUpdatedState(onArrowCreated)
    val cbFingerTap = rememberUpdatedState(onPageFingerTap)
    val cbStylusStart = rememberUpdatedState(onStylusDrawStarted)
    val cbStylusSwitch = rememberUpdatedState(onStylusSwitchToDraw)
    val cbErasePreview = rememberUpdatedState(onErasePreviewChanged)

    var hoverCursor by remember { mutableStateOf<HoverCursorUi?>(null) }
    val viewRef = remember { arrayOfNulls<AuraInkSurfaceView>(1) }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f) }

    DisposableEffect(Unit) {
        onDispose {
            viewRef[0]?.liveOverlayView = null
            viewRef[0]?.releaseRenderer()
            viewRef[0] = null
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                AuraInkSurfaceView(ctx).apply {
                    this.onStrokeCommitted = { cbCommit.value(it) }
                    this.onEraseBatchFinished = { b, a -> cbErase.value(b, a) }
                    this.onCameraChanged = { cam, manual -> cbCamera.value(cam, manual) }
                    this.onCanvasInteracted = { cbInteract.value() }
                    this.onBarrelEraserChanged = { cbBarrelEraser.value(it) }
                    this.onBarrelDoublePress = { x, y -> cbBarrelDouble.value(x, y) }
                    this.onBarrelHoverClick = { cbBarrelClick.value() }
                    this.onViewportMeasured = { w, h -> cbViewport.value(w, h) }
                    this.onHoverCursorChanged = { hoverCursor = it }
                    this.onMarqueeFinished = { cbMarquee.value(it) }
                    this.onTapSelect = { cbTapSelect.value(it) }
                    this.onArrowCreated = { cbArrowCreated.value(it) }
                    this.onPageFingerTap = { pt, sx, sy -> cbFingerTap.value(pt, sx, sy) }
                    this.onStylusDrawStarted = { cbStylusStart.value() }
                    this.onStylusSwitchToDraw = { cbStylusSwitch.value() }
                    this.onErasePreviewChanged = { cbErasePreview.value(it) }
                    updateConfig(config)
                    viewRef[0] = this
                    cbViewReady.value(this)
                }
            },
            update = { view ->
                view.updateConfig(config)
            }
        )

        ComposeCanvas(modifier = Modifier.fillMaxSize()) {
            val h = hoverCursor ?: return@ComposeCanvas
            val center = Offset(h.screenX, h.screenY)
            if (h.isEraser) {
                drawCircle(
                    color = if (config.isDark) Color(0xC8E1CCFF) else Color(0xBE5E32A8),
                    radius = h.radiusPx.coerceAtLeast(8f),
                    center = center,
                    style = ComposeStroke(width = 2.5f, pathEffect = dashEffect)
                )
            } else {
                drawCircle(
                    color = Color(h.colorInt),
                    radius = h.radiusPx.coerceAtLeast(2.5f),
                    center = center
                )
                drawCircle(
                    color = if (config.isDark) Color(0xA0FFFFFF) else Color(0x78000000),
                    radius = (h.radiusPx + 2.5f).coerceAtLeast(4.5f),
                    center = center,
                    style = ComposeStroke(width = 1.5f)
                )
            }
        }
    }
}
