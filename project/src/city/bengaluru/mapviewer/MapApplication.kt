package city.bengaluru.mapviewer

import android.app.Application
import android.os.Build
import android.webkit.WebSettings
import android.webkit.WebView
import kotlin.concurrent.thread

class MapApplication : Application() {

    private var preWarmedWebView: WebView? = null

    override fun onCreate() {
        super.onCreate()
        // Pre-warm WebView on background thread ASAP
        // This spins up Chromium JS engine, GPU context, network stack
        // so MapActivity.createMap() just reuses the warmed instance
        thread {
            val dummy = WebView(this@MapApplication)
            val settings = dummy.settings
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setGeolocationEnabled(true)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setAllowFileAccess(false)
            settings.setAllowContentAccess(false)
            settings.setUseWideViewPort(true)
            // Load about:blank to trigger renderer process creation
            dummy.loadUrl("about:blank")
            // Hold reference briefly then release
            Thread.sleep(100)
            dummy.destroy()
            preWarmedWebView = null
        }.also { thread: Thread ->
            thread.priority = Thread.MIN_PRIORITY
        }
    }

    // Called by MapActivity to get a pre-warmed WebView if available
    fun takePreWarmedWebView(): WebView? = preWarmedWebView?.also { preWarmedWebView = null }
}