package app.aarc

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Pseudo-URL of the built-in start page (a tab with this URL shows the start page, not a web page). */
const val START_URL = "aarc:start"

enum class Kind { TODAY, PINNED, FAV }

/** One visited page. History is kept per profile, so Spaces with separate profiles never see each other's. */
@Serializable
data class HistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String = "",
    val time: Long = System.currentTimeMillis(),
    val profile: String,
)

/** A saved page. Like history, bookmarks belong to a profile, so Spaces with separate profiles keep separate bookmarks. */
@Serializable
data class BookmarkItem(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String = "",
    val time: Long = System.currentTimeMillis(),
    val profile: String,
)

@Serializable enum class DlState { RUNNING, DONE, FAILED, CANCELED }

@Serializable
data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val mime: String = "",
    val fileUri: String? = null,
    val bytes: Long = 0,
    val total: Long = -1,
    val state: DlState = DlState.RUNNING,
    val time: Long = System.currentTimeMillis(),
)

@Serializable enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Which GitHub releases the in-app updater follows (see Updater). */
@Serializable enum class UpdateChannel { STABLE, BETA, NIGHTLY }

/** How far a two-finger swipe has to travel before it goes back or forward. */
@Serializable enum class SwipeDistance(val dp: Float) { SHORT(100f), MEDIUM(160f), LONG(260f) }

/** Where the browser's Monet colours come from. */
@Serializable enum class ColorSource { WALLPAPER, SYSTEM, SPACE }

@Serializable
enum class SearchEngine(val label: String, val url: String) {
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s"),
    KAGI("Kagi", "https://kagi.com/search?q=%s"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s"),
}

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val colorSource: ColorSource = ColorSource.WALLPAPER,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val archiveAfterHours: Int = 12, // 0 = never
    val sidebarRight: Boolean = false,
    val reduceMotion: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val autoCheckUpdates: Boolean = true,
    val swipeNav: Boolean = true,            // two-finger swipe = back / forward
    val swipeDistance: SwipeDistance = SwipeDistance.MEDIUM,
    val swipeReverse: Boolean = false,       // flip the touchpad direction (natural scrolling off)
)

@Serializable
data class Tab(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val privateMode: Boolean = false,
    val title: String = "",
    val kind: Kind = Kind.TODAY,
    val home: String? = null, // pinned/favorite URL
    val lastActive: Long = System.currentTimeMillis(),
)

@Serializable
data class Space(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val emoji: String = "🌐",
    val color: Long = 0xFF6750A4,
    val profile: String, // Gecko context id (profile); Spaces may share one
    val tabs: List<Tab> = emptyList(),
)

@Serializable
data class AppState(
    val spaces: List<Space>,
    val activeSpace: String,
    val activeTab: String? = null,
    val archive: List<Tab> = emptyList(),
    val sidebarDp: Float = 272f,
    val sidebarShown: Boolean = true, // docked sidebar visible? (false = auto-hide mode)
    val settings: AppSettings = AppSettings(),
    val history: List<HistoryItem> = emptyList(),
    val downloads: List<DownloadItem> = emptyList(),
    val bookmarks: List<BookmarkItem> = emptyList(),
)

private val PALETTE = longArrayOf(0xFF6750A4, 0xFF1E88E5, 0xFF43A047, 0xFFFB8C00, 0xFFE53935)
private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private fun now() = System.currentTimeMillis()

fun host(u: String?): String =
    if (u == START_URL) "Start page"
    else runCatching { Uri.parse(u).host?.removePrefix("www.") }.getOrNull() ?: (u ?: "")

private fun isLocalNetworkHost(input: String): Boolean {
    val host = input.substringBefore('/').substringBefore(':').trim('[', ']').lowercase()
    if (host == "localhost" || host.endsWith(".local")) return true
    val parts = host.split(".")
    if (parts.size != 4) return false
    val octets = parts.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
    if (octets.size != 4) return false
    return octets[0] == 10 ||
        (octets[0] == 192 && octets[1] == 168) ||
        (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 127) ||
        (octets[0] == 169 && octets[1] == 254)
}

fun normalize(q: String, engine: SearchEngine = SearchEngine.GOOGLE): String {
    val s = q.trim()
    return when {
        s.startsWith("http://") || s.startsWith("https://") -> s
        isLocalNetworkHost(s) -> "http://$s"
        !s.contains(' ') && s.contains('.') -> "https://$s"
        else -> engine.url.replace("%s", Uri.encode(s))
    }
}

class Store(private val file: File) {
    var state by mutableStateOf(load())
        private set

    val space: Space get() = state.spaces.first { it.id == state.activeSpace }
    val tab: Tab? get() = space.tabs.firstOrNull { it.id == state.activeTab }

    private fun load(): AppState = try {
        json.decodeFromString<AppState>(file.readText())
    } catch (e: Exception) {
        val s = Space(name = "Personal", emoji = "🏠", profile = "p_personal")
        AppState(listOf(s), s.id)
    }

