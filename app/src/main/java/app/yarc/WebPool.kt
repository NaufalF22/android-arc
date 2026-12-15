package app.yarc

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Keeps one live WebView per open tab. Each Space's profile isolates cookies/storage/cache. */
class WebPool(private val ctx: Context, private val store: Store) {
    private val views = HashMap<String, WebView>()

    // Always request desktop sites: desktop Linux Chrome UA, using the WebView's own Chrome version.
    private val DESKTOP_UA: String by lazy {
        val major = Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(ctx))?.groupValues?.get(1) ?: "131"
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
    }

    fun view(tab: Tab, profile: String): WebView = views.getOrPut(tab.id) { create(tab, profile) }

    fun current(): WebView? = store.tab?.let { views[it.id] }

    fun drop(id: String) {
        views.remove(id)?.let { it.stopLoading(); it.destroy() }
    }

    fun close(id: String) { store.closeTab(id); drop(id) }

    fun clearToday() { store.clearToday().forEach { drop(it) } }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(tab: Tab, profile: String): WebView = WebView(ctx).apply {
        // Must happen before the first load. Falls back to the shared default profile if unsupported.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            ProfileStore.getInstance().getOrCreateProfile(profile)
            WebViewCompat.setProfile(this, profile)
        }
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            userAgentString = DESKTOP_UA
        }
        // Client hints (sec-ch-ua-*) must also say "desktop", or sites still detect Android/mobile.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            WebSettingsCompat.setUserAgentMetadata(
                settings,
                UserAgentMetadata.Builder().setMobile(false).setPlatform("Linux").build(),
            )
        }
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(v: WebView, url: String, isReload: Boolean) {
                store.navigated(tab.id, url, v.title ?: "")
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(v: WebView, title: String) {
                store.navigated(tab.id, v.url ?: tab.url, title)
            }
        }
        loadUrl(tab.url)
    }
}
