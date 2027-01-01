package app.aarc

import android.net.Uri
import android.content.Context
import android.content.Intent
import android.app.Activity
import android.view.DragEvent
import android.view.DragAndDropPermissions
import android.os.Build
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse

// GeckoRuntime can only be created once per process.
private var sharedRuntime: GeckoRuntime? = null
private fun runtime(ctx: Context): GeckoRuntime =
    sharedRuntime ?: GeckoRuntime.create(ctx.applicationContext).also { sharedRuntime = it }

/**
 * One live GeckoSession per open tab (Firefox's engine, so Google accepts the sign-in).
 * A Space's profile name is passed to Gecko as the session "context id": each context id gets
 * its own cookies, storage and cache. Pages always load in desktop mode.
 */
class WebPool(private val ctx: Context, private val store: Store) {
    private val rt get() = runtime(ctx)
    private val sessions = HashMap<String, GeckoSession>()
    private val canBack = HashMap<String, Boolean>()
    private val canFwd = HashMap<String, Boolean>()

    /** GeckoViews currently hosting sessions (one per visible split pane). */
    private val hosts = HashMap<String, GeckoView>()

    var onContextMenu: ((String, Int, Int, GeckoSession.ContentDelegate.ContextElement) -> Unit)? = null
    var onPageContextMenu: ((String) -> Unit)? = null

    private var pendingFilePrompt: GeckoSession.PromptDelegate.FilePrompt? = null
    private var pendingFileResult: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? = null
    private val filePickerRequest = 7402
    // Keep URI grants alive while Gecko consumes the dropped content. Released with the Activity.
    private val dragPermissions = mutableListOf<DragAndDropPermissions>()

    fun retainDragPermissions(event: DragEvent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        runCatching { (ctx as? Activity)?.requestDragAndDropPermissions(event) }
            .getOrNull()?.let(dragPermissions::add)
    }

    fun releaseDragPermissions() {
        dragPermissions.forEach { permissions -> runCatching { permissions.release() } }
        dragPermissions.clear()
    }

    /** Completes the Gecko file-input prompt after Android's document picker returns. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != filePickerRequest) return false
        val prompt = pendingFilePrompt
        val result = pendingFileResult
        pendingFilePrompt = null
        pendingFileResult = null
        if (prompt != null && result != null) {
            val uris = buildList {
                data?.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add)
                }
                if (isEmpty()) data?.data?.let(::add)
            }.distinct()
            val response = if (resultCode == Activity.RESULT_OK && uris.isNotEmpty()) {
                prompt.confirm(ctx, uris.toTypedArray())
            } else {
                prompt.dismiss()
            }
            result.complete(response)
        }
        return true
    }

    /** WebExtension management and the permission prompt (see ExtensionManager). */
    val extensions = ExtensionManager(rt)

    init { extensions.attach() }

