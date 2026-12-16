package app.aarc

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Installs, lists, enables and removes WebExtensions (GeckoView's WebExtensionController). */
class ExtensionManager(private val runtime: GeckoRuntime) {
    class InstallPrompt(
        val name: String,
        val permissions: List<String>,
        val origins: List<String>,
        val result: GeckoResult<WebExtension.PermissionPromptResponse>,
    )

    var installed by mutableStateOf<List<WebExtension>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    var prompt by mutableStateOf<InstallPrompt?>(null); private set

    private val main = Handler(Looper.getMainLooper())
    private val controller get() = runtime.webExtensionController

    /** Must be set or installs are refused: GeckoView asks the app to confirm the extension's permissions. */
    fun attach() {
        controller.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse>? {
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                prompt = InstallPrompt(extension.metaData?.name ?: extension.id, permissions.toList(), origins.toList(), result)
                return result
            }
        }
        refresh()
    }

    /** The user's answer to the permission prompt. Private-window access and data sharing are never granted. */
    fun answer(allow: Boolean) {
        val p = prompt ?: return
        prompt = null
        p.result.complete(WebExtension.PermissionPromptResponse(allow, false, false))
    }

    fun refresh() {
        controller.list().accept({ list -> installed = list ?: emptyList() }, { })
    }

    fun install(uri: String) {
        busy = true
        message = null
        controller.install(uri, null).accept(
            { ext ->
                busy = false
                message = "Added ${ext?.metaData?.name ?: "the extension"}"
                refresh()
            },
            { e ->
                busy = false
                message = "Couldn't add the extension: ${e?.message ?: "installation was canceled"}"
            },
        )
    }

    /** Accepts an addons.mozilla.org page link, a direct .xpi link, or just the add-on's name from its URL. */
    fun installFromText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val slug = Regex("""addons\.mozilla\.org/(?:[^/]+/)*addon/([^/?#]+)""").find(t)?.groupValues?.get(1)
        when {
            slug != null -> installAmo(slug)
            t.startsWith("https://") -> install(t)
            else -> installAmo(t)
        }
    }

    /** Looks the add-on up on addons.mozilla.org (signed builds only) and installs its current version. */
    fun installAmo(slug: String) {
        busy = true
        message = null
        Thread {
            val fileUrl = runCatching {
                val c = URL("https://addons.mozilla.org/api/v5/addons/addon/$slug/").openConnection() as HttpURLConnection
                c.connectTimeout = 6000
                c.readTimeout = 6000
                try {
                    val json = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    JSONObject(json).getJSONObject("current_version").getJSONObject("file").getString("url")
                } finally {
                    c.disconnect()
                }
            }.getOrNull()
            main.post {
                if (fileUrl == null) {
                    busy = false
                    message = "Couldn't find “$slug” on addons.mozilla.org"
                } else {
                    install(fileUrl)
                }
            }
        }.start()
    }

    /** GeckoView can't read content:// URIs, so copy the picked file into the app's cache first. */
    fun installFile(ctx: Context, src: Uri) {
        busy = true
        message = null
        Thread {
            val file = runCatching {
                val dir = File(ctx.cacheDir, "ext").apply { mkdirs() }
                val out = File(dir, "add-${System.currentTimeMillis()}.xpi")
                ctx.contentResolver.openInputStream(src)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                out
            }.getOrNull()
            main.post {
                if (file == null) {
                    busy = false
                    message = "Couldn't read that file"
                } else {
                    install("file://" + file.absolutePath)
                }
            }
        }.start()
    }

    fun setEnabled(ext: WebExtension, on: Boolean) {
        val r = if (on) controller.enable(ext, WebExtensionController.EnableSource.USER)
        else controller.disable(ext, WebExtensionController.EnableSource.USER)
        r.accept({ refresh() }, { e -> message = "Couldn't change the extension: ${e?.message}" })
    }

    fun remove(ext: WebExtension) {
        controller.uninstall(ext).accept({ refresh() }, { e -> message = "Couldn't remove the extension: ${e?.message}" })
    }
}

private val PERMISSION_TEXT = mapOf(
    "tabs" to "See and manage your open tabs",
    "activeTab" to "Use the tab you're on when you click it",
    "storage" to "Store its own settings",
    "unlimitedStorage" to "Store a lot of data",
    "webRequest" to "Watch network requests",
    "webRequestBlocking" to "Block or change network requests",
    "declarativeNetRequest" to "Block network requests",
    "declarativeNetRequestWithHostAccess" to "Block network requests on sites it can access",
    "cookies" to "Read and change cookies",
    "history" to "Read your browsing history",
    "downloads" to "Manage downloads",
    "clipboardWrite" to "Copy to the clipboard",
    "clipboardRead" to "Read the clipboard",
    "notifications" to "Show notifications",
    "contextMenus" to "Add items to the page menu",
    "menus" to "Add items to the page menu",
    "bookmarks" to "Read and change bookmarks",
    "management" to "Manage other extensions",
    "scripting" to "Run scripts in pages",
    "webNavigation" to "See which pages you open",
    "proxy" to "Control proxy settings",
    "privacy" to "Change privacy settings",
    "geolocation" to "Know your location",
    "nativeMessaging" to "Talk to other apps on this device",
    "alarms" to "Run timers",
)

private fun describeAccess(permissions: List<String>, origins: List<String>): List<String> {
    val lines = permissions.map { PERMISSION_TEXT[it] ?: it }.toMutableList()
    when {
        origins.isEmpty() -> {}
        origins.any { it == "<all_urls>" || it.contains("://*/") } -> lines += "Read and change your data on all websites"
        else -> lines += "Read and change your data on: " + origins.take(4).joinToString(", ") +
            (if (origins.size > 4) " and ${origins.size - 4} more" else "")
    }
    return lines
}

/** Shown whenever GeckoView asks to confirm a new extension's permissions. */
@Composable
fun ExtensionPromptDialog(ext: ExtensionManager) {
    val p = ext.prompt ?: return
    val lines = describeAccess(p.permissions, p.origins)
    AlertDialog(
        onDismissRequest = { ext.answer(false) },
        title = { Text("Add “${p.name}”?") },
        text = {
            Column {
                Text(if (lines.isEmpty()) "This extension asks for no special access." else "This extension will be able to:")
                lines.forEach { Text("• $it", Modifier.padding(top = 4.dp)) }
            }
        },
        confirmButton = { TextButton({ ext.answer(true) }) { Text("Add") } },
        dismissButton = { TextButton({ ext.answer(false) }) { Text("Cancel") } },
    )
}
