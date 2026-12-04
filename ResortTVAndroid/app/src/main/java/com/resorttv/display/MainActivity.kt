package com.resorttv.display

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var rootContainer: FrameLayout
    private var customVideoView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var isTvDevice: Boolean = false
    private var lastBackPressMs: Long = 0L

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = filePathCallback
            filePathCallback = null
            if (cb == null) return@registerForActivityResult
            val data = result.data
            if (result.resultCode != RESULT_OK || data == null) {
                cb.onReceiveValue(null)
                return@registerForActivityResult
            }
            val uris = mutableListOf<Uri>()
            val clipData = data.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
            cb.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        isTvDevice = uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

        if (isTvDevice) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }

        // Keep TV / phone screen awake continuously while Resort TV is active
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Fullscreen edge-to-edge immersive display
        enableImmersiveMode()

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#071026"))
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#071026"))
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isFocusable = true
            isFocusableInTouchMode = true
        }

        rootContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootContainer)

        // Serve local assets from https://appassets.androidplatform.net/assets/
        // This gives YouTube embeds a valid HTTPS origin & Referer (fixes Error 153)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            // Enable true autoplay for Resort Ambience radio & Multiview streams
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                offscreenPreRaster = true
            }
            userAgentString = userAgentString.replace("; wv", "")
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }
        }

        // Support fullscreen HTML5 video and local media file pickers inside WebView
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    filePathCallback = null
                    false
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customVideoView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customVideoView = view
                customViewCallback = callback
                webView.visibility = View.GONE
                rootContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                enableImmersiveMode()
            }

            override fun onHideCustomView() {
                customVideoView?.let { rootContainer.removeView(it) }
                customVideoView = null
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                webView.visibility = View.VISIBLE
                enableImmersiveMode()
            }
        }

        // Pass ?tv=1 on Android TV / Sony Bravia so TV Performance Mode & D-Pad focus activate immediately
        val startUrl = if (isTvDevice) {
            "https://appassets.androidplatform.net/assets/resort_tv_wait_time_display.html?tv=1"
        } else {
            "https://appassets.androidplatform.net/assets/resort_tv_wait_time_display.html"
        }
        webView.loadUrl(startUrl)
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
    }

    override fun onPause() {
        webView.pauseTimers()
        webView.onPause()
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && ::webView.isInitialized) {
            webView.clearCache(false)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                webView.evaluateJavascript("window.tvRemoteKey && window.tvRemoteKey('ArrowUp');", null)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                webView.evaluateJavascript("window.tvRemoteKey && window.tvRemoteKey('ArrowDown');", null)
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                webView.evaluateJavascript("window.tvRemoteKey && window.tvRemoteKey('ArrowLeft');", null)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                webView.evaluateJavascript("window.tvRemoteKey && window.tvRemoteKey('ArrowRight');", null)
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                webView.evaluateJavascript("window.tvRemoteKey && window.tvRemoteKey('Enter');", null)
                true
            }
            // TV Remote Number Pad (1-5) for instant Channel switching
            KeyEvent.KEYCODE_1 -> { webView.evaluateJavascript("switchChannel && switchChannel(0);", null); true }
            KeyEvent.KEYCODE_2 -> { webView.evaluateJavascript("switchChannel && switchChannel(1);", null); true }
            KeyEvent.KEYCODE_3 -> { webView.evaluateJavascript("switchChannel && switchChannel(2);", null); true }
            KeyEvent.KEYCODE_4 -> { webView.evaluateJavascript("switchChannel && switchChannel(3);", null); true }
            KeyEvent.KEYCODE_5 -> { webView.evaluateJavascript("switchChannel && switchChannel(4);", null); true }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                webView.evaluateJavascript("if (typeof switchChannel === 'function') switchChannel(currentChannel + 1);", null)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                webView.evaluateJavascript("if (typeof switchChannel === 'function') switchChannel(currentChannel - 1);", null)
                true
            }
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_TV -> {
                webView.evaluateJavascript("if (typeof switchChannel === 'function') switchChannel(0);", null)
                true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_INFO -> {
                webView.evaluateJavascript("if (typeof openSettings === 'function') openSettings();", null)
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                webView.evaluateJavascript("if (typeof toggleAmbiance === 'function') toggleAmbiance();", null)
                true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> {
                webView.evaluateJavascript("if (typeof pauseAmbiance === 'function') pauseAmbiance();", null)
                true
            }
            // Standard Smart TV Remote Color Shortcuts (Red=Next Scene, Green=Refresh, Yellow=Audio, Blue=Settings)
            KeyEvent.KEYCODE_PROG_RED -> {
                webView.evaluateJavascript("if (typeof nextResortBackground === 'function') nextResortBackground();", null)
                true
            }
            KeyEvent.KEYCODE_PROG_GREEN -> {
                webView.evaluateJavascript("if (currentChannel === 1 && typeof fetchLiveWaitTimes === 'function') fetchLiveWaitTimes(true); else if (currentChannel === 4 && typeof refreshDvcListings === 'function') refreshDvcListings(true);", null)
                true
            }
            KeyEvent.KEYCODE_PROG_YELLOW -> {
                webView.evaluateJavascript("if (typeof toggleAmbianceMute === 'function') toggleAmbianceMute();", null)
                true
            }
            KeyEvent.KEYCODE_PROG_BLUE -> {
                webView.evaluateJavascript("if (typeof openSettings === 'function') openSettings();", null)
                true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (customVideoView != null) {
                    webView.webChromeClient?.onHideCustomView()
                    true
                } else if (webView.canGoBack()) {
                    webView.goBack()
                    true
                } else {
                    webView.evaluateJavascript(
                        "(function(){ var m=document.getElementById('settings-modal'); if(m && !m.classList.contains('hidden')){ closeSettings(); return 'closed'; } return 'exit'; })()"
                    ) { result ->
                        if (result?.contains("exit") == true) {
                            val now = System.currentTimeMillis()
                            if (now - lastBackPressMs < 2000L) {
                                finish()
                            } else {
                                lastBackPressMs = now
                                webView.evaluateJavascript("showToast && showToast('Press Back again to exit Resort TV');", null)
                            }
                        }
                    }
                    true
                }
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webView.destroy()
        super.onDestroy()
    }
}
