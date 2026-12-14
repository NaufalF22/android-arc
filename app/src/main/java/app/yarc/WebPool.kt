package app.yarc

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Keeps one live WebView per open tab. Each Space's profile isolates cookies/storage/cache. */
class WebPool(private val ctx: Context, private val store: Store) {
    private val views = HashMap<String, WebView>()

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
            // Desktop-ish UA: Googlebook is a laptop.
            userAgentString = userAgentString.replace(" Mobile", "")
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
