package app.aarc

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.app.DownloadManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Saves files that GeckoView can't display (GeckoSession.ContentDelegate.onExternalResponse).
 * The body stream is the response of the request the page already made, so logins and cookies just work.
 * Files go to the public Downloads folder (MediaStore, Android 10+); the list lives in the saved state.
 */
object Downloads {
    /** Bytes received so far for running downloads. Kept out of the saved state so progress doesn't rewrite the file. */
    val progress = mutableStateMapOf<String, Long>()
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val main = Handler(Looper.getMainLooper())

    fun cancel(id: String) { cancelled.add(id) }

    /** Download a URL directly to the public Downloads folder (used by page context menus). */
    fun startUrl(ctx: Context, url: String) {
        try {
            val uri = Uri.parse(url)
            require(uri.scheme == "http" || uri.scheme == "https")
            val name = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "download"
            val request = DownloadManager.Request(uri)
                .setTitle(name)
                .setDescription("Downloading from web page")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            val manager = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            toast(ctx, "Downloading $name")
        } catch (_: Exception) {
            toast(ctx, "Couldn't start this download")
        }
    }

    fun start(ctx: Context, store: Store, response: WebResponse, privateMode: Boolean = false) {
        val body = response.body
        if (body == null) { toast(ctx, "Couldn't start the download"); return }
        fun header(name: String) = response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
        val url = response.uri
        val name = fileName(header("content-disposition"), url)
        val mime = header("content-type")?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() } ?: "application/octet-stream"
        val total = header("content-length")?.trim()?.toLongOrNull() ?: -1L
        val item = DownloadItem(name = name, url = url, mime = mime, total = total)
        if (!privateMode) store.addDownload(item)
        toast(ctx, "Downloading $name")
        Thread { copy(ctx, store, item, body) }.start()
    }

    private fun copy(ctx: Context, store: Store, item: DownloadItem, body: InputStream) {
        var uri: Uri? = null
        var written = 0L
        var ok = false
        try {
            val (out, u) = openOutput(ctx, item.name, item.mime)
            uri = u
            try {
                val buf = ByteArray(32 * 1024)
                var tick = 0L
                while (true) {
                    if (item.id in cancelled) throw IOException("canceled")
                    val n = body.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    written += n
                    val t = System.nanoTime()
                    if (t - tick > 200_000_000L) {
                        tick = t
                        val w = written
                        main.post { progress[item.id] = w }
                    }
                }
                out.flush()
                ok = true
            } finally {
                runCatching { out.close() }
                runCatching { body.close() }
            }
        } catch (_: Exception) {
            ok = false
        }
        val wasCancelled = cancelled.remove(item.id)
        if (uri != null) {
            if (ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
            } else if (!ok) {
                runCatching { ctx.contentResolver.delete(uri, null, null) } // don't leave a half-written file
            }
        }
        val finalUri = uri?.takeIf { ok }?.toString()
        val size = written
        main.post {
            progress.remove(item.id)
            store.updateDownload(item.id) {
                it.copy(
                    state = if (ok) DlState.DONE else if (wasCancelled) DlState.CANCELED else DlState.FAILED,
                    bytes = size, total = if (ok) size else it.total, fileUri = finalUri,
                )
            }
            if (ok) toast(ctx, "Downloaded ${item.name}") else if (!wasCancelled) toast(ctx, "Download failed: ${item.name}")
        }
    }

    private fun openOutput(ctx: Context, name: String, mime: String): Pair<OutputStream, Uri?> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("can't create the file")
            val out = ctx.contentResolver.openOutputStream(uri) ?: throw IOException("can't open the file")
            return out to uri
        }
        // Android 8-9: app-specific folder (no storage permission needed); can't be opened from the list.
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
        val base = name.substringBeforeLast('.')
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var f = File(dir, name)
        var i = 1
        while (f.exists()) { f = File(dir, "$base ($i)$ext"); i++ }
        return FileOutputStream(f) to null
    }

    fun open(ctx: Context, item: DownloadItem) {
        val uri = item.fileUri?.let { Uri.parse(it) }
        if (uri == null) { toast(ctx, "This file is in the app's downloads folder"); return }
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, item.mime.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: Exception) { toast(ctx, "No app can open this file") }
    }

    private fun fileName(contentDisposition: String?, url: String): String {
        contentDisposition?.let { cd ->
            Regex("""filename\*\s*=\s*[^']*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
                ?.let { v -> runCatching { URLDecoder.decode(v.trim().trim('"'), "UTF-8") }.getOrNull() }
                ?.let { return clean(it) }
            Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
                ?.trim()?.let { return clean(it) }
        }
        val seg = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()
        return clean(seg?.takeIf { it.isNotBlank() } ?: "download")
    }

    private fun clean(n: String) = n.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "download" }

    private fun toast(ctx: Context, text: String) {
        main.post { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
    }
}
