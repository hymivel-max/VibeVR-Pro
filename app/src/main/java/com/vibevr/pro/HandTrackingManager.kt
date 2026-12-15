package com.vibevr.pro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.Executors
import kotlin.math.hypot

data class HandGestureFrame(
    val hands: List<List<Pair<Float, Float>>>,
    val pointerX: Float,
    val pointerY: Float,
    val isPinching: Boolean,
    val pinchJustStarted: Boolean,
    val pinchJustEnded: Boolean,
    val resizeDelta: Float,   // Positive = spread hands (zoom in), Negative = bring closer (zoom out)
    val swipeDirection: Int   // -1 = left, +1 = right, 0 = none
)

class HandTrackingManager(
    private val context: Context,
    private val onCameraFrame: (Bitmap) -> Unit,
    private val onGesture: (HandGestureFrame) -> Unit,
    private val onSteamVrHand: (Int, Float, Float, Float, Float) -> Unit
) {
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var handLandmarker: HandLandmarker? = null

    @Volatile var passthroughEnabled: Boolean = true
    @Volatile var handTrackingEnabled: Boolean = true

    // Exponential Moving Average smoothing for ultra-steady fingertip cursor
    private var smoothX = 0.5f
    private var smoothY = 0.5f
    private var wasPinching = false
    private var lastTwoHandDist: Float? = null
    private var lastWristX: Float? = null
    private var lastSwipeTime = 0L

    fun start(lifecycleOwner: LifecycleOwner) {
        initLandmarker()

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val resSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()

                analysis.setAnalyzer(cameraExecutor) { proxy ->
                    processFrame(proxy)
                }

                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    analysis
                )
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(context))
    }

    private fun initLandmarker() {
        fun buildWith(delegate: Delegate): HandLandmarker {
            val base = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(delegate)
                .build()
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.45f)
                .setMinHandPresenceConfidence(0.45f)
                .setMinTrackingConfidence(0.45f)
                .setResultListener { result, _ -> handleResult(result) }
                .setErrorListener { _ -> }
                .build()
            return HandLandmarker.createFromOptions(context, opts)
        }

        handLandmarker = try {
            buildWith(Delegate.GPU)
        } catch (_: Throwable) {
            try {
                buildWith(Delegate.CPU)
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun processFrame(proxy: ImageProxy) {
        try {
            if (!passthroughEnabled && !handTrackingEnabled) return
            val rawBmp = proxy.toBitmap()
            val rot = proxy.imageInfo.rotationDegrees
            val bmp = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, false)
            } else {
                rawBmp
            }

            if (passthroughEnabled) {
                onCameraFrame(bmp)
            }
            if (handTrackingEnabled) {
                handLandmarker?.let { hl ->
                    val mpImg = BitmapImageBuilder(bmp).build()
                    hl.detectAsync(mpImg, SystemClock.uptimeMillis())
                }
            }
        } catch (_: Exception) {
        } finally {
            proxy.close()
        }
    }

    private fun handleResult(result: HandLandmarkerResult) {
        val allHands = result.landmarks()
        if (allHands.isEmpty()) {
            lastTwoHandDist = null
            lastWristX = null
            val ended = wasPinching
            wasPinching = false
            onGesture(
                HandGestureFrame(emptyList(), -1f, -1f, false, false, ended, 0f, 0)
            )
            return
        }

        val mappedHands = allHands.map { hand ->
            hand.map { lm -> Pair(lm.x(), lm.y()) }
        }

        // Send both hands to SteamVR UDP if connected
        allHands.forEachIndexed { idx, hand ->
            val thumb = hand[4]
            val index = hand[8]
            val pDist = hypot((thumb.x() - index.x()).toDouble(), (thumb.y() - index.y()).toDouble()).toFloat()
            onSteamVrHand(idx, index.x(), index.y(), index.z(), if (pDist < 0.055f) 1f else 0f)
        }

        // Primary hand pointer & pinch
        val primary = allHands[0]
        val thumb0 = primary[4]
        val index0 = primary[8]
        val wrist0 = primary[0]

        val alpha = 0.42f // Fast yet jitter-free smoothing
        smoothX = smoothX * (1f - alpha) + index0.x() * alpha
        smoothY = smoothY * (1f - alpha) + index0.y() * alpha

        val pinchDist0 = hypot((thumb0.x() - index0.x()).toDouble(), (thumb0.y() - index0.y()).toDouble()).toFloat()
        val isPinch0 = pinchDist0 < 0.055f

        // Two-Hand Pinch Resize!
        var resizeDelta = 0f
        if (allHands.size >= 2) {
            val sec = allHands[1]
            val thumb1 = sec[4]
            val index1 = sec[8]
            val pinchDist1 = hypot((thumb1.x() - index1.x()).toDouble(), (thumb1.y() - index1.y()).toDouble()).toFloat()
            if (isPinch0 && pinchDist1 < 0.065f) {
                val twoDist = hypot((index0.x() - index1.x()).toDouble(), (index0.y() - index1.y()).toDouble()).toFloat()
                lastTwoHandDist?.let { prev ->
                    resizeDelta = (twoDist - prev) * 1.8f
                }
                lastTwoHandDist = twoDist
            } else {
                lastTwoHandDist = null
            }
        } else {
            lastTwoHandDist = null
        }

        // Swipe detection (open palm rapid horizontal move)
        var swipeDir = 0
        val now = SystemClock.uptimeMillis()
        if (!isPinch0 && allHands.size == 1) {
            lastWristX?.let { prevX ->
                val dx = wrist0.x() - prevX
                if (now - lastSwipeTime > 900L) {
                    if (dx > 0.22f) { swipeDir = 1; lastSwipeTime = now }
                    else if (dx < -0.22f) { swipeDir = -1; lastSwipeTime = now }
                }
            }
            lastWristX = wrist0.x()
        } else {
            lastWristX = null
        }

        val justStarted = isPinch0 && !wasPinching && resizeDelta == 0f
        val justEnded = !isPinch0 && wasPinching
        wasPinching = isPinch0

        onGesture(
            HandGestureFrame(
                hands = mappedHands,
                pointerX = smoothX,
                pointerY = smoothY,
                isPinching = isPinch0,
                pinchJustStarted = justStarted,
                pinchJustEnded = justEnded,
                resizeDelta = resizeDelta,
                swipeDirection = swipeDir
            )
        )
    }

    fun stop() {
        try { cameraProvider?.unbindAll() } catch (_: Exception) {}
        try { handLandmarker?.close() } catch (_: Exception) {}
        cameraExecutor.shutdown()
    }
}