    fun save() {
        // Incognito tabs exist only in memory: never serialize their URLs or titles.
        val persistent = state.copy(
            spaces = state.spaces.map { sp -> sp.copy(tabs = sp.tabs.filterNot { it.privateMode }) },
            activeTab = tab?.takeUnless { it.privateMode }?.id
                ?: space.tabs.firstOrNull { !it.privateMode && it.id != state.activeTab }?.id,
            archive = state.archive.filterNot { it.privateMode },
        )
        runCatching { file.writeText(json.encodeToString(persistent)) }
    }

    private fun update(f: (AppState) -> AppState) { state = f(state); save() }

    private fun mapTab(id: String, f: (Tab) -> Tab) = update { s ->
        s.copy(spaces = s.spaces.map { sp -> sp.copy(tabs = sp.tabs.map { t -> if (t.id == id) f(t) else t }) })
    }

    fun openTab(url: String, title: String = "", privateMode: Boolean = false) {
        val t = Tab(url = url, title = title, privateMode = privateMode)
        update { s ->
            s.copy(
                spaces = s.spaces.map { if (it.id == s.activeSpace) it.copy(tabs = listOf(t) + it.tabs) else it },
                activeTab = t.id,
            )
        }
    }

    /** Adds an already-built tab (e.g. a popup opened by a page) and makes it the active one. */
    fun addTab(t: Tab) = update { s ->
        s.copy(
            spaces = s.spaces.map { if (it.id == s.activeSpace) it.copy(tabs = listOf(t) + it.tabs) else it },
            activeTab = t.id,
        )
    }

    fun relocated(id: String, url: String) = mapTab(id) { it.copy(url = url) }

    fun retitle(id: String, title: String) = mapTab(id) { it.copy(title = title) }

    fun selectTab(id: String) {
        val sp = state.spaces.firstOrNull { x -> x.tabs.any { it.id == id } } ?: return
        update { it.copy(activeSpace = sp.id, activeTab = id) }
        mapTab(id) { it.copy(lastActive = now()) }
    }

    fun selectSpace(id: String) {
        val sp = state.spaces.firstOrNull { it.id == id } ?: return
        update { it.copy(activeSpace = id, activeTab = sp.tabs.maxByOrNull { t -> t.lastActive }?.id) }
    }

    fun spaceAt(i: Int) { state.spaces.getOrNull(i)?.let { selectSpace(it.id) } }

    fun setSidebarWidth(dp: Float) = update { it.copy(sidebarDp = dp) }

    fun setSidebarShown(shown: Boolean) { if (state.sidebarShown != shown) update { it.copy(sidebarShown = shown) } }

    fun tabUrl(id: String): String? =
        state.spaces.firstNotNullOfOrNull { sp -> sp.tabs.firstOrNull { it.id == id }?.url }

