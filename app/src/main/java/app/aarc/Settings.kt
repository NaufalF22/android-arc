package app.aarc

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// Two-pane settings sheet modelled on YARC's: section list on the left, grouped rows on the right.

private enum class Section(val label: String, val icon: Int) {
    GENERAL("General", R.drawable.ic_tune),
    SPACES("Spaces & Profiles", R.drawable.ic_grid_view),
    EXTENSIONS("Extensions", R.drawable.ic_extension),
    SHORTCUTS("Keyboard Shortcuts", R.drawable.ic_keyboard),
    ABOUT("About", R.drawable.ic_info),
}

private val ARCHIVE_OPTIONS = listOf(
    0 to "Never", 12 to "After 12 hours", 24 to "After 24 hours", 168 to "After 7 days", 720 to "After 30 days",
)
private val THEME_OPTIONS = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")

private val SHORTCUTS = listOf(
    "Ctrl+T" to "New tab / command bar",
    "Ctrl+L" to "Edit this tab's address",
    "Ctrl+W" to "Close tab",
    "Ctrl+D" to "Pin or unpin tab",
    "Ctrl+S" to "Hide or show the sidebar",
    "Ctrl+R" to "Reload",
    "Alt+1 - 9" to "Go to Space 1 - 9",
    "Ctrl+," to "Settings",
    "Ctrl+H" to "History and downloads",
)

/** True when the window is narrow (phone / split screen): the sheet goes near full screen with a tab strip. */
private val LocalCompact = compositionLocalOf { false }

