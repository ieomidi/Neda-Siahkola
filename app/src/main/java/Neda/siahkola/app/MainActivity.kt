package Neda.siahkola.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.graphics.drawable.GradientDrawable

class MainActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var splashOverlay: FrameLayout
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var firstPageLoaded = false
    private var lastPaymentAuthority: String? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = fileCallback ?: return@registerForActivityResult
        fileCallback = null
        callback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        root = FrameLayout(this)
        webView = WebView(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ContextCompat.getColorStateList(this@MainActivity, android.R.color.holo_blue_dark)
        }
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))
        root.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))
        showBrandSplash()
        setContentView(root)

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = true
            userAgentString = "$userAgentString NedaAndroidApp/1.0.1"
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.fileCallback?.onReceiveValue(null)
                this@MainActivity.fileCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: return false
                    filePicker.launch(intent)
                    true
                } catch (_: Exception) {
                    this@MainActivity.fileCallback = null
                    false
                }
            }

            // Some checkout/gateway pages use window.open() or target="_blank".
            // Route that popup through the same safe navigation/payment handler.
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val popup = WebView(this@MainActivity)
                popup.settings.javaScriptEnabled = true
                popup.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val handled = handleNavigation(request.url)
                        if (!handled) webView.loadUrl(request.url.toString())
                        return true
                    }
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        if (!url.isNullOrBlank()) {
                            val handled = handleNavigation(Uri.parse(url))
                            if (handled) view?.stopLoading()
                        }
                    }
                }
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return handleNavigation(request.url)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return handleNavigation(Uri.parse(url))
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank() && handleNavigation(Uri.parse(url))) {
                    view?.stopLoading()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                suppressPwaInstallUi()
                if (!firstPageLoaded) {
                    firstPageLoaded = true
                    splashOverlay.animate().alpha(0f).setDuration(220).withEndAction {
                        root.removeView(splashOverlay)
                    }.start()
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, _, _, _, _ ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "برنامه‌ای برای دریافت این فایل پیدا نشد", Toast.LENGTH_SHORT).show()
            }
        })

        val returnUrl = deepLinkReturnUrl(intent)
        if (returnUrl != null) {
            webView.loadUrl(returnUrl)
        } else if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(START_URL)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    private fun showBrandSplash() {
        splashOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(244, 247, 246))
            alpha = 1f
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.neda_splash_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }
        val logoSize = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 0.70f).toInt().coerceAtMost(dp(340))
        val logoParams = FrameLayout.LayoutParams(logoSize, logoSize, Gravity.CENTER)
        splashOverlay.addView(logo, logoParams)
        val loading = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ContextCompat.getColorStateList(this@MainActivity, android.R.color.darker_gray)
        }
        splashOverlay.addView(loading, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(48) })
        root.addView(splashOverlay, FrameLayout.LayoutParams(-1, -1))
    }

    /**
     * Payment architecture:
     * 1) WooCommerce creates the Zarinpal authority on the WordPress server (hosting IP).
     * 2) When WebView receives StartPay, it opens a merchant-domain bridge URL in Chrome Custom Tabs.
     * 3) The bridge endpoint on nedasiahkola.ir redirects to Zarinpal, preserving a web referrer.
     * 4) WooCommerce's existing callback verifies payment server-side.
     * 5) The thank-you page offers neda://payment-return?url=... to return to this app.
     */
    private fun handleNavigation(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return true
        if (scheme == "neda" && uri.host == "payment-return") {
            val target = deepLinkReturnUrl(Intent(Intent.ACTION_VIEW, uri))
            if (target != null) webView.loadUrl(target) else webView.loadUrl(START_URL)
            return true
        }
        if (scheme != "http" && scheme != "https") {
            openExternal(uri)
            return true
        }

        val host = uri.host?.lowercase().orEmpty()
        if (isZarinpalHost(host) && uri.path.orEmpty().contains("/StartPay/", ignoreCase = true)) {
            val match = START_PAY_REGEX.find(uri.path.orEmpty())
            val authority = match?.groupValues?.getOrNull(1)
            if (authority.isNullOrBlank()) {
                Toast.makeText(this, "شناسه پرداخت زرین‌پال قابل تشخیص نیست", Toast.LENGTH_LONG).show()
                return true
            }
            if (lastPaymentAuthority == authority) return true
            lastPaymentAuthority = authority
            val mode = if (match.groupValues.getOrNull(2).equals("ZarinGate", true)) "zaringate" else "normal"
            val bridge = Uri.parse(PAYMENT_BRIDGE_BASE)
                .buildUpon()
                .appendPath(authority)
                .appendQueryParameter("mode", mode)
                .appendQueryParameter("native_app", "1")
                .build()
            openPaymentBrowser(bridge)
            return true
        }
        return false
    }

    private fun isZarinpalHost(host: String): Boolean = host == "zarinpal.com" || host.endsWith(".zarinpal.com") || host == "zarinp.al" || host.endsWith(".zarinp.al")

    private fun openPaymentBrowser(uri: Uri) {
        try {
            val tabs = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setUrlBarHidingEnabled(false)
                .build()
            tabs.launchUrl(this, uri)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "مرورگر برای انجام پرداخت در دسترس نیست", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun deepLinkReturnUrl(source: Intent?): String? {
        val data = source?.data ?: return null
        if (data.scheme != "neda" || data.host != "payment-return") return null
        lastPaymentAuthority = null
        val target = data.getQueryParameter("url") ?: return null
        val parsed = Uri.parse(target)
        if (parsed.scheme != "https" || parsed.host?.lowercase() != SITE_HOST) return null
        return target
    }

    private fun suppressPwaInstallUi() {
        val js = """
            (function(){
              try { localStorage.setItem('neda_native_android_app','1'); } catch(e) {}
              if (window.__nedaPwaHooked) return;
              window.__nedaPwaHooked = true;
              window.addEventListener('beforeinstallprompt', function(e){ e.preventDefault(); window.__nedaDeferredInstallPrompt = null; });
              var selectors = ['#pwa-install','.pwa-install','.pwa-install-popup','.pwa-install-modal','.pwa-prompt','.pwa-install-button','[data-pwa-install]'];
              function hideKnownPrompts(){
                selectors.forEach(function(s){ document.querySelectorAll(s).forEach(function(el){ el.style.setProperty('display','none','important'); }); });
                document.querySelectorAll('body *').forEach(function(el){
                  if(el.children.length===0 && /نصب وب.?اپلیکیشن/.test((el.textContent||'').trim())){
                    var box=el.closest('[role=dialog],.modal,.popup,.offcanvas,section,div');
                    if(box) box.style.setProperty('display','none','important');
                  }
                });
              }
              hideKnownPrompts();
              new MutationObserver(hideKnownPrompts).observe(document.documentElement,{childList:true,subtree:true});
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun openExternal(uri: Uri) {
        val intent = when (uri.scheme?.lowercase()) {
            "tel" -> Intent(Intent.ACTION_DIAL, uri)
            "mailto" -> Intent(Intent.ACTION_SENDTO, uri)
            "sms", "smsto" -> Intent(Intent.ACTION_SENDTO, uri)
            "geo" -> Intent(Intent.ACTION_VIEW, uri)
            "intent" -> try { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) } catch (_: Exception) { null }
            else -> Intent(Intent.ACTION_VIEW, uri)
        }
        try {
            if (intent != null) startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "برنامه مناسب برای باز کردن این پیوند نصب نیست", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) { /* Ignore unsupported external schemes safely. */ }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkReturnUrl(intent)?.let { webView.loadUrl(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        CookieManager.getInstance().flush()
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val SITE_HOST = "nedasiahkola.ir"
        private const val START_URL = "https://nedasiahkola.ir/m/?native_app=1"
        private const val PAYMENT_BRIDGE_BASE = "https://nedasiahkola.ir/neda-payment-bridge"
        private val START_PAY_REGEX = Regex("/StartPay/([A-Za-z0-9_-]{8,64})(/ZarinGate)?", RegexOption.IGNORE_CASE)
    }
}