    fun recordVisit(profile: String, url: String) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return
        val last = state.history.firstOrNull { it.profile == profile }
        if (last != null && last.url == url && now() - last.time < 30_000) return
        update { it.copy(history = (listOf(HistoryItem(url = url, profile = profile)) + it.history).take(2000)) }
    }

    fun retitleVisit(profile: String, url: String, title: String) = update { s ->
        var done = false
        s.copy(history = s.history.map { h ->
            if (!done && h.profile == profile && h.url == url) { done = true; if (h.title == title) h else h.copy(title = title) } else h
        })
    }

    fun deleteHistory(id: String) = update { it.copy(history = it.history.filter { h -> h.id != id }) }
    fun clearHistory(profile: String) = update { it.copy(history = it.history.filter { h -> h.profile != profile }) }

    fun isBookmarked(profile: String, url: String): Boolean =
        state.bookmarks.any { it.profile == profile && it.url == url }

    /** Adds the page to the bookmarks, or removes it if it is already there. */
    fun toggleBookmark(profile: String, url: String, title: String) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return
        update { s ->
            val existing = s.bookmarks.firstOrNull { it.profile == profile && it.url == url }
            if (existing != null) s.copy(bookmarks = s.bookmarks.filter { it.id != existing.id })
            else s.copy(bookmarks = listOf(BookmarkItem(url = url, title = title, profile = profile)) + s.bookmarks)
        }
    }

    fun deleteBookmark(id: String) = update { it.copy(bookmarks = it.bookmarks.filter { b -> b.id != id }) }

    fun addDownload(d: DownloadItem) = update { it.copy(downloads = (listOf(d) + it.downloads).take(200)) }
    fun updateDownload(id: String, f: (DownloadItem) -> DownloadItem) =
        update { s -> s.copy(downloads = s.downloads.map { if (it.id == id) f(it) else it }) }
    fun removeDownload(id: String) = update { s -> s.copy(downloads = s.downloads.filter { it.id != id }) }
    fun clearFinishedDownloads() = update { s -> s.copy(downloads = s.downloads.filter { it.state == DlState.RUNNING }) }
    /** Downloads that were still running when the app died can't continue. */
    fun failStaleDownloads() = update { s ->
        s.copy(downloads = s.downloads.map { if (it.state == DlState.RUNNING) it.copy(state = DlState.FAILED) else it })
    }

    fun setSettings(f: (AppSettings) -> AppSettings) = update { it.copy(settings = f(it.settings)) }

    fun editSpace(id: String, name: String? = null, emoji: String? = null) = update { s ->
        s.copy(spaces = s.spaces.map { if (it.id == id) it.copy(name = name ?: it.name, emoji = emoji ?: it.emoji) else it })
    }

    /** Removes a Space (never the last one). Returns its profile name if no other Space shares it. */
    fun deleteSpace(id: String): String? {
        if (state.spaces.size <= 1) return null
        val gone = state.spaces.firstOrNull { it.id == id } ?: return null
        val rest = state.spaces.filter { it.id != id }
        update { s ->
            val next = if (s.activeSpace == id) rest.first() else rest.first { it.id == s.activeSpace }
            s.copy(
                spaces = rest,
                activeSpace = next.id,
                activeTab = if (s.activeSpace == id) next.tabs.maxByOrNull { it.lastActive }?.id else s.activeTab,
            )
        }
        return if (rest.none { it.profile == gone.profile }) gone.profile else null
    }

    fun navigated(id: String, url: String, title: String) =
        mapTab(id) { t -> t.copy(url = url, title = title.ifBlank { t.title }) }

    fun setKind(id: String, kind: Kind) = mapTab(id) { t ->
        t.copy(kind = kind, home = if (kind == Kind.TODAY) null else (t.home ?: t.url))
    }

    /** Change the saved destination of a pinned tab. */
    fun setPinnedUrl(id: String, url: String) = mapTab(id) { t ->
        if (t.kind == Kind.PINNED) t.copy(home = url, url = url) else t
    }

    /** Reset a pinned tab to its saved destination. */
    fun resetPinned(id: String) = mapTab(id) { t ->
        if (t.kind == Kind.PINNED) t.copy(url = t.home ?: t.url) else t
    }

    /** Give a sidebar tab a user-defined title without changing its destination. */
    fun renameTab(id: String, title: String) = mapTab(id) { it.copy(title = title) }

    /** Pinned/favorite tabs are only unloaded (and reset to their home URL); others go to the archive. */
    fun closeTab(id: String) {
        val sp = state.spaces.firstOrNull { x -> x.tabs.any { it.id == id } } ?: return
        val t = sp.tabs.first { it.id == id }
        if (t.privateMode) {
            update { s -> s.copy(
                spaces = s.spaces.map { x -> if (x.id == sp.id) x.copy(tabs = x.tabs.filterNot { it.id == id }) else x },
                activeTab = if (s.activeTab == id) (sp.tabs.firstOrNull { it.id != id && it.privateMode } ?: sp.tabs.firstOrNull { it.id != id })?.id else s.activeTab,
            ) }
            return
        }
        if (t.kind != Kind.TODAY) {
            mapTab(id) { it.copy(url = it.home ?: it.url) }
            if (state.activeTab == id) update { it.copy(activeTab = null) }
            return
        }
        update { s ->
            s.copy(
                spaces = s.spaces.map { x -> if (x.id == sp.id) x.copy(tabs = x.tabs.filter { it.id != id }) else x },
                archive = (listOf(t) + s.archive).take(500),
                activeTab = if (s.activeTab == id) sp.tabs.firstOrNull { it.id != id }?.id else s.activeTab,
            )
        }
    }

    fun clearToday(): List<String> {
        val ids = space.tabs.filter { it.kind == Kind.TODAY }.map { it.id }
        update { s ->
            val gone = s.spaces.first { it.id == s.activeSpace }.tabs.filter { it.kind == Kind.TODAY }
            s.copy(
                spaces = s.spaces.map { x ->
                    if (x.id == s.activeSpace) x.copy(tabs = x.tabs.filter { it.kind != Kind.TODAY }) else x
                },
                archive = (gone + s.archive).take(500),
                activeTab = if (s.activeTab in ids) null else s.activeTab,
            )
        }
        return ids
    }

    /** Auto-archive Today tabs not used for the configured time (the active tab is kept). 0 = never. */
    fun sweep() {
        val hours = state.settings.archiveAfterHours
        if (hours <= 0) return
        val cut = now() - hours * 3_600_000L
        update { s ->
            val gone = mutableListOf<Tab>()
            val spaces = s.spaces.map { x ->
                x.copy(tabs = x.tabs.filter { t ->
                    val old = t.kind == Kind.TODAY && t.lastActive < cut && t.id != s.activeTab
                    if (old) gone += t
                    !old
                })
            }
            s.copy(spaces = spaces, archive = (gone + s.archive).take(500))
        }
    }

    fun addSpace(name: String, emoji: String, shareProfile: Boolean) {
        val profile = if (shareProfile) space.profile else "p_" + UUID.randomUUID().toString().replace("-", "_")
        val sp = Space(
            name = name.ifBlank { "Space" },
            emoji = emoji.ifBlank { "🌐" },
            color = PALETTE[state.spaces.size % PALETTE.size],
            profile = profile,
        )
        update { it.copy(spaces = it.spaces + sp, activeSpace = sp.id, activeTab = null) }
    }
}
