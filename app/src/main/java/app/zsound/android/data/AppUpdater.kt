package app.zsound.android.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ReleaseCheckResult(
    val version: String,
    val apkUrl: String?,
    val notes: String
)

object AppUpdater {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/dekurdo/ZsoundAndroid/releases/latest"

    fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = remote.trim().removePrefix("v").split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = current.trim().removePrefix("v").split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    suspend fun fetchLatestRelease(): ReleaseCheckResult = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Zsound-Android")
            .build()
        YouTubeClient.okHttp.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("Vérification impossible (HTTP ${res.code})")
            }
            val body = res.body?.string() ?: throw IllegalStateException("Réponse vide")
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v").trim()
            val notes = json.optString("body").trim()
            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url").takeIf { it.isNotEmpty() }
                        break
                    }
                }
            }
            ReleaseCheckResult(version = tag, apkUrl = apkUrl, notes = notes)
        }
    }

    suspend fun downloadApk(
        context: Context,
        url: String,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmp = File(dir, "Zsound-android.apk.part")
        val target = File(dir, "Zsound-android.apk")

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Zsound-Android")
            .build()

        YouTubeClient.okHttp.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("Téléchargement échoué (HTTP ${res.code})")
            val body = res.body ?: throw IllegalStateException("Fichier vide")
            val total = body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var readTotal = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        readTotal += read
                        if (total > 0) {
                            onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        onProgress(1f)
        target
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
