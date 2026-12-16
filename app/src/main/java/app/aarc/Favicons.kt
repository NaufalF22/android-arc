package app.aarc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Site icons for the tab list. They are fetched from the site itself (its page's <link rel="icon">,
 * then /favicon.ico), never through a third-party icon service, and cached per host on disk.
 */
object Favicons {
    private const val UA = "Mozilla/5.0 (X11; Linux x86_64; rv:162.0) Gecko/20100101 Firefox/162.0"
    private val mem = LruCache<String, Bitmap>(128)
    private val missing = HashSet<String>() // hosts with no usable icon: not retried until the app restarts
    private var dir: File? = null

    fun init(ctx: Context) { dir = File(ctx.cacheDir, "favicons").apply { mkdirs() } }

    private fun hostOf(url: String): String? =
        runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Already-loaded icon, if any (cheap, safe on the UI thread). */
    fun peek(url: String): Bitmap? = hostOf(url)?.let { mem.get(it) }

    suspend fun load(url: String): Bitmap? {
        val host = hostOf(url) ?: return null
        mem.get(host)?.let { return it }
        if (host in missing) return null
        val bmp = withContext(Dispatchers.IO) { fromDisk(host) ?: fetch(host)?.also { toDisk(host, it) } }
        if (bmp != null) mem.put(host, bmp) else missing += host
        return bmp
    }

    private fun file(host: String): File? =
        dir?.let { File(it, host.replace(Regex("[^A-Za-z0-9.-]"), "_") + ".png") }

    private fun fromDisk(host: String): Bitmap? =
        file(host)?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    private fun toDisk(host: String, bmp: Bitmap) {
        runCatching { file(host)?.outputStream()?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun fetch(host: String): Bitmap? {
        val base = "https://$host"
        val candidates = mutableListOf<String>()
        // 1) icons the page declares
        download("$base/", 96_000, truncate = true)?.let { bytes ->
            val html = String(bytes, Charsets.UTF_8)
            Regex("<link[^>]+>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
                val tag = m.value
                val rel = Regex("""rel\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.get(1)?.lowercase() ?: return@forEach
                if (!rel.contains("icon")) return@forEach
                val href = Regex("""href\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.get(1) ?: return@forEach
                if (href.startsWith("data:")) return@forEach
                runCatching { URL(URL("$base/"), href).toString() }.getOrNull()?.let { candidates += it }
            }
        }
        // 2) the conventional location
        candidates += "$base/favicon.ico"
        for (c in candidates.distinct().take(5)) {
            val bytes = download(c, 262_144, truncate = false) ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            return scaled(bmp)
        }
        return null
    }

    private fun scaled(b: Bitmap): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= 64) return b
        val f = 64f / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    private fun download(url: String, max: Int, truncate: Boolean): ByteArray? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
        }
        try {
            if (c.responseCode != 200) return@runCatching null
            c.inputStream.use { ins ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > max) {
                        if (truncate) { out.write(buf, 0, n); break }
                        return@runCatching null
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}
