package app.aarc

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import android.view.DragEvent
import android.os.Build
import org.mozilla.geckoview.GeckoView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

@Composable
fun AarcApp(store: Store, pool: WebPool, ui: UiState) {
    val ctx = LocalContext.current
    // Remember whether the sidebar was hidden, so it comes back the same way on the next launch.
    LaunchedEffect(ui.sidebar) { store.setSidebarShown(ui.sidebar) }
    val system = isSystemInDarkTheme()
    val dark = when (store.state.settings.theme) {
        ThemeMode.SYSTEM -> system
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val wallpaperSeed = rememberWallpaperSeed()
    val activeSpace = store.state.spaces.first { it.id == store.state.activeSpace }
    val seed = when (store.state.settings.colorSource) {
        ColorSource.WALLPAPER -> wallpaperSeed
        ColorSource.SPACE -> Color(activeSpace.color)
        ColorSource.SYSTEM -> null
    }
    val colors = when {
        seed != null -> monetScheme(seed, dark)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors) {
        val s = store.state
        val space = s.spaces.first { it.id == s.activeSpace }
        val tab = space.tabs.firstOrNull { it.id == s.activeTab }
        val splitTab = space.tabs.firstOrNull { it.id == ui.splitTabId && it.id != tab?.id }
        LaunchedEffect(space.id, splitTab?.id) {
            if (ui.splitTabId != null && splitTab == null) ui.splitTabId = null
        }
        val activity = LocalContext.current as Activity
        val bg = Color(space.color).copy(alpha = .10f).compositeOver(MaterialTheme.colorScheme.primaryContainer)
        // Text outside a Surface defaulted to black (unreadable on dark). Pick whichever of
        // near-black / near-white contrasts more with the actual background.
        val fg = if (bg.luminance() > 0.179f) Color(0xFF1B1B1F) else Color(0xFFF1F0F4)

        CompositionLocalProvider(LocalContentColor provides fg) {

        Box(Modifier.fillMaxSize().background(bg)) {
        Box(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxSize()) {
            if (ui.sidebar && !s.settings.sidebarRight) Sidebar(store, pool, ui, space, tab, Modifier.fillMaxHeight())
            Box(
                Modifier.weight(1f).fillMaxHeight().padding(6.dp)
                    .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
                    .onGloballyPositioned { ui.webDropBounds = it.boundsInRoot() }
            ) {
                if (splitTab != null && tab != null) {
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(ui.splitRatio.coerceIn(.25f, .75f)).fillMaxHeight()) {
                            SplitPaneHeader(tab, selected = true, onClick = { }, onExit = { ui.splitTabId = null })
                            WebPane(store, pool, space, tab, Modifier.weight(1f).fillMaxWidth())
                        }
                        Box(
                            Modifier.fillMaxHeight().width(12.dp)
                                .pointerHoverIcon(PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW))
                                .draggable(
                                    orientation = Orientation.Horizontal,
                                    state = rememberDraggableState { px ->
                                        val width = (ctx.resources.displayMetrics.widthPixels /
                                            ctx.resources.displayMetrics.density).coerceAtLeast(1f)
                                        ui.splitRatio = (ui.splitRatio + px / width).coerceIn(.25f, .75f)
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.width(2.dp).fillMaxHeight(.92f)
                                    .background(MaterialTheme.colorScheme.outlineVariant)
                            )
                        }
                        Column(Modifier.weight(1f - ui.splitRatio.coerceIn(.25f, .75f)).fillMaxHeight()) {
                            SplitPaneHeader(splitTab, selected = false, onClick = {
                                val previous = store.state.activeTab
                                ui.splitTabId = previous
                                store.selectTab(splitTab.id)
                            }, onExit = { ui.splitTabId = null })
                            WebPane(store, pool, space, splitTab, Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                } else {
                    WebPane(store, pool, space, tab, Modifier.fillMaxSize())
                }
                if (ui.draggedTabId != null) {
                    Surface(
                        Modifier.align(Alignment.Center),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .94f),
                        shape = RoundedCornerShape(14.dp), shadowElevation = 8.dp,
                    ) { Text("Drop here to split", Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.titleMedium) }
                }
                // A brief arrow after a two-finger swipe goes back or forward.
                LaunchedEffect(ui.hintTick) { if (ui.hint != 0) { delay(600); ui.hint = 0 } }
                if (ui.hint != 0) {
                    Surface(
                        modifier = Modifier.align(if (ui.hint < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(24.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shadowElevation = 6.dp,
                    ) {
                        Box(Modifier.padding(14.dp)) {
                            Sym(if (ui.hint < 0) R.drawable.ic_arrow_back else R.drawable.ic_arrow_forward, size = 28.dp)
                        }
                    }
                }
            }
            if (ui.sidebar && s.settings.sidebarRight) Sidebar(store, pool, ui, space, tab, Modifier.fillMaxHeight())
        }
        }
        if (!ui.sidebar) EdgePeek(store, pool, ui, space, tab, bg)
        }
        ui.bar?.let { CommandBar(store, pool, ui, it) }
        if (ui.newSpace) NewSpaceDialog(store, ui)
        if (ui.settingsOpen) SettingsSheet(store, pool, ui)
        if (ui.libraryOpen) LibrarySheet(store, ui)
        ui.webContextMenu?.let { WebPageContextDialog(store, pool, ui, it) }
        if (ui.findOpen) FindOnPageDialog(store, pool, ui)
        ExtensionPromptDialog(pool.extensions)
        BackHandler(enabled = tab != null) {
            if (pool.canGoBack()) pool.back() else activity.moveTaskToBack(true)
        }
        }
    }
}

/** Sidebar at the user-chosen width, with a drag handle on its right edge. */
@Composable
fun Sidebar(store: Store, pool: WebPool, ui: UiState, space: Space, active: Tab?, m: Modifier) {
    Box(m.width(ui.sidebarWidth.dp)) {
        SidebarContent(store, pool, ui, space, active, Modifier.fillMaxSize())
        val right = store.state.settings.sidebarRight
        ResizeHandle(store, ui, right, Modifier.align(if (right) Alignment.CenterStart else Alignment.CenterEnd))
    }
}

private const val MIN_SIDEBAR_DP = 180f
private const val MAX_SIDEBAR_DP = 520f

@Composable
private fun ResizeHandle(store: Store, ui: UiState, right: Boolean, m: Modifier) {
    val density = LocalDensity.current
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    Box(
        m.fillMaxHeight().width(10.dp)
            .hoverable(src)
            .pointerHoverIcon(PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW))
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { px ->
                    ui.sidebarWidth = (ui.sidebarWidth + (if (right) -px else px) / density.density).coerceIn(MIN_SIDEBAR_DP, MAX_SIDEBAR_DP)
                },
                // Keep the floating sidebar from sliding away if the pointer outruns it mid-drag.
                onDragStarted = { dragging = true; ui.holdPeek = true },
                onDragStopped = { dragging = false; ui.holdPeek = false; store.setSidebarWidth(ui.sidebarWidth) },
            ),
        contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Box(
            Modifier.fillMaxHeight().width(2.dp).background(
                if (hovered || dragging) MaterialTheme.colorScheme.primary.copy(alpha = .6f) else Color.Transparent
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarContent(store: Store, pool: WebPool, ui: UiState, space: Space, active: Tab?, m: Modifier) {
    Column(m.padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Nav(R.drawable.ic_arrow_back) { if (pool.canGoBack()) pool.back() }
            Nav(R.drawable.ic_arrow_forward) { if (pool.canGoForward()) pool.forward() }
            Nav(R.drawable.ic_refresh) { pool.reload() }
            Nav(R.drawable.ic_settings) { ui.settingsOpen = true }
            Spacer(Modifier.weight(1f))
            Nav(if (ui.sidebar) R.drawable.ic_left_panel_close else R.drawable.ic_view_sidebar) { ui.sidebar = !ui.sidebar }
        }
        val ctx = LocalContext.current
        val shownUrl = active?.url?.takeIf { it != START_URL }
        Surface(
            shape = RoundedCornerShape(10.dp), tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (active?.privateMode == true) "Incognito · " + host(active.url)
                    else if (active == null) "Search or enter URL" else host(active.url),
                    Modifier.weight(1f).clickable { ui.bar = shownUrl ?: "" }.padding(10.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (shownUrl != null && active?.privateMode != true) {
                    val marked = store.isBookmarked(space.profile, shownUrl)
                    Box(
                        Modifier.clip(CircleShape).clickable {
                            store.toggleBookmark(space.profile, shownUrl, active?.title ?: "")
                            Toast.makeText(ctx, if (marked) "Bookmark removed" else "Bookmarked", Toast.LENGTH_SHORT).show()
                        }.padding(6.dp),
                    ) { Sym(if (marked) R.drawable.ic_bookmark_added else R.drawable.ic_bookmark_add, size = 16.dp) }
                    Box(Modifier.padding(end = 4.dp).clip(CircleShape).clickable { copyLink(ctx, shownUrl) }.padding(6.dp)) { Sym(R.drawable.ic_content_copy, size = 16.dp) }
                }
            }
        }

        val splitPeer = space.tabs.firstOrNull { it.id == ui.splitTabId && it.id != active?.id }
        val splitMembers = setOfNotNull(active?.id.takeIf { splitPeer != null }, splitPeer?.id)
        val pinned = space.tabs.filter { it.kind == Kind.PINNED && it.id !in splitMembers }
        val favs = space.tabs.filter { it.kind == Kind.FAV && it.id !in splitMembers }
        val today = space.tabs.filter { it.kind == Kind.TODAY && it.id !in splitMembers }
        val line = LocalContentColor.current.copy(alpha = .15f)

        // Pinned tabs sit directly below the address bar and accept dragged tabs.
        Column(
            Modifier.fillMaxWidth().heightIn(min = 38.dp, max = 240.dp)
                .onGloballyPositioned { ui.pinDropBounds = it.boundsInRoot() }
                .background(
                    if (ui.draggedTabId != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .24f)
                    else Color.Transparent,
                    RoundedCornerShape(10.dp),
                )
                .verticalScroll(rememberScrollState())
                .padding(vertical = 3.dp),
        ) {
            if (pinned.isEmpty()) {
                Text(
                    if (ui.draggedTabId != null) "Drop here to pin" else "Pinned tabs",
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            } else pinned.forEach { TabItem(store, pool, ui, it, it.id == active?.id) }
        }

        if (favs.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 6.dp)) {
                favs.forEach { t ->
                    Box(
                        Modifier.padding(end = 6.dp).clip(RoundedCornerShape(10.dp))
                            .background(LocalContentColor.current.copy(alpha = if (t.id == active?.id) .22f else .10f))
                            .combinedClickable(onClick = { store.selectTab(t.id) }, onLongClick = { store.setKind(t.id, Kind.TODAY) })
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) { SiteIcon(t.home ?: t.url, 20.dp, host(t.home ?: t.url).take(1).uppercase()) }
                }
            }
        }

        if (splitPeer != null && active != null) {
            SplitGroupItem(active, splitPeer) { ui.splitTabId = null }
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = line)

        // Today tabs (scrolls)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SideButton("New Tab", R.drawable.ic_add) { store.openTab("about:blank", "New Tab"); ui.bar = "" }
            SideButton("Incognito") { store.openTab("about:blank", "Incognito", privateMode = true); ui.bar = "" }
            Spacer(Modifier.weight(1f))
            SideButton("Clear") { pool.clearToday() }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(today, key = { it.id }) { TabItem(store, pool, ui, it, it.id == active?.id) }
        }

        // Bottom bar: Library on the left, spaces centered, and New Space on the right.
        HorizontalDivider(color = line)
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clip(CircleShape).clickable { ui.libraryOpen = true }.padding(8.dp)) {
                Sym(R.drawable.ic_inventory_2, size = 20.dp)
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                store.state.spaces.forEach { sp ->
                    Text(
                        sp.emoji,
                        Modifier.clip(CircleShape)
                            .background(if (sp.id == space.id) Color(sp.color).copy(alpha = .35f) else Color.Transparent)
                            .clickable { store.selectSpace(sp.id) }.padding(8.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(CircleShape).background(LocalContentColor.current.copy(alpha = .12f))
                    .clickable { ui.newSpace = true }.padding(7.dp),
            ) { Sym(R.drawable.ic_add, size = 18.dp) }
        }
    }
}

/**
 * Auto-hide sidebar. While the docked sidebar is hidden, an invisible strip on the left edge
 * slides the sidebar in as an overlay when the mouse/touchpad pointer rests on it, and slides it
 * away again once the pointer leaves. The 📌 button docks it. Touch uses the ☰ button instead.
 */
private val EDGE_TRIGGER_WIDTH = 24.dp // width of the invisible hover zone on the left screen edge

@Composable
private fun BoxScope.EdgePeek(store: Store, pool: WebPool, ui: UiState, space: Space, tab: Tab?, frame: Color) {
    val stripSrc = remember { MutableInteractionSource() }
    val panelSrc = remember { MutableInteractionSource() }
    val onStrip by stripSrc.collectIsHoveredAsState()
    val onPanel by panelSrc.collectIsHoveredAsState()
    val right = store.state.settings.sidebarRight
    val calm = store.state.settings.reduceMotion
    val want = onStrip || onPanel || ui.holdPeek
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(want) {
        delay(if (want) 100L else 350L) // small delays avoid flicker when the pointer crosses edge <-> panel
        show = want
    }
    Box(
        Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().width(EDGE_TRIGGER_WIDTH)
            .hoverable(stripSrc)
            // Touch screens can't hover: tapping the edge docks the sidebar.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { ui.sidebar = true }
    )
    AnimatedVisibility(
        visible = show,
        modifier = Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight(),
        enter = if (calm) EnterTransition.None else slideInHorizontally { if (right) it else -it },
        exit = if (calm) ExitTransition.None else slideOutHorizontally { if (right) it else -it },
    ) {
        Surface(
            modifier = Modifier.fillMaxHeight().hoverable(panelSrc),
            shape = if (right) RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp) else RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
            color = frame, // Monet frame colour (text colour comes from the app-wide contrast pick)
            shadowElevation = 12.dp,
        ) {
            Sidebar(
                store, pool, ui, space, tab,
                Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical)),
            )
        }
    }
}

