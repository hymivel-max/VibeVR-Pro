package com.vibevr.pro

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private data class VrApp(val name: String, val url: String)

    private val apps = listOf(
        VrApp("YouTube HD", "https://m.youtube.com"),
        VrApp("Google", "https://www.google.com"),
        VrApp("Instagram", "https://www.instagram.com"),
        VrApp("Facebook", "https://m.facebook.com"),
        VrApp("Poki Games", "https://poki.com"),
        VrApp("Wikipedia", "https://en.m.wikipedia.org")
    )

    private lateinit var camBgLeft: ImageView
    private lateinit var camBgRight: ImageView
    private lateinit var screenCardLeft: FrameLayout
    private lateinit var screenCardRight: FrameLayout
    private lateinit var webLeft: WebView
    private lateinit var webRight: WebView
    private lateinit var handOverlayLeft: HandOverlayView
    private lateinit var handOverlayRight: HandOverlayView
    private lateinit var hudLeft: TextView
    private lateinit var hudRight: TextView
    private lateinit var dockContainer: View

    private lateinit var handTracker: HandTrackingManager
    private lateinit var motionTracker: MotionPostureTracker

    private var appIndex = 0
    private var screenScale = 0.86f
    private var isFullscreenCinema = false
    private var isPcMode = false
    private var currentAppName = "YouTube HD"
    private var currentPosture = BodyPosture.STANDING
    private var stepCount = 0
    private var panX = 0f
    private var panY = 0f
    private var lastSyncedUrl = ""

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUI()
        setContentView(R.layout.activity_main)

        camBgLeft = findViewById(R.id.camBgLeft)
        camBgRight = findViewById(R.id.camBgRight)
        screenCardLeft = findViewById(R.id.screenCardLeft)
        screenCardRight = findViewById(R.id.screenCardRight)
        webLeft = findViewById(R.id.webLeft)
        webRight = findViewById(R.id.webRight)
        handOverlayLeft = findViewById(R.id.handOverlayLeft)
        handOverlayRight = findViewById(R.id.handOverlayRight)
        hudLeft = findViewById(R.id.hudLeft)
        hudRight = findViewById(R.id.hudRight)
        dockContainer = findViewById(R.id.dockContainer)

        setupNativeWebView(webLeft, isMaster = true)
        setupNativeWebView(webRight, isMaster = false)

        // Sync touch events from Left Eye directly to Right Eye so both stay identical!
        webLeft.setOnTouchListener { _, ev ->
            val copy = MotionEvent.obtain(ev)
            webRight.dispatchTouchEvent(copy)
            copy.recycle()
            false
        }

        // Motion & Body Posture Tracker (Standing / Walking / Jumping / Lying Down)
        motionTracker = MotionPostureTracker(this) { state ->
            currentPosture = state.posture
            stepCount = state.stepCount
            if (!isFullscreenCinema) {
                panX = (state.yawDeg * 1.4f).coerceIn(-60f, 60f)
                panY = if (state.posture == BodyPosture.LYING_DOWN) 0f else (state.pitchDeg * 1.1f).coerceIn(-40f, 40f)
            } else {
                panX = 0f; panY = 0f
            }
            runOnUiThread {
                applyScreenTransform()
                updateHud()
            }
        }
        motionTracker.start()

        // Native CameraX + GPU MediaPipe Hand Tracking
        handTracker = HandTrackingManager(
            context = this,
            onCameraFrame = { bmp ->
                runOnUiThread {
                    camBgLeft.setImageBitmap(bmp)
                    camBgRight.setImageBitmap(bmp)
                }
            },
            onGesture = { frame ->
                runOnUiThread {
                    val resizing = frame.resizeDelta != 0f
                    handOverlayLeft.updateHands(frame.hands, frame.pointerX, frame.pointerY, frame.isPinching, resizing)
                    handOverlayRight.updateHands(frame.hands, frame.pointerX, frame.pointerY, frame.isPinching, resizing)

                    // Two-hand pinch resize!
                    if (resizing) {
                        screenScale = (screenScale + frame.resizeDelta).coerceIn(0.45f, 1.0f)
                        isFullscreenCinema = screenScale >= 0.98f
                        applyScreenTransform()
                    }

                    // Swipe left/right to switch apps
                    if (frame.swipeDirection != 0) {
                        loadApp(appIndex + frame.swipeDirection)
                    }

                    // Index pinch -> real native click on both WebViews!
                    if (frame.pinchJustStarted && frame.pointerX in 0f..1f && frame.pointerY in 0f..1f) {
                        simulateTapOnWebViews(frame.pointerX, frame.pointerY)
                    }
                }
            },
            onSteamVrHand = { handId, x, y, z, trig ->
                motionTracker.sendHandToSteamVr(handId, x, y, z, trig)
            }
        )

        setupButtons()
        requestCameraAndStart()
        applyScreenTransform()
        loadApp(0)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupNativeWebView(wv: WebView, isMaster: Boolean) {
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        }
        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    if (isMaster && url != lastSyncedUrl) {
                        lastSyncedUrl = url
                        webRight.loadUrl(url)
                    }
                    return false
                }
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!isMaster) {
                    // Mute right-eye WebView so YouTube/movies never echo audio twice!
                    wv.evaluateJavascript(
                        "document.querySelectorAll('video,audio').forEach(m=>{m.muted=true;});",
                        null
                    )
                }
            }
        }
    }

    private fun simulateTapOnWebViews(nx: Float, ny: Float) {
        val x = nx * webLeft.width
        val y = ny * webLeft.height
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0)
        webLeft.dispatchTouchEvent(down)
        webLeft.dispatchTouchEvent(up)
        webRight.dispatchTouchEvent(MotionEvent.obtain(down))
        webRight.dispatchTouchEvent(MotionEvent.obtain(up))
        down.recycle()
        up.recycle()
    }

    private fun loadApp(idx: Int) {
        isPcMode = false
        motionTracker.stopPcStream()
        appIndex = ((idx % apps.size) + apps.size) % apps.size
        val app = apps[appIndex]
        currentAppName = app.name
        lastSyncedUrl = app.url
        webLeft.loadUrl(app.url)
        webRight.loadUrl(app.url)
        updateHud()
    }

    private fun applyScreenTransform() {
        val s = if (isFullscreenCinema) 1.0f else screenScale
        screenCardLeft.scaleX = s
        screenCardLeft.scaleY = s
        screenCardRight.scaleX = s
        screenCardRight.scaleY = s
        screenCardLeft.translationX = panX
        screenCardLeft.translationY = panY
        screenCardRight.translationX = panX
        screenCardRight.translationY = panY
    }

    private fun updateHud() {
        val mode = if (isPcMode) "PCVR" else currentAppName
        val txt = "$mode • ${currentPosture.label} • Steps:$stepCount"
        hudLeft.text = txt
        hudRight.text = txt
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btnMenuToggle).setOnClickListener {
            dockContainer.visibility = if (dockContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        val btnCamera = findViewById<Button>(R.id.btnCamera)
        btnCamera.setOnClickListener {
            handTracker.passthroughEnabled = !handTracker.passthroughEnabled
            val vis = if (handTracker.passthroughEnabled) View.VISIBLE else View.INVISIBLE
            camBgLeft.visibility = vis
            camBgRight.visibility = vis
            btnCamera.text = if (handTracker.passthroughEnabled) "MR Cam ON" else "MR Cam OFF"
        }

        val btnHands = findViewById<Button>(R.id.btnHands)
        btnHands.setOnClickListener {
            handTracker.handTrackingEnabled = !handTracker.handTrackingEnabled
            btnHands.text = if (handTracker.handTrackingEnabled) "Hands ON" else "Hands OFF"
        }

        val btnFull = findViewById<Button>(R.id.btnFullscreen)
        btnFull.setOnClickListener {
            isFullscreenCinema = !isFullscreenCinema
            btnFull.text = if (isFullscreenCinema) "Window" else "Full HD"
            applyScreenTransform()
        }

        findViewById<Button>(R.id.btnPrevApp).setOnClickListener { loadApp(appIndex - 1) }
        findViewById<Button>(R.id.btnNextApp).setOnClickListener { loadApp(appIndex + 1) }
        findViewById<Button>(R.id.btnRecenter).setOnClickListener { motionTracker.recenter() }

        findViewById<Button>(R.id.btnPCVR).setOnClickListener { showPcConnectDialog() }
    }

    private fun showPcConnectDialog() {
        val input = EditText(this).apply {
            setText("localhost:8765")
            hint = "localhost:8765 or 192.168.1.5:8765"
        }
        AlertDialog.Builder(this)
            .setTitle("Connect Windows PCVR")
            .setView(input)
            .setPositiveButton("Connect") { _, _ ->
                val host = input.text.toString().trim()
                if (host.isNotEmpty()) {
                    isPcMode = true
                    currentAppName = "PCVR ($host)"
                    val url = "http://$host"
                    lastSyncedUrl = url
                    webLeft.loadUrl(url)
                    webRight.loadUrl(url)
                    motionTracker.startPcStream(host.split(":")[0], 9944)
                    updateHud()
                }
            }
            .setNegativeButton("Standalone") { _, _ -> loadApp(appIndex) }
            .show()
    }

    private fun requestCameraAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            handTracker.start(this)
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 201)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 201 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            handTracker.start(this)
        }
    }

    private fun hideSystemUI() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUI()
    }

    override fun onDestroy() {
        motionTracker.stop()
        handTracker.stop()
        webLeft.destroy()
        webRight.destroy()
        super.onDestroy()
    }
}
