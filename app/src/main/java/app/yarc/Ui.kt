package app.yarc

import android.app.Activity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

@Composable
fun YarcApp(store: Store, pool: WebPool, ui: UiState) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        val s = store.state
        val space = s.spaces.first { it.id == s.activeSpace }
        val tab = space.tabs.firstOrNull { it.id == s.activeTab }
        val activity = LocalContext.current as Activity
        val bg = Color(space.color).copy(alpha = .22f).compositeOver(MaterialTheme.colorScheme.background)

        Box(Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
        Row(Modifier.fillMaxSize()) {
            if (ui.sidebar) Sidebar(store, pool, ui, space, tab, Modifier.width(272.dp).fillMaxHeight())
            Box(
                Modifier.weight(1f).fillMaxHeight().padding(6.dp)
                    .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
            ) {
                if (tab != null) {
                    AndroidView(
                        factory = { FrameLayout(it) },
                        modifier = Modifier.fillMaxSize(),
                        update = { frame ->
                            val w = pool.view(tab, space.profile)
                            if (frame.getChildAt(0) !== w) {
                                frame.removeAllViews()
                                (w.parent as? ViewGroup)?.removeView(w)
                                frame.addView(w, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            }
                        },
                    )
                } else {
                    Text("Press Ctrl+T to open a tab", Modifier.align(Alignment.Center))
                }
                if (!ui.sidebar) TextButton({ ui.sidebar = true }, Modifier.align(Alignment.TopStart)) { Text("☰") }
            }
        }
        if (!ui.sidebar) EdgePeek(store, pool, ui, space, tab)
        }
        ui.bar?.let { CommandBar(store, pool, ui, it) }
        if (ui.newSpace) NewSpaceDialog(store, ui)
        BackHandler(enabled = tab != null) {
            val w = pool.current()
            if (w?.canGoBack() == true) w.goBack() else activity.moveTaskToBack(true)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Sidebar(store: Store, pool: WebPool, ui: UiState, space: Space, active: Tab?, m: Modifier) {
    Column(m.padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Nav("←") { pool.current()?.takeIf { it.canGoBack() }?.goBack() }
            Nav("→") { pool.current()?.takeIf { it.canGoForward() }?.goForward() }
            Nav("⟳") { pool.current()?.reload() }
            Spacer(Modifier.weight(1f))
            Nav(if (ui.sidebar) "☰" else "📌") { ui.sidebar = !ui.sidebar }
        }
        Surface(
            shape = RoundedCornerShape(10.dp), tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).clickable { ui.bar = active?.url ?: "" },
        ) {
            Text(
                if (active == null) "Search or enter URL" else host(active.url),
                Modifier.padding(10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }

        val favs = space.tabs.filter { it.kind == Kind.FAV }
        if (favs.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
                favs.forEach { t ->
                    Text(
                        host(t.home ?: t.url).take(1).uppercase(),
                        Modifier.padding(end = 6.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (t.id == active?.id) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant)
                            .combinedClickable(onClick = { store.selectTab(t.id) }, onLongClick = { store.setKind(t.id, Kind.TODAY) })
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }

        val pinned = space.tabs.filter { it.kind == Kind.PINNED }
        val today = space.tabs.filter { it.kind == Kind.TODAY }
        LazyColumn(Modifier.weight(1f)) {
            items(pinned, key = { it.id }) { TabItem(store, pool, ui, it, it.id == active?.id) }
            if (pinned.isNotEmpty()) item { HorizontalDivider(Modifier.padding(vertical = 6.dp)) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ ui.bar = "" }) { Text("＋ New Tab") }
                    Spacer(Modifier.weight(1f))
                    TextButton({ pool.clearToday() }) { Text("Clear") }
                }
            }
            items(today, key = { it.id }) { TabItem(store, pool, ui, it, it.id == active?.id) }
        }

        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            store.state.spaces.forEach { sp ->
                Text(
                    sp.emoji,
                    Modifier.clip(CircleShape)
                        .background(if (sp.id == space.id) Color(sp.color).copy(alpha = .35f) else Color.Transparent)
                        .clickable { store.selectSpace(sp.id) }.padding(8.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text("＋", Modifier.clip(CircleShape).clickable { ui.newSpace = true }.padding(8.dp))
        }
    }
}

/**
 * Auto-hide sidebar. While the docked sidebar is hidden, an invisible strip on the left edge
 * slides the sidebar in as an overlay when the mouse/touchpad pointer rests on it, and slides it
 * away again once the pointer leaves. The 📌 button docks it. Touch uses the ☰ button instead.
 */
@Composable
private fun BoxScope.EdgePeek(store: Store, pool: WebPool, ui: UiState, space: Space, tab: Tab?) {
    val stripSrc = remember { MutableInteractionSource() }
    val panelSrc = remember { MutableInteractionSource() }
    val onStrip by stripSrc.collectIsHoveredAsState()
    val onPanel by panelSrc.collectIsHoveredAsState()
    val want = onStrip || onPanel || ui.holdPeek
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(want) {
        delay(if (want) 100L else 350L) // small delays avoid flicker when the pointer crosses edge <-> panel
        show = want
    }
    Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(8.dp).hoverable(stripSrc))
    AnimatedVisibility(
        visible = show,
        modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight(),
        enter = slideInHorizontally { -it },
        exit = slideOutHorizontally { -it },
    ) {
        Surface(
            modifier = Modifier.fillMaxHeight().hoverable(panelSrc),
            shape = RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 12.dp,
        ) {
            Sidebar(store, pool, ui, space, tab, Modifier.width(272.dp).fillMaxHeight())
        }
    }
}

@Composable
private fun Nav(label: String, onClick: () -> Unit) =
    Text(label, Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabItem(store: Store, pool: WebPool, ui: UiState, t: Tab, selected: Boolean) {
    var menu by remember { mutableStateOf(false) }
    DisposableEffect(menu) {
        if (menu) ui.holdPeek = true
        onDispose { if (menu) ui.holdPeek = false }
    }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                .combinedClickable(onClick = { store.selectTab(t.id) }, onLongClick = { menu = true })
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Arc-style "/" marker when a pinned tab has navigated away from its pinned URL
            if (t.kind == Kind.PINNED && t.home != null && t.url != t.home) Text("/ ")
            Text(t.title.ifBlank { host(t.url) }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("✕", Modifier.clickable { pool.close(t.id) }.padding(start = 8.dp))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (t.kind == Kind.PINNED) "Unpin" else "Pin") },
                onClick = { store.setKind(t.id, if (t.kind == Kind.PINNED) Kind.TODAY else Kind.PINNED); menu = false },
            )
            DropdownMenuItem(
                text = { Text(if (t.kind == Kind.FAV) "Remove favorite" else "Make favorite") },
                onClick = { store.setKind(t.id, if (t.kind == Kind.FAV) Kind.TODAY else Kind.FAV); menu = false },
            )
            DropdownMenuItem(text = { Text("Close") }, onClick = { pool.close(t.id); menu = false })
        }
    }
}

