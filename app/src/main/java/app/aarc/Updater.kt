package app.aarc

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** GitHub repository whose releases carry AARC's APKs, named aarc-<version>-<build number>.apk (see the CI workflow). */
const val UPDATE_REPO = "NaufalF22/yarc-android"

class UpdateInfo(
    val name: String,
    val code: Long,
    val url: String,
    val sha256: String?,
    val size: Long,
    val notes: String,
    val tag: String,
)

/**
 * Update channels, all read from the repository's GitHub releases:
 *  - Stable: normal releases (tags like v0.2.0)
 *  - Beta: also pre-releases (tags like v0.2.0-beta.1)
 *  - Nightly: also the rolling "nightly" build made from every push to main
 * A build is newer when its build number (the last number in the APK name) is higher than the installed one.
 */
object Updater {
    var available by mutableStateOf<UpdateInfo?>(null); private set
    var status by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    var progress by mutableStateOf<Float?>(null); private set

    private val main = Handler(Looper.getMainLooper())
    private val assetName = Regex("""^aarc-(.+)-(\d+)\.apk$""")

    private fun info(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    fun installedName(ctx: Context): String = runCatching { info(ctx).versionName }.getOrNull() ?: "?"

    @Suppress("DEPRECATION")
    fun installedCode(ctx: Context): Long = runCatching {
        val p = info(ctx)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.longVersionCode else p.versionCode.toLong()
    }.getOrDefault(0L)

    /** Forget the last result (used when the channel changes). */
    fun reset() { available = null; status = null }

    /** Looks for a newer build on [channel]. [quiet] (the check at startup) only speaks up when something is found. */
    fun check(ctx: Context, channel: UpdateChannel, quiet: Boolean = false) {
        if (busy) return
        val app = ctx.applicationContext
        busy = true
        if (!quiet) status = "Checking…"
        Thread {
            val result = runCatching { fetch(app, channel) }
            main.post {
                busy = false
                result.onSuccess { found ->
                    available = found
                    if (found != null) {
                        status = "Version ${found.name} is available."
                        if (quiet) Toast.makeText(app, "AARC ${found.name} is available. See Settings > About.", Toast.LENGTH_LONG).show()
                    } else {
                        status = "You're up to date (${installedName(app)})."
                    }
                }.onFailure { e ->
                    if (!quiet) status = "Couldn't check for updates: ${e.message}"
                }
            }
        }.start()
    }

    private fun fetch(ctx: Context, channel: UpdateChannel): UpdateInfo? {
        val c = URL("https://api.github.com/repos/$UPDATE_REPO/releases?per_page=30").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "AARC")
        val json = try {
            if (c.responseCode != 200) error("GitHub answered ${c.responseCode} (is the repository public?)")
            c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
        val have = installedCode(ctx)
        var best: UpdateInfo? = null
        val releases = JSONArray(json)
        for (i in 0 until releases.length()) {
            val r = releases.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            val tag = r.optString("tag_name")
            val eligible = when (channel) {
                UpdateChannel.STABLE -> !r.optBoolean("prerelease")
                UpdateChannel.BETA -> tag != "nightly"
                UpdateChannel.NIGHTLY -> true
            }
            if (!eligible) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val m = assetName.matchEntire(a.optString("name")) ?: continue
                val code = m.groupValues[2].toLong()
                if (code <= have || (best != null && code <= best.code)) continue
                best = UpdateInfo(
                    name = m.groupValues[1],
                    code = code,
                    url = a.getString("browser_download_url"),
                    sha256 = a.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 },
                    size = a.optLong("size"),
                    notes = r.optString("body"),
                    tag = tag,
                )
            }
        }
        return best
    }

    private fun canInstall(ctx: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    /** Downloads the APK, checks it against GitHub's SHA-256 when given, then hands it to Android's installer. */
    fun downloadAndInstall(ctx: Context, update: UpdateInfo) {
        if (busy) return
        if (!canInstall(ctx)) {
            // Android asks for this once per app: "Install unknown apps".
            status = "Allow AARC to install apps in the screen that just opened, then tap Install again."
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val app = ctx.applicationContext
        busy = true
        progress = 0f
        status = "Downloading ${update.name}…"
        Thread {
            val result = runCatching {
                val dir = File(app.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val file = File(dir, "aarc-${update.name}-${update.code}.apk")
                val c = URL(update.url).openConnection() as HttpURLConnection // follows GitHub's redirect to the file host
                c.connectTimeout = 10_000
                c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", "AARC")
                val digest = MessageDigest.getInstance("SHA-256")
                try {
                    if (c.responseCode != 200) error("download failed (${c.responseCode})")
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: update.size
                    c.inputStream.use { ins ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var tick = 0L
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                done += n
                                val t = System.nanoTime()
                                if (total > 0 && t - tick > 150_000_000L) {
                                    tick = t
                                    val p = (done.toFloat() / total).coerceIn(0f, 1f)
                                    main.post { progress = p }
                                }
                            }
                        }
                    }
                } finally {
                    c.disconnect()
                }
                update.sha256?.let { expected ->
                    val got = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!got.equals(expected, ignoreCase = true)) {
                        file.delete()
                        error("the file didn't match the checksum GitHub published")
                    }
                }
                file
            }
            main.post {
                busy = false
                progress = null
                result.onSuccess { file ->
                    status = "Downloaded ${update.name} (${Formatter.formatShortFileSize(app, file.length())}). Confirm the install when Android asks."
                    launchInstaller(ctx, file)
                }.onFailure { e -> status = "Update failed: ${e.message}" }
            }
        }.start()
    }

    private fun launchInstaller(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (_: Exception) {
            status = "No installer is available on this device."
        }
    }
}