@Composable
fun SettingsSheet(store: Store, pool: WebPool, ui: UiState) {
    var section by remember { mutableStateOf(Section.GENERAL) }
    Dialog(onDismissRequest = { ui.settingsOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Tapping outside the sheet closes it.
        BoxWithConstraints(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { ui.settingsOpen = false },
            contentAlignment = Alignment.Center,
        ) {
            // Dynamic size: follows the window, so it adapts when you resize or split the window.
            val compact = maxWidth < 560.dp
            val w = if (compact) maxWidth * .96f else (maxWidth * .7f).coerceIn(520.dp, 980.dp)
            val h = (if (compact) maxHeight * .92f else (maxHeight * .75f).coerceIn(360.dp, 760.dp)).coerceAtMost(maxHeight * .96f)
            Surface(
                modifier = Modifier.size(w, h).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer, // Monet
            ) {
                CompositionLocalProvider(LocalCompact provides compact) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        if (compact) {
                            Column(Modifier.fillMaxSize()) {
                                SectionNav(section, true) { section = it }
                                SectionPane(section, store, pool, ui, Modifier.weight(1f))
                            }
                        } else {
                            Row(Modifier.fillMaxSize()) {
                                SectionNav(section, false) { section = it }
                                SectionPane(section, store, pool, ui, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionNav(current: Section, compact: Boolean, onSelect: (Section) -> Unit) {
    if (compact) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .background(LocalContentColor.current.copy(alpha = .06f)).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Section.values().forEach { sec ->
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp))
                        .background(if (sec == current) LocalContentColor.current.copy(alpha = .18f) else Color.Transparent)
                        .clickable { onSelect(sec) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Sym(sec.icon, size = 18.dp)
                    Text(sec.label)
                }
            }
        }
    } else {
        Column(Modifier.width(168.dp).fillMaxHeight().background(LocalContentColor.current.copy(alpha = .06f)).padding(8.dp)) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Sym(R.drawable.ic_settings, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Settings", style = MaterialTheme.typography.titleSmall)
            }
            Section.values().forEach { sec ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (sec == current) LocalContentColor.current.copy(alpha = .14f) else Color.Transparent)
                        .clickable { onSelect(sec) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Sym(sec.icon, size = 20.dp)
                    Text(sec.label)
                }
            }
        }
    }
}

@Composable
private fun SectionPane(section: Section, store: Store, pool: WebPool, ui: UiState, modifier: Modifier) {
    Column(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(section.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(
                { ui.settingsOpen = false },
                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
            ) { Sym(R.drawable.ic_close, size = 18.dp) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            when (section) {
                Section.GENERAL -> General(store, ui)
                Section.SPACES -> Spaces(store, pool)
                Section.EXTENSIONS -> ExtensionsPane(pool)
                Section.SHORTCUTS -> Shortcuts()
                Section.ABOUT -> About(store)
            }
        }
    }
}

@Composable
private fun General(store: Store, ui: UiState) {
    val st = store.state.settings
    Group("Browsing") {
        SettingRow("Search engine", "Used for searches typed in the command bar.") {
            Select(st.searchEngine, SearchEngine.values().map { it to it.label }) { e -> store.setSettings { it.copy(searchEngine = e) } }
        }
        SettingRow("Archive unpinned tabs", "Tabs in Today that you haven't used for a while move to the Archive.") {
            Select(st.archiveAfterHours, ARCHIVE_OPTIONS) { h ->
                store.setSettings { it.copy(archiveAfterHours = h) }
                store.sweep()
            }
        }
    }
    Group("Appearance") {
        SettingRow("Theme") {
            Segmented(st.theme, THEME_OPTIONS) { t -> store.setSettings { it.copy(theme = t) } }
        }
        SettingRow("Colors", "Where the Monet colors come from. If they don't follow your wallpaper, try another source.") {
            Select(
                st.colorSource,
                listOf(ColorSource.WALLPAPER to "Wallpaper", ColorSource.SYSTEM to "System dynamic", ColorSource.SPACE to "Space color"),
            ) { c -> store.setSettings { it.copy(colorSource = c) } }
        }
        SettingRow("Sidebar width") {
            Slider(
                ui.sidebarWidth, { ui.sidebarWidth = it }, (if (LocalCompact.current) Modifier.fillMaxWidth() else Modifier.width(240.dp)),
                valueRange = 180f..520f,
                onValueChangeFinished = { store.setSidebarWidth(ui.sidebarWidth) },
            )
        }
        ToggleRow("Sidebar on the right", "Put the sidebar on the other side of the window.", st.sidebarRight) { on ->
            store.setSettings { it.copy(sidebarRight = on) }
        }
        ToggleRow("Reduce motion", "The floating sidebar appears without sliding.", st.reduceMotion) { on ->
            store.setSettings { it.copy(reduceMotion = on) }
        }
    }
    Group("Gestures") {
        ToggleRow("Two-finger swipe for back and forward", "Touchpad or touch screen: swipe right to go back, left to go forward.", st.swipeNav) { on ->
            store.setSettings { it.copy(swipeNav = on) }
        }
        SettingRow("Swipe distance", "How far to swipe before it counts.") {
            Select(
                st.swipeDistance,
                listOf(SwipeDistance.SHORT to "Short", SwipeDistance.MEDIUM to "Medium", SwipeDistance.LONG to "Long"),
            ) { d -> store.setSettings { it.copy(swipeDistance = d) } }
        }
        ToggleRow("Reverse touchpad direction", "Turn on if swiping the wrong way goes back. It depends on your natural-scrolling setting.", st.swipeReverse) { on ->
            store.setSettings { it.copy(swipeReverse = on) }
        }
    }
}

@Composable
private fun Spaces(store: Store, pool: WebPool) {
    val spaces = store.state.spaces
    var pending by remember { mutableStateOf<Space?>(null) }
    Group("Spaces") {
        spaces.forEach { sp ->
            val shared = spaces.filter { it.profile == sp.profile && it.id != sp.id }.joinToString { it.name }
            SettingRow(
                "${sp.emoji}  ${sp.name}",
                if (shared.isEmpty()) "Own profile: separate logins, cookies and site data." else "Shares logins and site data with $shared.",
            ) {
                OutlinedTextField(sp.emoji, { store.editSpace(sp.id, emoji = it) }, Modifier.width(72.dp), singleLine = true)
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(sp.name, { store.editSpace(sp.id, name = it) }, (if (LocalCompact.current) Modifier.weight(1f) else Modifier.width(160.dp)), singleLine = true)
                TextButton({ pending = sp }, enabled = spaces.size > 1) { Text("Delete") }
            }
        }
    }
    Text(
        "Create Spaces with the + button at the bottom right of the sidebar. Spaces can share a profile when you create them.",
        Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall,
        color = LocalContentColor.current.copy(alpha = .65f),
    )
    pending?.let { sp ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete “${sp.name}”?") },
            text = { Text("Its tabs are closed. If no other Space shares its profile, its logins and site data are erased too.") },
            confirmButton = { TextButton({ pool.deleteSpace(sp.id); pending = null }) { Text("Delete") } },
            dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
        )
    }
}

private val RECOMMENDED = listOf(
    "uBlock Origin" to "ublock-origin",
    "Dark Reader" to "darkreader",
    "Bitwarden" to "bitwarden-password-manager",
)

@Composable
private fun ExtensionsPane(pool: WebPool) {
    val ext = pool.extensions
    val ctx = LocalContext.current
    var link by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ext.installFile(ctx, uri)
    }
    LaunchedEffect(Unit) { ext.refresh() }
    val outline = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current)
    val tight = PaddingValues(horizontal = 12.dp, vertical = 4.dp)

    Group("Installed") {
        if (ext.installed.isEmpty()) {
            Text("No extensions installed.", Modifier.padding(12.dp), color = LocalContentColor.current.copy(alpha = .65f))
        }
        ext.installed.forEach { e ->
            val md = e.metaData
            val sub = listOfNotNull(md?.version?.let { "Version $it" }, md?.description?.takeIf { it.isNotBlank() }).joinToString(" · ")
            SettingRow(md?.name ?: e.id, sub.ifBlank { null }) {
                Switch(checked = md?.enabled == true, onCheckedChange = { ext.setEnabled(e, it) })
                TextButton({ ext.remove(e) }) { Text("Remove") }
            }
        }
    }
    Group("Add an extension") {
        SettingRow("Recommended", "Downloaded from addons.mozilla.org.") {
            RECOMMENDED.forEach { (label, slug) ->
                OutlinedButton({ ext.installAmo(slug) }, enabled = !ext.busy, contentPadding = tight, colors = outline) { Text(label) }
                Spacer(Modifier.width(6.dp))
            }
        }
        SettingRow("From a link", "An addons.mozilla.org page or a direct .xpi link.") {
            OutlinedTextField(
                link, { link = it },
                if (LocalCompact.current) Modifier.weight(1f) else Modifier.width(200.dp),
                singleLine = true, placeholder = { Text("https://…") },
            )
            TextButton({ ext.installFromText(link); link = "" }, enabled = link.isNotBlank() && !ext.busy) { Text("Add") }
        }
        SettingRow("From a file", "A signed .xpi file on this device.") {
            OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !ext.busy, contentPadding = tight, colors = outline) { Text("Choose file…") }
        }
    }
    if (ext.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
    ext.message?.let { Text(it, Modifier.padding(top = 12.dp)) }
    Text(
        "Extensions apply to every Space. Toolbar buttons and popups aren't supported yet, so extensions that work in the background (ad blockers, dark mode, page tweaks) are the best fit. Only extensions signed by Mozilla can be installed.",
        Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f),
    )
}

