package app.aarc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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

private enum class Section(val label: String) {
    GENERAL("General"), SPACES("Spaces & Profiles"), SHORTCUTS("Keyboard Shortcuts"), ABOUT("About")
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
)

@Composable
fun SettingsSheet(store: Store, pool: WebPool, ui: UiState) {
    var section by remember { mutableStateOf(Section.GENERAL) }
    Dialog(onDismissRequest = { ui.settingsOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.88f).fillMaxHeight(.86f), shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.width(210.dp).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f)).padding(8.dp)
                ) {
                    Text("Settings", Modifier.padding(10.dp), style = MaterialTheme.typography.titleMedium)
                    Section.values().forEach { sec ->
                        Text(
                            sec.label,
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (sec == section) LocalContentColor.current.copy(alpha = .12f) else Color.Transparent)
                                .clickable { section = sec }.padding(10.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(section.label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton({ ui.settingsOpen = false }) { Text("✕") }
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                        when (section) {
                            Section.GENERAL -> General(store, ui)
                            Section.SPACES -> Spaces(store, pool)
                            Section.SHORTCUTS -> Shortcuts()
                            Section.ABOUT -> About()
                        }
                    }
                }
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
        SettingRow("Sidebar width") {
            Slider(
                ui.sidebarWidth, { ui.sidebarWidth = it }, Modifier.width(240.dp),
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
                OutlinedTextField(sp.name, { store.editSpace(sp.id, name = it) }, Modifier.width(160.dp), singleLine = true)
                TextButton({ pending = sp }, enabled = spaces.size > 1) { Text("Delete") }
            }
        }
    }
    Text(
        "Create Spaces with ＋ in the sidebar. Spaces can share a profile when you create them.",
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
private fun About() {
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("AARC", style = MaterialTheme.typography.headlineMedium)
        Text(
            if (version != null) "Version $version" else "Development build",
            color = LocalContentColor.current.copy(alpha = .65f),
        )
        Text("An Arc-style browser for Android, inspired by YARC. Not affiliated with The Browser Company.", Modifier.padding(top = 16.dp))
        Text("AARC collects nothing. Your tabs, Spaces and settings stay on this device.", Modifier.padding(top = 8.dp))
    }
}

// ---- building blocks ----

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = 16.dp)) {
        Text(title, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f)),
            content = content,
        )
    }
}

@Composable
private fun SettingRow(title: String, hint: String? = null, control: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f))
            }
        }
        control()
    }
}

@Composable
private fun ToggleRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, hint) { Switch(checked = checked, onCheckedChange = onChange) }

@Composable
private fun <T> Select(value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text((options.firstOrNull { it.first == value }?.second ?: "") + "  ▾") }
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
                Modifier.background(if (v == value) MaterialTheme.colorScheme.primary.copy(alpha = .3f) else Color.Transparent)
                    .clickable { onChange(v) }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
