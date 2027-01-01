package com.citigen.reader.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class WebViewFullscreenController(private val activity: Activity?) {
    var isFullscreen by mutableStateOf(false)
        private set

    private var customView: View? = null
    private var fullscreenContainer: FrameLayout? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousOrientation: Int? = null
    private var previousCutoutMode: Int? = null
    private var hadKeepScreenOn = false

    fun enterFullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?) {
        if (view == null) { callback?.onCustomViewHidden(); return }
        if (customView != null) exitFullscreen()
        val act = activity ?: run { callback?.onCustomViewHidden(); return }
        val window = act.window
        val decorView = window?.decorView as? FrameLayout ?: run { callback?.onCustomViewHidden(); return }

        (view.parent as? ViewGroup)?.removeView(view)
        customView = view
        customViewCallback = callback
        isFullscreen = true

        previousOrientation = act.requestedOrientation
        hadKeepScreenOn = (window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            previousCutoutMode = attrs.layoutInDisplayCutoutMode
            @Suppress("DEPRECATION")
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attrs
        }

        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val container = FrameLayout(act).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
            keepScreenOn = true
            addView(view, lp)
        }
        fullscreenContainer = container
        decorView.addView(container, lp)

        val insets = WindowCompat.getInsetsController(window, decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    fun exitFullscreen() {
        val act = activity
        val container = fullscreenContainer
        val callback = customViewCallback
        if (customView == null && container == null) return

        customView = null; fullscreenContainer = null; customViewCallback = null; isFullscreen = false

        if (act != null) {
            val window = act.window
            val decorView = window?.decorView as? FrameLayout
            if (container != null) {
                container.removeAllViews()
                decorView?.removeView(container)
            }
            if (window != null && decorView != null) {
                WindowCompat.getInsetsController(window, decorView).show(WindowInsetsCompat.Type.systemBars())
                if (!hadKeepScreenOn) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    previousCutoutMode?.let { prev ->
                        val attrs = window.attributes
                        attrs.layoutInDisplayCutoutMode = prev
                        window.attributes = attrs
                    }
                    previousCutoutMode = null
                }
            }
            previousOrientation?.let { act.requestedOrientation = it }
            previousOrientation = null
        }
        callback?.onCustomViewHidden()
    }

    fun createWebChromeClient(
        onProgressChanged: ((Int) -> Unit)? = null,
        onReceivedTitle: ((String?) -> Unit)? = null,
    ): WebChromeClient = FullscreenWebChromeClient(this, onProgressChanged, onReceivedTitle)
}

open class FullscreenWebChromeClient(
    private val controller: WebViewFullscreenController,
    private val onProgressChangedCallback: ((Int) -> Unit)? = null,
    private val onTitleChangedCallback: ((String?) -> Unit)? = null,
) : WebChromeClient() {
    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) = controller.enterFullscreen(view, callback)
    override fun onHideCustomView() = controller.exitFullscreen()
    override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    override fun onPermissionRequest(request: PermissionRequest?) {
        val req = request ?: return
        val allowed = req.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }.toTypedArray()
        if (allowed.isNotEmpty()) req.grant(allowed) else req.deny()
    }
    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress); onProgressChangedCallback?.invoke(newProgress)
    }
    override fun onReceivedTitle(view: WebView?, title: String?) {
        super.onReceivedTitle(view, title); onTitleChangedCallback?.invoke(title)
    }
}

@Composable
fun rememberWebViewFullscreenController(): WebViewFullscreenController {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val controller = remember(activity) { WebViewFullscreenController(activity) }
    BackHandler(enabled = controller.isFullscreen) { controller.exitFullscreen() }
    DisposableEffect(controller) { onDispose { controller.exitFullscreen() } }
    return controller
}

@Suppress("SetJavaScriptEnabled")
fun configureWebViewForUniversalVideo(webView: WebView): String {
    val cleanUa = webView.settings.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
    webView.settings.apply {
        javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true
        mediaPlaybackRequiresUserGesture = false
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        useWideViewPort = true; loadWithOverviewMode = true; loadsImagesAutomatically = true
        userAgentString = cleanUa
    }
    CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(webView, true) }
    return cleanUa
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
