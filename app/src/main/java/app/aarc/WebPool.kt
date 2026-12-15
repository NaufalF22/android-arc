package app.aarc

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
    private val CHROME_MAJOR: String by lazy {
        Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(ctx))?.groupValues?.get(1) ?: "131"
    }
    private val DESKTOP_UA: String by lazy {
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROME_MAJOR.0.0.0 Safari/537.36"
    }

    // Client hints. The WebView default brand list contains "Android WebView", which Google's
    // sign-in uses to refuse embedded browsers, so present the brands of desktop Chrome instead.
    private fun desktopMetadata(): UserAgentMetadata {
        val v = CHROME_MAJOR
        fun brand(name: String, major: String) = UserAgentMetadata.BrandVersion.Builder()
            .setBrand(name).setMajorVersion(major).setFullVersion("$major.0.0.0").build()
        return UserAgentMetadata.Builder()
            .setBrandVersionList(listOf(brand("Not_A Brand", "24"), brand("Chromium", v), brand("Google Chrome", v)))
            .setFullVersion("$v.0.0.0")
            .setPlatform("Linux")
            .setPlatformVersion("6.5.0")
            .setArchitecture("x86")
            .setBitness(64)
            .setModel("")
            .setMobile(false)
            .build()
    }

    fun view(tab: Tab, profile: String): WebView = views.getOrPut(tab.id) { create(tab, profile) }

    fun current(): WebView? = store.tab?.let { views[it.id] }

    fun drop(id: String) {
        views.remove(id)?.let { it.stopLoading(); it.destroy() }
    }

    fun close(id: String) { store.closeTab(id); drop(id) }

    /** Deletes a Space: closes its tabs and, if no other Space shares the profile, wipes its site data. */
    fun deleteSpace(id: String) {
        if (store.state.spaces.size <= 1) return
        val ids = store.state.spaces.firstOrNull { it.id == id }?.tabs?.map { it.id } ?: return
        val orphan = store.deleteSpace(id)
        ids.forEach { drop(it) }
        if (orphan != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching { ProfileStore.getInstance().deleteProfile(orphan) }
        }
    }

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
                desktopMetadata(),
            )
        }
        // WebView adds "X-Requested-With: <package name>" to requests, which identifies this app to
        // Google. An empty allow-list stops it being sent to any site.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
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