@Composable
fun CommandBar(store: Store, pool: WebPool, ui: UiState, initial: String) {
    var q by remember(initial) { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val editing = initial.isNotBlank() // Ctrl+L edits the current tab; Ctrl+T opens a new one

    fun go(text: String) {
        if (text.isBlank()) return
        val url = normalize(text)
        val w = pool.current()
        if (editing && w != null) w.loadUrl(url) else store.openTab(url)
        ui.bar = null
    }

    val matches = if (q.text.isBlank() || editing) emptyList() else
        store.state.spaces.flatMap { it.tabs }.filter { (it.title + " " + it.url).contains(q.text, ignoreCase = true) }.take(5)

    Dialog(onDismissRequest = { ui.bar = null }) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(12.dp)) {
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    placeholder = { Text("Search or enter URL") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                    keyboardActions = KeyboardActions(onGo = { go(q.text) }),
                )
                matches.forEach { t ->
                    Text(
                        "Switch to tab: " + t.title.ifBlank { host(t.url) },
                        Modifier.fillMaxWidth().clickable { store.selectTab(t.id); ui.bar = null }.padding(10.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (q.text.isNotBlank()) {
                    Text("Open “${q.text}”", Modifier.fillMaxWidth().clickable { go(q.text) }.padding(10.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun NewSpaceDialog(store: Store, ui: UiState) {
    var name by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf("🚀") }
    var share by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { ui.newSpace = false },
        title = { Text("New Space") },
        confirmButton = { TextButton({ store.addSpace(name, emoji, share); ui.newSpace = false }) { Text("Create") } },
        dismissButton = { TextButton({ ui.newSpace = false }) { Text("Cancel") } },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(emoji, { emoji = it }, label = { Text("Emoji") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(share, { share = it })
                    Text("Share profile with “${store.space.name}”")
                }
            }
        },
    )
}
