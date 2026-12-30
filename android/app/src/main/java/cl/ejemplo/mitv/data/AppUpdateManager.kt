package cl.ejemplo.mitv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import cl.ejemplo.mitv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface AppUpdateResult {
    data object UpToDate : AppUpdateResult
    data class Downloaded(val apk: File, val version: String) : AppUpdateResult
}

object AppUpdateManager {
    private const val RELEASE_API =
        "https://api.github.com/repos/Chihector/mi-tv-chile/releases/latest"
    private const val RELEASE_PATH_PREFIX = "/Chihector/mi-tv-chile/releases/download/"
    private const val MAX_RELEASE_BYTES = 512 * 1024L
    private const val MAX_APK_BYTES = 100 * 1024 * 1024L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun downloadLatest(context: Context): AppUpdateResult = withContext(Dispatchers.IO) {
        val release = fetchRelease()
        val tag = release.optString("tag_name").trim()
        if (tag.isEmpty()) throw IOException("GitHub no informó una versión.")
        if (!isVersionNewer(tag, BuildConfig.VERSION_NAME)) return@withContext AppUpdateResult.UpToDate

        val assets = release.optJSONArray("assets")
            ?: throw IOException("El lanzamiento no tiene archivos descargables.")
        val apkAsset = (0 until assets.length())
            .mapNotNull { assets.optJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            ?: throw IOException("El lanzamiento no contiene un APK.")

        val downloadUrl = apkAsset.optString("browser_download_url")
        if (!isTrustedReleaseAsset(downloadUrl)) {
            throw IOException("La URL del APK no pertenece a los lanzamientos esperados de GitHub.")
        }

        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "MiTVAndroid/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub respondió HTTP ${response.code}.")
            val body = response.body
            if (body.contentLength() > MAX_APK_BYTES) throw IOException("El APK supera el tamaño permitido.")

            val updateDir = File(context.cacheDir, "updates")
            if (!updateDir.exists() && !updateDir.mkdirs()) {
                throw IOException("No se pudo preparar la carpeta de actualización.")
            }
            val apkFile = File.createTempFile("mi-tv-update-", ".apk", updateDir)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                body.byteStream().use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val bytesRead = input.read(buffer)
                            if (bytesRead < 0) break
                            totalBytes += bytesRead
                            if (totalBytes > MAX_APK_BYTES) {
                                throw IOException("El APK supera el tamaño permitido.")
                            }
                            digest.update(buffer, 0, bytesRead)
                            output.write(buffer, 0, bytesRead)
                        }
                    }
                }
                if (!isZipFile(apkFile)) throw IOException("El archivo descargado no parece un APK válido.")

                val expectedDigest = apkAsset.optString("digest")
                if (expectedDigest.startsWith("sha256:", ignoreCase = true)) {
                    val actualDigest = digest.digest().toHex()
                    if (!actualDigest.equals(expectedDigest.substringAfter(':'), ignoreCase = true)) {
                        throw IOException("La verificación SHA-256 del APK falló.")
                    }
                }
                AppUpdateResult.Downloaded(apkFile, tag)
            } catch (error: Exception) {
                apkFile.delete()
                throw error
            }
        }
    }

    fun installerIntent(context: Context, apk: File): Intent {
        if (!apk.isFile || apk.length() == 0L) throw IOException("No se encontró el APK descargado.")
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            apk,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    internal fun isVersionNewer(candidate: String, current: String): Boolean {
        val candidateParts = Regex("""\d+""").findAll(candidate).mapNotNull { it.value.toLongOrNull() }.toList()
        val currentParts = Regex("""\d+""").findAll(current).mapNotNull { it.value.toLongOrNull() }.toList()
        if (candidateParts.isEmpty() || currentParts.isEmpty()) return false
        for (index in 0 until maxOf(candidateParts.size, currentParts.size)) {
            val candidatePart = candidateParts.getOrElse(index) { 0L }
            val currentPart = currentParts.getOrElse(index) { 0L }
            if (candidatePart != currentPart) return candidatePart > currentPart
        }
        return false
    }

    private fun fetchRelease(): JSONObject {
        val request = Request.Builder()
            .url(RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "MiTVAndroid/${BuildConfig.VERSION_NAME}")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("No se pudo consultar GitHub (HTTP ${response.code}).")
            val body = response.body
            if (body.contentLength() > MAX_RELEASE_BYTES) {
                throw IOException("La respuesta de GitHub supera el tamaño permitido.")
            }
            val buffer = Buffer()
            val source = body.source()
            while (source.read(buffer, 8_192) != -1L) {
                if (buffer.size > MAX_RELEASE_BYTES) {
                    throw IOException("La respuesta de GitHub supera el tamaño permitido.")
                }
            }
            try {
                JSONObject(buffer.readUtf8())
            } catch (error: JSONException) {
                throw IOException("GitHub devolvió información de versión inválida.", error)
            }
        }
    }

    private fun isTrustedReleaseAsset(rawUrl: String): Boolean = try {
        val uri = URI(rawUrl)
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("github.com", ignoreCase = true) &&
            uri.rawPath.orEmpty().startsWith(RELEASE_PATH_PREFIX)
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun isZipFile(file: File): Boolean =
        FileInputStream(file).use { input ->
            input.read() == 0x50 && input.read() == 0x4b
        }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