    private fun newSession(profile: String, privateMode: Boolean = false) = GeckoSession(
        GeckoSessionSettings.Builder()
            .contextId(if (privateMode) null else profile)
            .usePrivateMode(privateMode)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_DESKTOP)
            .build()
    )

    private fun session(tab: Tab, profile: String): GeckoSession = sessions.getOrPut(tab.id) {
        newSession(profile, tab.privateMode).also {
            wire(tab.id, profile, tab.privateMode, it)
            it.open(rt)
            it.loadUri(tab.url)
        }
    }

    /** Shows [tab] in the on-screen GeckoView, creating its session on first use. */
    fun show(tab: Tab, profile: String, gv: GeckoView) {
        val s = session(tab, profile)
        // A session can be shown by one view at a time. If another pane still holds it (a pane changing tabs,
        // or a tab moving between the full view and a split pane), take it over instead of showing it twice.
        for (other in hosts.values.toList()) if (other !== gv && other.session === s) other.releaseSession()
        if (gv.session !== s) {
            if (gv.session != null) gv.releaseSession()
            gv.setSession(s)
        }
        hosts.entries.removeAll { it.value === gv }
        hosts[tab.id] = gv
    }

    /** Remove a view from the host map when Compose disposes a pane. */
    fun detach(gv: GeckoView) {
        hosts.entries.removeAll { it.value === gv }
        if (gv.session != null) gv.releaseSession()
    }

    private fun wire(id: String, profile: String, privateMode: Boolean, s: GeckoSession) {
        // Set before open() (works around a GeckoView bug).
        s.promptDelegate = object : GeckoSession.PromptDelegate {
            override fun onFilePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.FilePrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                pendingFilePrompt?.let { old ->
                    pendingFileResult?.complete(old.dismiss())
                }
                pendingFilePrompt = prompt
                pendingFileResult = result

                val folder = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER
                val mimeTypes = prompt.mimeTypes
                val intent = Intent(
                    if (folder) Intent.ACTION_OPEN_DOCUMENT_TREE else Intent.ACTION_OPEN_DOCUMENT
                ).apply {
                    if (!folder) {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = mimeTypes?.firstOrNull() ?: "*/*"
                        if (!mimeTypes.isNullOrEmpty() && mimeTypes.size > 1) {
                            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
                        }
                        putExtra(
                            Intent.EXTRA_ALLOW_MULTIPLE,
                            prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
                        )
                    }
                }
                try {
                    (ctx as Activity).startActivityForResult(intent, filePickerRequest)
                } catch (_: Exception) {
                    pendingFilePrompt = null
                    pendingFileResult = null
                    result.complete(prompt.dismiss())
                }
                return result
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement,
            ) {
                onContextMenu?.invoke(id, screenX, screenY, element)
            }
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) {
                    store.retitle(id, title)
                    if (!privateMode) store.tabUrl(id)?.let { store.retitleVisit(profile, it, title) }
                }
            }
            // A response GeckoView can't show (a download): save it from the stream it already opened.
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                Downloads.start(ctx.applicationContext, store, response, privateMode)
            }
            override fun onCloseRequest(session: GeckoSession) { close(id) } // window.close()
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                if (url != null && !url.startsWith("file:///android_asset/aarc_error.html")) {
                    store.relocated(id, url)
                    if (!privateMode) store.recordVisit(profile, url)
                }
            }
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { canBack[id] = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { canFwd[id] = canGoForward }

            // Router/admin pages often use self-signed certificates. Only bypass
            // certificate errors for loopback and RFC1918/link-local destinations.
            override fun onCertificateError(
                session: GeckoSession,
                certificate: org.mozilla.geckoview.SslInfo,
                isRecoverable: Boolean,
            ): GeckoResult<GeckoSession.AllowOrDeny> {
                val host = runCatching { android.net.Uri.parse(session.currentUri).host?.lowercase() }.getOrNull().orEmpty()
                val parts = host.split(".")
                val octets = if (parts.size == 4) parts.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } } else emptyList()
                val local = host == "localhost" || host.endsWith(".local") ||
                    (octets.size == 4 && (
                        octets[0] == 10 ||
                        (octets[0] == 192 && octets[1] == 168) ||
                        (octets[0] == 172 && octets[1] in 16..31) ||
                        octets[0] == 127 ||
                        (octets[0] == 169 && octets[1] == 254)
                    ))
                return GeckoResult.fromValue(
                    if (local && isRecoverable) GeckoSession.AllowOrDeny.ALLOW
                    else GeckoSession.AllowOrDeny.DENY
                )
            }

            // Show a local browser-style error page for failed top-level navigations.
            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: org.mozilla.geckoview.WebRequestError,
            ): GeckoResult<String> {
                val failedUrl = Uri.encode(uri.orEmpty())
                val message = Uri.encode(error.message ?: "The page could not be loaded.")
                return GeckoResult.fromValue(
                    "file:///android_asset/aarc_error.html?url=$failedUrl&code=${error.code}&category=${error.category}&message=$message"
                )
            }

            // window.open(): Google sign-in popups need a real child window that keeps its opener,
            // so hand Gecko a new session and show it as a new tab.
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val child = newSession(profile, privateMode)
                val tab = Tab(url = uri, privateMode = privateMode)
                sessions[tab.id] = child
                wire(tab.id, profile, privateMode, child)
                store.addTab(tab)
                return GeckoResult.fromValue(child)
            }
        }
    }

    private fun current(): GeckoSession? = store.tab?.let { sessions[it.id] }

    fun canGoBack(): Boolean = store.tab?.let { canBack[it.id] } == true
    fun canGoForward(): Boolean = store.tab?.let { canFwd[it.id] } == true
    fun back() { current()?.goBack(true) }
    fun forward() { current()?.goForward(true) }
    fun reload() { current()?.reload() }

    fun loadInTab(id: String, url: String) {
        sessions[id]?.loadUri(url)
    }

    fun showPageContext(id: String) {
        onPageContextMenu?.invoke(id)
    }

    fun findInTab(id: String, query: String, forward: Boolean = true) {
        sessions[id]?.finder?.find(
            query,
            if (forward) GeckoSession.FINDER_FIND_FORWARD else 0,
        )
    }

    fun clearFindInTab(id: String) {
        sessions[id]?.finder?.clear()
    }

    /** Loads [url] in the active tab. Returns false if there is no live tab. */
    fun load(url: String): Boolean {
        val s = current() ?: return false
        s.loadUri(url)
        return true
    }

    fun drop(id: String) {
        val s = sessions.remove(id) ?: return
        hosts.remove(id)?.takeIf { it.session === s }?.releaseSession()
        s.close()
        canBack.remove(id)
        canFwd.remove(id)
    }

    fun close(id: String) { store.closeTab(id); drop(id) }

    /** Deletes a Space: closes its tabs and, if no other Space shares the profile, wipes its site data. */
    fun deleteSpace(id: String) {
        if (store.state.spaces.size <= 1) return
        val ids = store.state.spaces.firstOrNull { it.id == id }?.tabs?.map { it.id } ?: return
        val orphan = store.deleteSpace(id)
        ids.forEach { drop(it) }
        if (orphan != null) runCatching { rt.storageController.clearDataForSessionContext(orphan) }
    }

    fun clearToday() { store.clearToday().forEach { drop(it) } }
}
