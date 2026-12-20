package org.yaqmc.android

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JsPromptResult
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.yaqmc.android.nativeui.NativePreferenceStore
import org.yaqmc.android.nativeui.PhoneSecurityBridgeStatus
import org.yaqmc.android.nativeui.parsePhoneSecurityBridgeStatus
import org.yaqmc.android.nativeui.safePhoneSecurityUrl
import org.yaqmc.android.nativeui.withNativeLanguage

/**
 * Isolated WebView for QQ Music's phone-login security verification. It keeps the
 * verification on top of the app, blocks file/content access and non-HTTPS main
 * navigation, and reports only the terminal verification result back to the caller.
 */
class PhoneSecurityVerificationActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var backButton: ImageButton? = null
    private var progress: ProgressBar? = null
    private var loadError: View? = null
    private var retryUrl: String? = null
    private var finished = false

    override fun attachBaseContext(newBase: Context) {
        val preferences = NativePreferenceStore(
            newBase.getSharedPreferences("native-ui", Context.MODE_PRIVATE),
        ).state.value
        super.attachBaseContext(newBase.withNativeLanguage(preferences))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        onBackPressedDispatcher.addCallback(this) { navigateBackOrCancel() }
        val startUrl = safePhoneSecurityUrl(intent.getStringExtra(EXTRA_URL).orEmpty())
        if (startUrl == null) {
            cancel()
            return
        }
        retryUrl = startUrl

        val browser = WebView(this).also { webView = it }
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            // Tencent's verification page can host its challenge in an iframe.
            setAcceptThirdPartyCookies(browser, true)
        }
        browser.setDownloadListener { _, _, _, _, _ -> browser.stopLoading() }
        browser.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress?.progress = newProgress
                progress?.visibility = if (newProgress in 0..99) View.VISIBLE else View.INVISIBLE
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message,
            ): Boolean = false

            override fun onJsPrompt(
                view: WebView,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult,
            ): Boolean {
                val status = parsePhoneSecurityBridgeStatus(message.orEmpty())
                    ?: parsePhoneSecurityBridgeStatus(defaultValue.orEmpty())
                    ?: return false
                result.confirm()
                finishWithStatus(status)
                return true
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                val status = parsePhoneSecurityBridgeStatus(consoleMessage.message().orEmpty()) ?: return false
                finishWithStatus(status)
                return true
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: android.webkit.GeolocationPermissions.Callback,
            ) {
                callback.invoke(origin, false, false)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }
        }
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean = handleNavigation(request.url, request.isForMainFrame)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                updateBackButton(view)
                val href = url ?: run {
                    view.stopLoading()
                    cancel()
                    return
                }
                parsePhoneSecurityBridgeStatus(href)?.let { status ->
                    view.stopLoading()
                    finishWithStatus(status)
                    return
                }
                if (safePhoneSecurityUrl(href) == null) {
                    view.stopLoading()
                    cancel()
                    return
                }
                retryUrl = href
                loadError?.visibility = View.GONE
                view.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                updateBackButton(view)
                if (!finished && safePhoneSecurityUrl(url.orEmpty()) != null) {
                    view.evaluateJavascript(PHONE_SECURITY_BRIDGE_FALLBACK, null)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                if (request.isForMainFrame) showLoadError(view, request.url.toString())
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: android.net.http.SslError,
            ) {
                handler.cancel()
                showLoadError(view, error.url)
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail,
            ): Boolean {
                cancel()
                return true
            }
        }
        val contentView = createContentView(browser)
        setContentView(contentView)
        ViewCompat.requestApplyInsets(contentView)
        CookieManager.getInstance().removeAllCookies {
            if (!isFinishing && !isDestroyed) browser.loadUrl(startUrl)
        }
    }

    override fun onDestroy() {
        cleanWebView()
        super.onDestroy()
    }

    private fun handleNavigation(uri: Uri, isForMainFrame: Boolean): Boolean {
        parsePhoneSecurityBridgeStatus(uri.toString())?.let { status ->
            finishWithStatus(status)
            return true
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return !(isForMainFrame || (uri.scheme ?: "").lowercase() in setOf("about", "blob", "data"))
        }
        retryUrl = uri.toString()
        loadError?.visibility = View.GONE
        webView?.visibility = View.VISIBLE
        return false
    }

    private fun cancel() {
        if (finished) return
        finished = true
        setResult(RESULT_CANCELED)
        finishAndClean()
    }

    private fun finishWithStatus(status: PhoneSecurityBridgeStatus) {
        if (finished) return
        finished = true
        setResult(if (status == PhoneSecurityBridgeStatus.Verified) RESULT_OK else RESULT_CANCELED)
        finishAndClean()
    }

    private fun navigateBackOrCancel() {
        val browser = webView
        if (browser?.canGoBack() == true) browser.goBack() else cancel()
    }

    private fun updateBackButton(browser: WebView) {
        backButton?.apply {
            isEnabled = browser.canGoBack()
            alpha = if (isEnabled) 1f else 0.38f
        }
    }

    private fun createContentView(browser: WebView): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safeArea = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val keyboardBottom = if (insets.isVisible(WindowInsetsCompat.Type.ime())) {
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            } else {
                0
            }
            view.setPadding(
                safeArea.left,
                safeArea.top,
                safeArea.right,
                maxOf(safeArea.bottom, keyboardBottom),
            )
            insets
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            elevation = dp(2).toFloat()
            setBackgroundColor(Color.WHITE)
        }
        val back = ImageButton(this).apply {
            setImageResource(R.drawable.ic_oauth_back)
            setBackgroundResource(android.R.drawable.list_selector_background)
            contentDescription = getString(R.string.phone_security_back)
            isEnabled = false
            alpha = 0.38f
            setOnClickListener { navigateBackOrCancel() }
        }
        backButton = back
        toolbar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        toolbar.addView(
            TextView(this).apply {
                text = getString(R.string.phone_security_title)
                setTextColor(Color.rgb(32, 33, 36))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
            },
            LinearLayout.LayoutParams(0, dp(56), 1f),
        )
        toolbar.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_oauth_close)
                setBackgroundResource(android.R.drawable.list_selector_background)
                contentDescription = getString(R.string.phone_security_close)
                setOnClickListener { cancel() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        val loading = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = false
        }
        progress = loading
        root.addView(loading, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
        val content = FrameLayout(this).apply {
            addView(
                browser,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                createLoadErrorView(),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun createLoadErrorView(): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(32), dp(24), dp(32), dp(24))
            setBackgroundColor(Color.WHITE)
            addView(
                TextView(context).apply {
                    text = getString(R.string.phone_security_load_failed)
                    setTextColor(Color.rgb(32, 33, 36))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                },
            )
            addView(
                TextView(context).apply {
                    text = getString(R.string.phone_security_load_failed_detail)
                    setTextColor(Color.rgb(95, 99, 104))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(10), 0, dp(18)) },
            )
            addView(
                Button(context).apply {
                    text = getString(R.string.phone_security_retry)
                    minHeight = dp(48)
                    setOnClickListener { retry() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)),
            )
            loadError = this
        }

    private fun showLoadError(browser: WebView, failedUrl: String) {
        if (finished) return
        if (safePhoneSecurityUrl(failedUrl) == null) {
            cancel()
            return
        }
        retryUrl = failedUrl
        browser.stopLoading()
        browser.visibility = View.GONE
        progress?.visibility = View.INVISIBLE
        loadError?.visibility = View.VISIBLE
    }

    private fun retry() {
        val target = retryUrl
        val browser = webView
        if (target == null || browser == null || safePhoneSecurityUrl(target) == null) {
            cancel()
            return
        }
        loadError?.visibility = View.GONE
        browser.visibility = View.VISIBLE
        browser.loadUrl(target)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun finishAndClean() {
        cleanWebView()
        finish()
    }

    private fun cleanWebView() {
        webView?.let { browser ->
            (browser.parent as? ViewGroup)?.removeView(browser)
            browser.apply {
                stopLoading()
                clearHistory()
                clearCache(true)
                removeAllViews()
                webViewClient = WebViewClient()
                webChromeClient = null
                destroy()
            }
        }
        webView = null
        backButton = null
        progress = null
        loadError = null
        retryUrl = null
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    companion object {
        const val EXTRA_URL = "org.yaqmc.android.phone_security.url"

        /**
         * Provides the minimal QQ Music JS bridge that the official verification page
         * uses to report completion. Existing page-defined bridges are left untouched.
         */
        private val PHONE_SECURITY_BRIDGE_FALLBACK = """
            (function(){
              function normalize(data){
                if(typeof data==='string'){try{data=JSON.parse(data);}catch(e){}}
                if(Object.prototype.toString.call(data)==='[object Array]')data=data[0]||{};
                return data&&typeof data==='object'?data:{};
              }
              function notify(data){
                try{
                  var payload=JSON.stringify(normalize(data));
                  var frame=document.createElement('iframe');
                  frame.style.cssText='display:none;width:0;height:0;';
                  frame.src='qqmusic://qq.com/ui/setSecureVerificationStatus?p='+encodeURIComponent(payload)+'#0';
                  (document.body||document.documentElement).appendChild(frame);
                  setTimeout(function(){if(frame.parentNode)frame.parentNode.removeChild(frame);},1500);
                }catch(e){}
              }
              if(typeof window.M!=='object'||!window.M)window.M={};
              if(!window.M.client)window.M.client={};
              if(typeof window.M.client.invoke!=='function'){
                window.M.client.invoke=function(obj,method,data,callback){
                  if(typeof data==='function'){callback=data;data={};}
                  if(obj==='ui'&&method==='setSecureVerificationStatus'){
                    notify(data);
                    if(typeof callback==='function')setTimeout(function(){callback({r:0,data:{code:0}});},0);
                  }
                  return null;
                };
              }
              if(!window.M.client.ui)window.M.client.ui={};
              if(typeof window.M.client.ui.setSecureVerificationStatus!=='function'){
                window.M.client.ui.setSecureVerificationStatus=function(data){notify(data);};
              }
              if(typeof window.MusicJsbridge==='undefined'){
                window.MusicJsbridge={
                  isAndroid:true,
                  callbackDict:{},
                  call:function(handler,data,callback){
                    if(typeof data==='function'){callback=data;data={};}
                    if(handler==='ui.setSecureVerificationStatus'||handler==='setSecureVerificationStatus'){
                      notify(data);
                      if(typeof callback==='function')setTimeout(function(){callback({code:0,data:{code:0}});},0);
                    }else if(typeof callback==='function'){
                      setTimeout(function(){callback({code:-1,msg:'unsupported'});},0);
                    }
                    return null;
                  },
                  callHandler:function(){return window.MusicJsbridge.call.apply(window.MusicJsbridge,arguments);},
                  onAPP:function(){},offApp:function(){},bind:function(){},unbind:function(){},
                  _appCallWeb:function(){},_appTriggerWeb:function(){},_openScheme:function(){},updateViewport:function(){}
                };
                window.WebViewJavascriptBridge=window.MusicJsbridge;
              }
            })();
        """.trimIndent()
    }
}
