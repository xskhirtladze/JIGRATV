package com.jigratv.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var updater: Updater
    private lateinit var chromeClient: WebChromeClient
    private var shieldHandler: ScriptHandler? = null
    @Volatile private var strongBlocking = true
    @Volatile private var videoFocused = false
    @Volatile private var videoX = 0f
    @Volatile private var videoY = 0f
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val appHost = WebViewAssetLoader.DEFAULT_DOMAIN // appassets.androidplatform.net
    private val startUrl = "https://$appHost/assets/index.html"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AdBlocker.load(applicationContext)

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        webView = AppWebView(this)
        root.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        hideSystemUi()

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)          // so onCreateWindow can refuse pop-ups
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        webView.setBackgroundColor(Color.parseColor("#0e0f13"))
        webView.addJavascriptInterface(Bridge(), "JigraTVAndroid")
        webView.setDownloadListener { _, _, _, _, _ -> } // ads sometimes push .apk downloads: ignore them
        strongBlocking = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("strongBlocking", true)
        if (strongBlocking) installAdShield()

        webView.webViewClient = object : WebViewClient() {
            private val empty = ByteArray(0)

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.host == appHost) return assetLoader.shouldInterceptRequest(url)
                if (AdBlocker.isBlocked(url.host)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(empty))
                }
                return null
            }

            // Block the player's attempts to send the whole app to an ad page.
            // Also refuse app links (intent:, market:, ...) from ads in any frame, and keep ad
            // frames from navigating to blocked hosts.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                val scheme = url.scheme?.lowercase()
                if (scheme != "http" && scheme != "https" && scheme != "about" && scheme != "data" && scheme != "blob") return true
                if (!request.isForMainFrame) return strongBlocking && AdBlocker.isBlocked(url.host)
                return url.host != appHost
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return Uri.parse(url).host != appHost
            }
        }

        chromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean = false

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                customView = view
                customViewCallback = callback
                root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                webView.visibility = View.GONE
                hideSystemUi()
            }

            override fun onHideCustomView() {
                val v = customView ?: return
                root.removeView(v)
                customView = null
                webView.visibility = View.VISIBLE
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                hideSystemUi()
            }
        }
        webView.webChromeClient = chromeClient

        if (savedInstanceState != null) webView.restoreState(savedInstanceState) else webView.loadUrl(startUrl)

        updater = Updater(this)
        updater.checkInBackground()
    }

    /** Injects assets/adshield.js into every frame, the player's own frames included. */
    private fun installAdShield() {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                android.util.Log.i("JigraTV", "WebView too old for the in-player ad shield")
                return
            }
            val js = assets.open("adshield.js").bufferedReader().use { it.readText() }
            shieldHandler = WebViewCompat.addDocumentStartJavaScript(webView, js, setOf("*"))
        } catch (e: Exception) {
            android.util.Log.w("JigraTV", "Ad shield not installed: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        if (::updater.isInitialized) updater.resumePendingInstall()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    // While the video frame has focus, OK on the remote becomes a tap in the middle of the
    // video (the player's play/pause button), since key presses can't reach its buttons.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && videoFocused && customView == null) {
            if (event.action == KeyEvent.ACTION_UP) tapVideo()
            return true
        }
        // ...and the arrows move the on-screen pointer instead of changing volume/seek.
        if (videoFocused && customView == null) {
            val dir = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> "-1,0"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "1,0"
                KeyEvent.KEYCODE_DPAD_UP -> "0,-1"
                KeyEvent.KEYCODE_DPAD_DOWN -> "0,1"
                else -> null
            }
            if (dir != null) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    val fast = if (event.repeatCount > 2) "true" else "false"
                    webView.evaluateJavascript("window.jigraPointer && window.jigraPointer($dir,$fast)", null)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun tapVideo() {
        val d = resources.displayMetrics.density
        val x = (videoX * d).coerceIn(1f, (webView.width - 1).toFloat())
        val y = (videoY * d).coerceIn(1f, (webView.height - 1).toFloat())
        val t = android.os.SystemClock.uptimeMillis()
        val down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        val up = android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.postDelayed({ webView.dispatchTouchEvent(up); up.recycle() }, 60)
        down.recycle()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (customView != null) { chromeClient.onHideCustomView(); return true }
            // Let the page step back first (menu -> full screen -> player -> search results).
            // Only when it has nothing left to close does Back leave the app.
            webView.evaluateJavascript("(window.jigraBack && window.jigraBack()) ? 'y' : 'n'") { result ->
                if (result == null || !result.contains("y")) finish()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    inner class Bridge {
        @JavascriptInterface
        fun version(): String = BuildConfig.VERSION_NAME

        @JavascriptInterface
        fun platform(): String = "android"

        /** The page reports whether the video frame has remote focus, and its centre (CSS px). */
        @JavascriptInterface
        fun setVideoFocused(on: Boolean, x: Double, y: Double) {
            videoX = x.toFloat(); videoY = y.toFloat(); videoFocused = on
        }

        /** The page asks for the on-screen keyboard after OK on a text box. */
        @JavascriptInterface
        fun showKeyboard() {
            runOnUiThread {
                webView.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(webView, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }

        /** Strong blocking = in-player ad shield + blocking ad frames' navigation. */
        @JavascriptInterface
        fun adShield(): Boolean = strongBlocking

        @JavascriptInterface
        fun shieldSupported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

        @JavascriptInterface
        fun setAdShield(on: Boolean) {
            strongBlocking = on
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("strongBlocking", on).apply()
            runOnUiThread {
                shieldHandler?.remove()
                shieldHandler = null
                if (on) installAdShield()
            }
        }
    }
}

/**
 * In landscape, Android keyboards normally switch to a full-screen text box that hides the
 * page, so search results can't be seen while typing. These flags keep the page visible.
 */
class AppWebView(context: android.content.Context) : WebView(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs)
        outAttrs.imeOptions = outAttrs.imeOptions or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return ic
    }
}