@Composable
private fun SideButton(label: String, icon: Int? = null, onClick: () -> Unit) =
    TextButton(onClick, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
        if (icon != null) {
            Sym(icon, size = 18.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(label)
    }

@Composable
private fun Nav(icon: Int, onClick: () -> Unit) =
    Box(Modifier.clip(CircleShape).clickable(onClick = onClick).padding(7.dp)) { Sym(icon, size = 18.dp) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabItem(store: Store, pool: WebPool, ui: UiState, t: Tab, selected: Boolean) {
    var menu by remember { mutableStateOf(false) }
    var editPinnedUrl by remember { mutableStateOf(false) }
    var pinnedUrlDraft by remember(t.home) { mutableStateOf(t.home.orEmpty()) }
    var rowBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    DisposableEffect(menu) {
        if (menu) ui.holdPeek = true
        onDispose { if (menu) ui.holdPeek = false }
    }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (selected) LocalContentColor.current.copy(alpha = .14f) else Color.Transparent)
                .pointerInput(t.id) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                menu = true
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                .pointerInput(t.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            ui.draggedTabId = t.id
                            ui.dragPosition = rowBounds.topLeft + offset
                        },
                        onDrag = { change, amount ->
                            ui.dragPosition += amount
                            change.consume()
                        },
                        onDragEnd = {
                            val target = ui.dragPosition
                            when {
                                ui.pinDropBounds?.contains(target) == true && t.kind != Kind.PINNED -> {
                                    store.setKind(t.id, Kind.PINNED)
                                }
                                ui.webDropBounds?.contains(target) == true && t.id != store.state.activeTab -> {
                                    ui.splitTabId = t.id
                                }
                            }
                            ui.draggedTabId = null
                        },
                        onDragCancel = { ui.draggedTabId = null },
                    )
                }
                .combinedClickable(onClick = { store.selectTab(t.id) }, onLongClick = { menu = true })
                .onGloballyPositioned { rowBounds = it.boundsInRoot() }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.clip(CircleShape).clickable {
                    if (t.kind == Kind.PINNED && t.home != null && t.url != t.home) {
                        store.selectTab(t.id)
                        store.resetPinned(t.id)
                        pool.drop(t.id)
                    } else {
                        store.selectTab(t.id)
                    }
                },
            ) {
                SiteIcon(if (t.kind == Kind.PINNED) t.home ?: t.url else t.url, 16.dp,
                    if (t.url == START_URL) "🏠" else host(if (t.kind == Kind.PINNED) t.home ?: t.url else t.url).take(1).uppercase())
            }
            Spacer(Modifier.width(8.dp))
            if (t.kind == Kind.PINNED && t.home != null && t.url != t.home) Text("/ ")
            Text(t.title.ifBlank { host(t.url) }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(start = 4.dp).clip(CircleShape).clickable { pool.close(t.id) }.padding(4.dp)) {
                Sym(R.drawable.ic_close, size = 14.dp)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (t.kind == Kind.PINNED && t.home != null && t.url != t.home) {
                DropdownMenuItem(text = { Text("Reset to pinned page") }, onClick = {
                    store.resetPinned(t.id)
                    pool.drop(t.id)
                    menu = false
                })
            }
            if (t.kind == Kind.PINNED) {
                DropdownMenuItem(text = { Text("Edit pinned URL") }, onClick = {
                    pinnedUrlDraft = t.home ?: t.url
                    editPinnedUrl = true
                    menu = false
                })
            }
            DropdownMenuItem(
                text = { Text("Open in split view") },
                enabled = t.id != store.state.activeTab,
                onClick = {
                    ui.splitTabId = t.id
                    menu = false
                },
            )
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
    if (editPinnedUrl) {
        AlertDialog(
            onDismissRequest = { editPinnedUrl = false },
            title = { Text("Edit pinned URL") },
            text = {
                OutlinedTextField(
                    value = pinnedUrlDraft,
                    onValueChange = { pinnedUrlDraft = it },
                    singleLine = true,
                    label = { Text("URL") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = normalize(pinnedUrlDraft)
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        store.setPinnedUrl(t.id, url)
                        pool.drop(t.id)
                        editPinnedUrl = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editPinnedUrl = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SplitGroupItem(first: Tab, second: Tab, onUngroup: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .48f))
                .combinedClickable(onClick = { }, onLongClick = { menu = true })
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row {
                SiteIcon(first.url, 18.dp, host(first.url).take(1).uppercase())
                Spacer(Modifier.width(3.dp))
                SiteIcon(second.url, 18.dp, host(second.url).take(1).uppercase())
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("Split view", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    first.title.ifBlank { host(first.url) } + " · " + second.title.ifBlank { host(second.url) },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Sym(R.drawable.ic_multitask, size = 17.dp)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Ungroup split") }, onClick = { onUngroup(); menu = false })
        }
    }
}

@Composable
private fun WebPageContextDialog(
    store: Store,
    pool: WebPool,
    ui: UiState,
    context: WebContextMenu,
) {
    val ctx = LocalContext.current
    fun close() { ui.webContextMenu = null }
    fun copy(value: String?) {
        if (!value.isNullOrBlank()) copyLink(ctx, value)
        close()
    }
    val linkUri = context.linkUri.orEmpty()
    val imageUri = context.imageUri.orEmpty()
    val pageUrl = store.tabUrl(context.tabId)
    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(context.x.coerceAtLeast(8), context.y.coerceAtLeast(8)),
        onDismissRequest = { close() },
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            modifier = Modifier.width(236.dp).heightIn(max = 520.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 5.dp,
            shadowElevation = 10.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                @Composable
                fun Item(label: String, icon: Int, action: () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().height(40.dp)
                            .clickable { action(); close() }
                            .padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Sym(icon, size = 18.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    }
                }
                if (!linkUri.isNullOrBlank()) {
                    Item("Open link", R.drawable.ic_add) { pool.loadInTab(context.tabId, linkUri) }
                    Item("Open in new tab", R.drawable.ic_add) { store.openTab(linkUri) }
                    Item("Copy link", R.drawable.ic_content_copy) { copyLink(ctx, linkUri) }
                    Item("Download link", R.drawable.ic_refresh) { Downloads.startUrl(ctx, linkUri) }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                if (!imageUri.isNullOrBlank()) {
                    Item("Open image", R.drawable.ic_inventory_2) { pool.loadInTab(context.tabId, imageUri) }
                    Item("Download image", R.drawable.ic_download) { Downloads.startUrl(ctx, imageUri) }
                    Item("Copy image address", R.drawable.ic_content_copy) { copyLink(ctx, imageUri) }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                if (!pageUrl.isNullOrBlank()) {
                    Item("Copy page link", R.drawable.ic_content_copy) { copyLink(ctx, pageUrl) }
                    Item("View page source", R.drawable.ic_settings) { store.openTab("view-source:$pageUrl") }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                Item("Find on this site", R.drawable.ic_content_copy) { ui.findOpen = true }
                Item("Inspect element", R.drawable.ic_info) {
                    Toast.makeText(ctx, "DOM Inspector is not exposed by GeckoView.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

@Composable
private fun FindOnPageDialog(store: Store, pool: WebPool, ui: UiState) {
    var query by remember { mutableStateOf("") }
    val tabId = store.state.activeTab ?: return
    AlertDialog(
        onDismissRequest = {
            pool.clearFindInTab(tabId)
            ui.findOpen = false
        },
        title = { Text("Find on this site") },
        text = {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    if (it.isNotEmpty()) pool.findInTab(tabId, it)
                    else pool.clearFindInTab(tabId)
                },
                singleLine = true,
                label = { Text("Find in page") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { pool.findInTab(tabId, query) }),
            )
        },
        confirmButton = {
            Row {
                TextButton(onClick = { pool.findInTab(tabId, query, false) }, enabled = query.isNotEmpty()) {
                    Text("Previous")
                }
                TextButton(onClick = { pool.findInTab(tabId, query, true) }, enabled = query.isNotEmpty()) {
                    Text("Next")
                }
                TextButton(onClick = {
                    pool.clearFindInTab(tabId)
                    ui.findOpen = false
                }) { Text("Done") }
            }
        },
    )
}

@Composable
private fun WebPane(store: Store, pool: WebPool, space: Space, tab: Tab?, modifier: Modifier) {
    if (tab != null && tab.url != START_URL) {
        AndroidView(
            factory = {
                GeckoView(it).apply {
                    // GeckoView forwards native DragEvents to Gecko. Request temporary URI
                    // access on DROP, then let GeckoView's own onDragEvent process the payload.
                    setOnDragListener { _, event ->
                        if (event.action == DragEvent.ACTION_DROP) {
                            pool.retainDragPermissions(event)
                        }
                        false
                    }
                    setOnContextClickListener {
                        pool.showPageContext(tab.id)
                        true
                    }
                }
            },
            modifier = modifier,
            update = { pool.show(tab, space.profile, it) },
            onRelease = { gv -> pool.detach(gv) },
        )
    } else {
        Box(modifier) { StartPage(store, space, tab) }
    }
}

@Composable
private fun SplitPaneHeader(
    tab: Tab,
    selected: Boolean,
    onClick: () -> Unit,
    onExit: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(36.dp).background(
            if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
        ).padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(tab.url, 16.dp, host(tab.url).take(1).uppercase())
            Spacer(Modifier.width(7.dp))
            Text(tab.title.ifBlank { host(tab.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium)
        }
        Box(Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onExit),
            contentAlignment = Alignment.Center) {
            Sym(R.drawable.ic_close, size = 16.dp)
        }
    }
}

@Composable
private fun SplitTabDialog(store: Store, ui: UiState, space: Space, active: Tab?) {
    val choices = space.tabs.filter { it.id != active?.id }
    AlertDialog(
        onDismissRequest = { ui.splitPicker = false },
        title = { Text(if (ui.splitTabId == null) "Split tab" else "Change split tab") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                choices.forEach { candidate ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { ui.splitTabId = candidate.id; ui.splitPicker = false }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteIcon(candidate.url, 20.dp, host(candidate.url).take(1).uppercase())
                        Spacer(Modifier.width(10.dp))
                        Text(candidate.title.ifBlank { host(candidate.url) }, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                if (choices.isEmpty()) Text("Open another tab first.")
            }
        },
        confirmButton = {
            TextButton(onClick = { ui.splitTabId = null; ui.splitPicker = false }) { Text("Close split") }
        },
        dismissButton = { TextButton(onClick = { ui.splitPicker = false }) { Text("Cancel") } },
    )
}

@Composable
fun CommandBar(store: Store, pool: WebPool, ui: UiState, initial: String) {
    var q by remember(initial) { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val editing = initial.isNotBlank() // Ctrl+L edits the current tab; Ctrl+T opens a new one

    fun go(text: String) {
        if (text.isBlank()) return
        val url = normalize(text, store.state.settings.searchEngine)
        val cur = store.tab
        when {
            cur != null && (cur.url == START_URL || cur.url == "about:blank") -> { if (cur.url == "about:blank") pool.load(url) else store.relocated(cur.id, url) }
            editing && pool.load(url) -> {}
            else -> store.openTab(url)
        }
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

/** The site's icon, or a letter tile until it loads (or if the site has none). */
@Composable
internal fun SiteIcon(url: String, size: Dp, fallback: String) {
    val isWeb = url != START_URL
    var bmp by remember(url) { mutableStateOf(if (isWeb) Favicons.peek(url) else null) }
    LaunchedEffect(host(url)) { if (isWeb && bmp == null) bmp = Favicons.load(url) }
    val shape = RoundedCornerShape(4.dp)
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), null, Modifier.size(size).clip(shape))
    } else {
        Box(
            Modifier.size(size).clip(shape).background(LocalContentColor.current.copy(alpha = .15f)),
            contentAlignment = Alignment.Center,
        ) {
            if (!isWeb) Sym(R.drawable.ic_home, size = size * .75f) else Text(fallback, fontSize = (size.value * .6f).sp)
        }
    }
}

private fun copyLink(ctx: Context, url: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText("Link", url))
    Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
}

/** New-tab page (also the empty state): search box, this Space's pinned/favorite sites, recently closed tabs. */
@Composable
private fun StartPage(store: Store, space: Space, tab: Tab?) {
    val engine = store.state.settings.searchEngine
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun go(text: String) {
        if (text.isBlank()) return
        val url = normalize(text, engine)
        if (tab != null && (tab.url == START_URL || tab.url == "about:blank")) { if (tab.url == "about:blank") store.relocated(tab.id, url) else store.relocated(tab.id, url) } else store.openTab(url)
    }

    val sites = space.tabs.filter { it.kind != Kind.TODAY && it.url != START_URL }
    val recent = store.state.archive.filter { it.url != START_URL }.take(6)

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            Text(space.emoji, style = MaterialTheme.typography.displayMedium)
            Text("AARC", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.headlineMedium)
            Text(space.name, color = LocalContentColor.current.copy(alpha = .65f))
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                modifier = Modifier.padding(top = 24.dp).widthIn(max = 560.dp).fillMaxWidth().focusRequester(focus),
                shape = RoundedCornerShape(28.dp),
                placeholder = { Text("Search ${engine.label} or enter a URL") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                keyboardActions = KeyboardActions(onGo = { go(q) }),
            )
            if (sites.isNotEmpty()) {
                StartSection("Pinned and favorites") {
                    sites.forEach { t ->
                        StartTile(t.home ?: t.url, t.title.ifBlank { host(t.url) }) { store.selectTab(t.id) }
                    }
                }
            }
            if (recent.isNotEmpty()) {
                StartSection("Recently closed") {
                    recent.forEach { t ->
                        StartTile(t.url, t.title.ifBlank { host(t.url) }) { go(t.url) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StartSection(title: String, tiles: @Composable RowScope.() -> Unit) {
    Text(
        title, Modifier.padding(top = 28.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current.copy(alpha = .65f),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) { tiles() }
}

@Composable
private fun StartTile(url: String, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(88.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { SiteIcon(url, 32.dp, host(url).take(1).uppercase()) }
        Text(label, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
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
