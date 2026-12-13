package io.github.jonathandwise.consensus.update

import kotlinx.serialization.decodeFromString
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.jonathandwise.consensus.BuildConfig
import io.github.jonathandwise.consensus.data.FeedJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Same idea as LiftCheck: every launch, look at the newest GitHub release; if it's newer,
 * download the APK and hand it to Android's installer (Android always asks to confirm).
 */
class Updater(private val context: Context, private val http: OkHttpClient) {

    @Serializable
    private data class Release(
        @SerialName("tag_name") val tag: String = "",
        val body: String? = null,
        val assets: List<Asset> = emptyList(),
    )

    @Serializable
    private data class Asset(
        val name: String = "",
        @SerialName("browser_download_url") val url: String = "",
        val size: Long = 0,
    )

    data class Available(val version: String, val url: String, val size: Long, val notes: String)

    val installed: String = BuildConfig.VERSION_NAME
    val enabled: Boolean = BuildConfig.SELF_UPDATE && !installed.contains("dev")

    suspend fun check(): Available? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        val req = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        val text = http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("GitHub returned HTTP ${res.code}")
            res.body?.string().orEmpty()
        }
        val rel = FeedJson.decodeFromString<Release>(text)
        val latest = rel.tag.removePrefix("v")
        val apk = rel.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@withContext null
        if (compare(latest, installed) <= 0) return@withContext null
        Available(latest, apk.url, apk.size, cleanNotes(rel.body.orEmpty()))
    }

    suspend fun download(a: Available, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "Consensus-update.apk")
        val req = Request.Builder().url(a.url).build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("Download failed: HTTP ${res.code}")
            val body = res.body ?: throw IllegalStateException("Empty download")
            val total = body.contentLength().takeIf { it > 0 } ?: a.size
            var done = 0L
            var last = -1
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) ((done * 100) / total).toInt() else -1
                        if (pct != last) {
                            last = pct
                            withContext(Dispatchers.Main) { onProgress(pct) }
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw IllegalStateException("Download incomplete")
        }
        out
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallSettings() {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }

    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(i)
    }

    companion object {
        fun compare(a: String, b: String): Int {
            val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d
            }
            return 0
        }

        fun cleanNotes(body: String): String = body.substringBefore("---")
            .lines()
            .filterNot { it.trim().startsWith("Co-Authored-By", true) || it.trim().startsWith("Claude-Session", true) }
            .joinToString("\n")
            .trim()
    }
}
