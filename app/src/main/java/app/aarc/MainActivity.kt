package app.aarc

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

class UiState {
    var bar by mutableStateOf<String?>(null) // command bar text; null = closed
    var sidebar by mutableStateOf(true)
    var newSpace by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var libraryOpen by mutableStateOf(false)
    var sidebarWidth by mutableStateOf(272f) // dp; saved in AppState when a drag ends
    var holdPeek by mutableStateOf(false) // keeps the floating sidebar open while a menu is showing
}

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var pool: WebPool
    private val ui = UiState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(File(filesDir, "state.json")).also { it.sweep(); it.failStaleDownloads() }
        pool = WebPool(this, store)
        ui.sidebarWidth = store.state.sidebarDp
        ui.sidebar = store.state.sidebarShown
        Favicons.init(applicationContext)
        handle(intent)
        setContent { AarcApp(store, pool, ui) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) i.data?.let { store.openTab(it.toString()) }
    }

    override fun onPause() { super.onPause(); store.save() }

    // Arc-style shortcuts, caught before the page sees them.
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && (e.isCtrlPressed || e.isAltPressed)) {
            val t = store.tab
            val k = e.keyCode
            when {
                e.isCtrlPressed && k == KeyEvent.KEYCODE_T -> ui.bar = ""
                e.isCtrlPressed && k == KeyEvent.KEYCODE_L -> ui.bar = t?.url?.takeIf { it != START_URL } ?: ""
                e.isCtrlPressed && k == KeyEvent.KEYCODE_W -> t?.let { pool.close(it.id) }
                e.isCtrlPressed && k == KeyEvent.KEYCODE_D ->
                    t?.let { store.setKind(it.id, if (it.kind == Kind.PINNED) Kind.TODAY else Kind.PINNED) }
                e.isCtrlPressed && k == KeyEvent.KEYCODE_S -> ui.sidebar = !ui.sidebar
                e.isCtrlPressed && k == KeyEvent.KEYCODE_R -> pool.reload()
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
