package app.aarc

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

private enum class LibTab(val label: String) { HISTORY("History"), BOOKMARKS("Bookmarks"), DOWNLOADS("Downloads") }

/** History (per Space profile) and downloads, opened from the bucket button next to the Spaces. */
@Composable
fun LibrarySheet(store: Store, ui: UiState) {
    var tab by remember { mutableStateOf(LibTab.HISTORY) }
    Dialog(onDismissRequest = { ui.libraryOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { ui.libraryOpen = false },
            contentAlignment = Alignment.Center,
        ) {
            val w = (maxWidth * .94f).coerceAtMost(620.dp)
            val h = (maxHeight * .88f).coerceAtMost(640.dp)
            Surface(
                modifier = Modifier.size(w, h).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer, // Monet
            ) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                            LibTab.values().forEach { t ->
                                Text(
                                    t.label,
                                    Modifier.padding(end = 6.dp).clip(RoundedCornerShape(16.dp))
                                        .background(if (t == tab) LocalContentColor.current.copy(alpha = .18f) else Color.Transparent)
                                        .clickable { tab = t }.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                            }
                            TextButton({ ui.libraryOpen = false }, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) { Sym(R.drawable.ic_close, size = 18.dp) }
                        }
                        when (tab) {
                            LibTab.HISTORY -> HistoryTab(store, ui)
                            LibTab.BOOKMARKS -> BookmarksTab(store, ui)
                            LibTab.DOWNLOADS -> DownloadsTab(store)
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

@Composable
private fun HistoryTab(store: Store, ui: UiState) {
    val space = store.space
    var q by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val items = store.state.history
        .filter { it.profile == space.profile && (q.isBlank() || (it.title + " " + it.url).contains(q, ignoreCase = true)) }
        .take(500)
    val zone = remember { ZoneId.systemDefault() }
    val days = items.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                q, { q = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Search history in “${space.name}”") },
            )
            TextButton(
                { confirm = true },
                enabled = store.state.history.any { it.profile == space.profile },
                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
            ) { Text("Clear") }
        }
        if (items.isEmpty()) {
            Text("Nothing here yet.", Modifier.padding(16.dp), color = LocalContentColor.current.copy(alpha = .65f))
        }
        LazyColumn(Modifier.weight(1f)) {
            days.forEach { (day, list) ->
                item(key = "day-$day") {
                    Text(
                        dayLabel(day), Modifier.padding(top = 12.dp, bottom = 4.dp, start = 4.dp),
                        style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current.copy(alpha = .7f),
                    )
                }
                items(list, key = { it.id }) { h ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { store.openTab(h.url); ui.libraryOpen = false }.padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteIcon(h.url, 18.dp, host(h.url).take(1).uppercase())
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(h.title.ifBlank { host(h.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                host(h.url), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f),
                            )
                        }
                        Text(timeFmt.format(Date(h.time)), style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f))
                        Box(Modifier.clip(CircleShape).clickable { store.deleteHistory(h.id) }.padding(6.dp)) { Sym(R.drawable.ic_close, size = 16.dp) }
                    }
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear history?") },
            text = { Text("This removes the history of “${space.name}”. Other Spaces with their own profile keep theirs.") },
            confirmButton = { TextButton({ store.clearHistory(space.profile); confirm = false }) { Text("Clear") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BookmarksTab(store: Store, ui: UiState) {
    val space = store.space
    var q by remember { mutableStateOf("") }
    val items = store.state.bookmarks.filter {
        it.profile == space.profile && (q.isBlank() || (it.title + " " + it.url).contains(q, ignoreCase = true))
    }
    val current = store.tab?.takeIf { it.url != START_URL }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                q, { q = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Search bookmarks in “${space.name}”") },
            )
            if (current != null) {
                val marked = store.isBookmarked(space.profile, current.url)
                TextButton(
                    { store.toggleBookmark(space.profile, current.url, current.title) },
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                ) {
                    Sym(if (marked) R.drawable.ic_bookmark_added else R.drawable.ic_bookmark_add, size = 18.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(if (marked) "Saved" else "Add page")
                }
            }
        }
        if (items.isEmpty()) {
            Text(
                "No bookmarks yet. Use the bookmark button next to the address, or “Add page” here.",
                Modifier.padding(16.dp), color = LocalContentColor.current.copy(alpha = .65f),
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            items(items, key = { it.id }) { b ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable { store.openTab(b.url); ui.libraryOpen = false }.padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteIcon(b.url, 18.dp, host(b.url).take(1).uppercase())
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(b.title.ifBlank { host(b.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            host(b.url), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f),
                        )
                    }
                    Box(Modifier.clip(CircleShape).clickable { store.deleteBookmark(b.id) }.padding(6.dp)) { Sym(R.drawable.ic_close, size = 16.dp) }
                }
            }
        }
    }
}

@Composable
private fun DownloadsTab(store: Store) {
    val ctx = LocalContext.current
    val list = store.state.downloads
    val timeFmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Saved to your Downloads folder.", Modifier.weight(1f).padding(start = 4.dp), color = LocalContentColor.current.copy(alpha = .65f))
            TextButton(
                { store.clearFinishedDownloads() },
                enabled = list.any { it.state != DlState.RUNNING },
                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
            ) { Text("Clear list") }
        }
        if (list.isEmpty()) {
            Text("No downloads yet.", Modifier.padding(16.dp), color = LocalContentColor.current.copy(alpha = .65f))
        }
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it.id }) { d ->
                val got = Downloads.progress[d.id] ?: d.bytes
                val sub = when (d.state) {
                    DlState.RUNNING ->
                        if (d.total > 0) "${Formatter.formatShortFileSize(ctx, got)} of ${Formatter.formatShortFileSize(ctx, d.total)}"
                        else Formatter.formatShortFileSize(ctx, got)
                    DlState.DONE -> Formatter.formatShortFileSize(ctx, d.bytes) + " · " + timeFmt.format(Date(d.time))
                    DlState.FAILED -> "Failed"
                    DlState.CANCELED -> "Canceled"
                }
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Sym(R.drawable.ic_description, Modifier.padding(end = 10.dp), size = 22.dp)
                        Column(Modifier.weight(1f)) {
                            Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .65f))
                        }
                        val link = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)
                        when (d.state) {
                            DlState.RUNNING -> TextButton({ Downloads.cancel(d.id) }, colors = link) { Text("Cancel") }
                            DlState.DONE -> {
                                TextButton({ Downloads.open(ctx, d) }, colors = link) { Text("Open") }
                                TextButton({ store.removeDownload(d.id) }, colors = link) { Sym(R.drawable.ic_close, size = 16.dp) }
                            }
                            else -> TextButton({ store.removeDownload(d.id) }, colors = link) { Sym(R.drawable.ic_close, size = 16.dp) }
                        }
                    }
                    if (d.state == DlState.RUNNING) {
                        if (d.total > 0) LinearProgressIndicator(progress = { (got.toFloat() / d.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
