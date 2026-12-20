package fr.ho44.hapanel

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private var loadedUrl = ""
    private var failed = false
    private var retryDelayMs = INITIAL_RETRY_MS
    private val handler = Handler(Looper.getMainLooper())
    private val retry = Runnable { web?.loadUrl(prefs.url) }

    private val swipeMinPx by lazy { 200 * resources.displayMetrics.density }
    private var swipeArmed = false
    private var swipeStartX = 0f
    private var swipeStartY = 0f

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Panel.ACTION_APPLY -> applyScreenState()
                Panel.ACTION_RELOAD -> web?.loadUrl(prefs.url)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        // Turn the screen on and show above the lock screen.
        if (Build.VERSION.SDK_INT >= 27) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
            )
        }

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        // The system sometimes clears the fullscreen flags (e.g. an input field gaining focus): re-apply them.
        @Suppress("DEPRECATION")
        window.decorView.setOnSystemUiVisibilityChangeListener { visibility ->
            if (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) hideSystemBars()
        }
        createWebView()

        registerReceiver(receiver, IntentFilter().apply {
            addAction(Panel.ACTION_APPLY)
            addAction(Panel.ACTION_RELOAD)
        }, RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        if (!prefs.isComplete) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        startForegroundService(Intent(this, PanelService::class.java))
        if (prefs.url != loadedUrl) {
            loadedUrl = prefs.url
            web?.loadUrl(loadedUrl)
        }
        applyScreenState()
        web?.onResume()
    }

    override fun onPause() {
        web?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(retry)
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Back navigates the page history and never leaves the app")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        web?.takeIf { it.canGoBack() }?.goBack()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    }

    /** Screen kept on while the requested state is ON; app-level brightness. */
    private fun applyScreenState() {
        if (Panel.screenWanted) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val lp = window.attributes
        lp.screenBrightness = prefs.brightness.coerceIn(1, 255) / 255f
        window.attributes = lp
    }

    /**
     * Two-finger left-to-right swipe: opens the settings. Touches are still passed
     * to the page, so a one-finger swipe keeps reaching the HA menu.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipeArmed = ev.pointerCount == 2
                swipeStartX = (ev.getX(0) + ev.getX(1)) / 2
                swipeStartY = (ev.getY(0) + ev.getY(1)) / 2
            }
            MotionEvent.ACTION_MOVE -> if (swipeArmed && ev.pointerCount == 2) {
                val dx = (ev.getX(0) + ev.getX(1)) / 2 - swipeStartX
                val dy = (ev.getY(0) + ev.getY(1)) / 2 - swipeStartY
                if (dx > swipeMinPx && Math.abs(dy) < dx / 2) {
                    swipeArmed = false
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipeArmed = false
        }
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        val view = WebView(this)
        view.setBackgroundColor(Color.BLACK)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                failed = false
            }

            override fun onPageFinished(v: WebView, url: String?) {
                if (!failed) retryDelayMs = INITIAL_RETRY_MS
            }

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) scheduleRetry()
            }

            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: WebResourceResponse) {
                if (r.isForMainFrame && e.statusCode >= 500) scheduleRetry()
            }

            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                // The render process died: discard the WebView and create a new one.
                root.removeView(v)
                v.destroy()
                web = null
                createWebView()
                web?.loadUrl(prefs.url)
                return true
            }
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = view
    }

    private fun scheduleRetry() {
        failed = true
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, retryDelayMs)
        retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_MS)
    }

    private companion object {
        const val INITIAL_RETRY_MS = 2_000L
        const val MAX_RETRY_MS = 60_000L
    }
}
