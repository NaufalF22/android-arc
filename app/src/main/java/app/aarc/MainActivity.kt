package app.aarc

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import java.io.File

data class WebContextMenu(
    val tabId: String,
    val linkUri: String?,
    val imageUri: String?,
    val linkText: String?,
    val altText: String?,
    val title: String?,
    val x: Int = 24,
    val y: Int = 100,
)

class UiState {
    var webContextMenu by mutableStateOf<WebContextMenu?>(null)
    var findOpen by mutableStateOf(false)
    var bar by mutableStateOf<String?>(null) // command bar text; null = closed
    var sidebar by mutableStateOf(true)
    var newSpace by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var libraryOpen by mutableStateOf(false)
    var splitPicker by mutableStateOf(false)
    var splitTabId by mutableStateOf<String?>(null)   // right pane of the split view
    var splitLeftId by mutableStateOf<String?>(null)  // left pane; the pair stays put while focus moves between them

    fun startSplit(left: String, right: String) { splitLeftId = left; splitTabId = right }
    fun endSplit() { splitLeftId = null; splitTabId = null }
    var splitRatio by mutableStateOf(0.5f)
    var draggedTabId by mutableStateOf<String?>(null)
    var dragPosition by mutableStateOf(Offset.Zero)
    var pinDropBounds by mutableStateOf<Rect?>(null)
    var favDropBounds by mutableStateOf<Rect?>(null)
    var webDropBounds by mutableStateOf<Rect?>(null)
    var sidebarWidth by mutableStateOf(272f) // dp; saved in AppState when a drag ends
    var holdPeek by mutableStateOf(false) // keeps the floating sidebar open while a menu is showing
    var hint by mutableStateOf(0)         // -1 / +1: arrow flashed after a swipe went back / forward
    var hintTick by mutableStateOf(0L)
}

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var pool: WebPool
    private val ui = UiState()
    private lateinit var swipe: SwipeNav

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(File(filesDir, "state.json")).also { it.sweep(); it.failStaleDownloads() }
        pool = WebPool(this, store)
        pool.onPageContextMenu = { tabId ->
            ui.webContextMenu = WebContextMenu(tabId, null, null, null, null, null)
        }
        pool.onContextMenu = { tabId, x, y, element ->
            ui.webContextMenu = WebContextMenu(
                tabId = tabId,
                linkUri = element.linkUri,
                imageUri = null,
                linkText = null,
                altText = null,
                title = null,
                x = x,
                y = y,
            )
        }
        swipe = SwipeNav(
            this,
            { store.state.settings },
            { dir ->
                val moved = if (dir < 0) pool.canGoBack().also { if (it) pool.back() }
                else pool.canGoForward().also { if (it) pool.forward() }
                if (moved) { ui.hint = dir; ui.hintTick = System.nanoTime() }
            },
            inSidebar = { x ->
                if (!ui.sidebar) false else {
                    val width = store.state.sidebarDp * resources.displayMetrics.density
                    if (store.state.settings.sidebarRight) x >= resources.displayMetrics.widthPixels - width else x <= width
                }
            },
            changeSpace = { direction ->
                val spaces = store.state.spaces
                val index = spaces.indexOfFirst { it.id == store.state.activeSpace }
                if (index >= 0) store.spaceAt((index + direction).coerceIn(0, spaces.lastIndex))
            },
        )
        ui.sidebarWidth = store.state.sidebarDp
        ui.sidebar = store.state.sidebarShown
        Favicons.init(applicationContext)
        store.state.settings.let { if (it.autoCheckUpdates) Updater.check(applicationContext, it.updateChannel, quiet = true) }
        handle(intent)
        setContent { AarcApp(store, pool, ui) }
    }

    @Deprecated("Deprecated in Android, kept for GeckoView's prompt callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        pool.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) i.data?.let { store.openTab(it.toString()) }
    }

    override fun onPause() { super.onPause(); store.save() }

    override fun onDestroy() {
        if (::pool.isInitialized) pool.releaseDragPermissions()
        super.onDestroy()
    }

    // Two-finger swipes are watched here, before the page sees the touches.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (swipe.onTouchpadGesture(ev)) return true
        if (swipe.onTouch(ev)) {
            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL } // let go of the page
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        swipe.onGeneric(ev) || super.dispatchGenericMotionEvent(ev)

    // Arc-style shortcuts, caught before the page sees them.
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && (e.isCtrlPressed || e.isAltPressed)) {
            val t = store.tab
            val k = e.keyCode
            when {
                e.isCtrlPressed && e.isShiftPressed && k == KeyEvent.KEYCODE_N -> {
                    store.openTab("about:blank", "Incognito", privateMode = true); ui.bar = ""
                }
                e.isCtrlPressed && k == KeyEvent.KEYCODE_T -> { store.openTab("about:blank", "New Tab"); ui.bar = "" }
                e.isCtrlPressed && k == KeyEvent.KEYCODE_L -> ui.bar = t?.url?.takeIf { it != START_URL } ?: ""
                e.isCtrlPressed && k == KeyEvent.KEYCODE_W -> t?.let { pool.close(it.id) }
                e.isCtrlPressed && k == KeyEvent.KEYCODE_D ->
                    t?.let { store.setKind(it.id, if (it.kind == Kind.PINNED) Kind.TODAY else Kind.PINNED) }
                e.isCtrlPressed && k == KeyEvent.KEYCODE_S -> ui.sidebar = !ui.sidebar
                e.isCtrlPressed && k == KeyEvent.KEYCODE_R -> pool.reload()
                e.isCtrlPressed && k == KeyEvent.KEYCODE_F -> ui.findOpen = true
                e.isCtrlPressed && k == KeyEvent.KEYCODE_COMMA -> ui.settingsOpen = true
                e.isCtrlPressed && k == KeyEvent.KEYCODE_H -> ui.libraryOpen = true
                e.isAltPressed && k in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 ->
                    store.spaceAt(k - KeyEvent.KEYCODE_1)
                else -> return super.dispatchKeyEvent(e)
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }
}