@Composable
private fun Shortcuts() {
    Group("Keyboard shortcuts") {
        SHORTCUTS.forEach { (keys, what) ->
            SettingRow(what) {
                Text(
                    keys,
                    Modifier.clip(RoundedCornerShape(6.dp)).background(LocalContentColor.current.copy(alpha = .10f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun About(store: Store) {
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("AARC", style = MaterialTheme.typography.headlineMedium)
        Text(
            if (version != null) "Version $version" else "Development build",
            color = LocalContentColor.current.copy(alpha = .65f),
        )
        Text("An Arc-style browser for Android, inspired by YARC. Not affiliated with The Browser Company.", Modifier.padding(top = 16.dp))
        Text(
            "AARC has no analytics or tracking. Your tabs, Spaces and settings stay on this device. On its own it only fetches the icons of pages you open and, if you leave it on, checks GitHub for new versions.",
            Modifier.padding(top = 8.dp),
        )
    }
    UpdatesGroup(store)
}

@Composable
private fun UpdatesGroup(store: Store) {
    val ctx = LocalContext.current
    val st = store.state.settings
    val outline = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current)
    val tight = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
    Group("Updates") {
        SettingRow("Channel", "Stable: tested releases. Beta: early releases too. Nightly: every change on main.") {
            Select(
                st.updateChannel,
                listOf(UpdateChannel.STABLE to "Stable", UpdateChannel.BETA to "Beta", UpdateChannel.NIGHTLY to "Nightly"),
            ) { c ->
                store.setSettings { it.copy(updateChannel = c) }
                Updater.reset()
            }
        }
        ToggleRow("Check automatically", "Looks for a new version on GitHub when AARC starts.", st.autoCheckUpdates) { on ->
            store.setSettings { it.copy(autoCheckUpdates = on) }
        }
        SettingRow("Version ${Updater.installedName(ctx)}", Updater.status ?: "Not checked yet.") {
            if (Updater.busy) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                OutlinedButton({ Updater.check(ctx, st.updateChannel) }, contentPadding = tight, colors = outline) { Text("Check") }
                Updater.available?.let { found ->
                    Spacer(Modifier.width(6.dp))
                    Button({ Updater.downloadAndInstall(ctx, found) }, contentPadding = tight) { Text("Install ${found.name}") }
                }
            }
        }
    }
    Updater.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) }
    Updater.available?.takeIf { it.notes.isNotBlank() }?.let { found ->
        Text(
            "What's new in ${found.name}:\n" + found.notes.trim().take(600),
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = .75f),
        )
    }
}

// ---- building blocks ----

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current.copy(alpha = .75f))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(LocalContentColor.current.copy(alpha = .07f)),
            content = content,
        )
    }
}

@Composable
private fun SettingRow(title: String, hint: String? = null, control: @Composable RowScope.() -> Unit) {
    val titleBlock: @Composable ColumnScope.() -> Unit = {
        Text(title)
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f))
        }
    }
    if (LocalCompact.current) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            titleBlock()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) { control() }
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) { titleBlock() }
            control()
        }
    }
}

@Composable
private fun ToggleRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, hint) { Switch(checked = checked, onCheckedChange = onChange) }

@Composable
private fun <T> Select(value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            { open = true },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current),
        ) {
            Text(options.firstOrNull { it.first == value }?.second ?: "")
            Sym(R.drawable.ic_expand_more, Modifier.padding(start = 2.dp), size = 18.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { onChange(v); open = false })
            }
        }
    }
}

@Composable
private fun <T> Segmented(value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(LocalContentColor.current.copy(alpha = .08f))) {
        options.forEach { (v, label) ->
            Text(
                label,
                Modifier.background(if (v == value) LocalContentColor.current.copy(alpha = .18f) else Color.Transparent)
                    .clickable { onChange(v) }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
