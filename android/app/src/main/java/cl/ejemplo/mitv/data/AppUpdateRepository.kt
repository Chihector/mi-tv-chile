package cl.ejemplo.mitv.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface AppUpdateResult {
    data class UpToDate(val version: String) : AppUpdateResult
    data class Downloaded(val apk: File, val version: String) : AppUpdateResult
}

class AppUpdateRepository(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .build()

    suspend fun checkAndDownload(): AppUpdateResult = withContext(Dispatchers.IO) {
        val release = JSONObject(fetchText(RELEASE_API_URL, MAX_RELEASE_INFO_BYTES))
        val tag = release.optString("tag_name")
        val releaseVersion = AppVersion.parse(tag)
            ?: throw IOException("La versión publicada debe usar una etiqueta como v1.1.0")
        val installed = installedPackageInfo()
        val installedVersion = installed.versionName
            ?: throw IOException("No se pudo leer la versión instalada")
        val comparison = AppVersion.compare(releaseVersion, AppVersion.parse(installedVersion)
            ?: throw IOException("La versión instalada no tiene un formato compatible"))

        if (comparison <= 0) return@withContext AppUpdateResult.UpToDate(installedVersion)

        val assetUrl = findApkAsset(release)
        val updatesDir = File(context.cacheDir, "updates")
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw IOException("No se pudo preparar la descarga")
        }
        val temporaryApk = File(updatesDir, "mi-tv-chile-update.apk.part")
        val downloadedApk = File(updatesDir, "mi-tv-chile-update.apk")
        if (temporaryApk.exists() && !temporaryApk.delete()) {
            throw IOException("No se pudo reemplazar una descarga anterior")
        }

        try {
            downloadApk(assetUrl, temporaryApk)
            val candidate = archivePackageInfo(temporaryApk)
            val candidateVersion = candidate.versionName
                ?: throw IOException("El APK descargado no indica su versión")
            val candidateParsedVersion = AppVersion.parse(candidateVersion)
                ?: throw IOException("El APK descargado tiene una versión inválida")

            if (candidate.packageName != context.packageName) {
                throw IOException("El APK publicado no corresponde a Mi TV Chile")
            }
            if (AppVersion.compare(candidateParsedVersion, releaseVersion) != 0) {
                throw IOException("La versión del APK no coincide con la versión publicada")
            }
            if (versionCode(candidate) <= versionCode(installed)) {
                throw IOException("El APK no tiene un número de versión superior al instalado")
            }
            if (signingCertificates(candidate) != signingCertificates(installed)) {
                throw IOException("El APK usa otra firma; Android no puede actualizar esta instalación")
            }
            if (downloadedApk.exists() && !downloadedApk.delete()) {
                throw IOException("No se pudo reemplazar el APK descargado anteriormente")
            }
            if (!temporaryApk.renameTo(downloadedApk)) {
                throw IOException("No se pudo guardar el APK descargado")
            }

            AppUpdateResult.Downloaded(downloadedApk, candidateVersion)
        } finally {
            if (temporaryApk.exists()) temporaryApk.delete()
        }
    }

    private fun fetchText(url: String, maxBytes: Long): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MiTVChile-Android")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub respondió ${response.code}")
            val body = response.body
            if (body.contentLength() > maxBytes) throw IOException("La respuesta de GitHub es demasiado grande")
            return body.string()
        }
    }

    private fun findApkAsset(release: JSONObject): String {
        val assets = release.optJSONArray("assets")
            ?: throw IOException("La versión publicada no contiene archivos")
        val apkAssets = (0 until assets.length())
            .mapNotNull { index -> assets.optJSONObject(index) }
            .filter { asset -> asset.optString("name").endsWith(".apk", ignoreCase = true) }
        val asset = apkAssets.firstOrNull { it.optString("name") == APK_ASSET_NAME }
            ?: apkAssets.singleOrNull()
            ?: throw IOException("La versión publicada debe incluir el APK $APK_ASSET_NAME")
        val url = asset.optString("browser_download_url")
        val parsed = Uri.parse(url)
        if (parsed.scheme != "https" || parsed.host != "github.com") {
            throw IOException("El enlace del APK no pertenece a GitHub Releases")
        }
        return url
    }

    private fun downloadApk(url: String, destination: File) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MiTVChile-Android")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("No se pudo descargar el APK (${response.code})")
            val body = response.body
            if (body.contentLength() > MAX_APK_BYTES) throw IOException("El APK supera el tamaño permitido")
            body.byteStream().use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_APK_BYTES) throw IOException("El APK supera el tamaño permitido")
                        output.write(buffer, 0, read)
                    }
                    if (total == 0L) throw IOException("GitHub devolvió un APK vacío")
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installedPackageInfo(): PackageInfo =
        try {
            context.packageManager.getPackageInfo(context.packageName, signingInfoFlag())
        } catch (_: PackageManager.NameNotFoundException) {
            throw IOException("No se pudo leer la aplicación instalada")
        }

    @Suppress("DEPRECATION")
    private fun archivePackageInfo(apk: File): PackageInfo =
        context.packageManager.getPackageArchiveInfo(apk.absolutePath, signingInfoFlag())
            ?: throw IOException("El archivo descargado no es un APK válido")

    private fun signingInfoFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    @Suppress("DEPRECATION")
    private fun signingCertificates(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners.orEmpty()
        } else {
            info.signatures.orEmpty()
        }
        if (signatures.isEmpty()) throw IOException("No se pudo verificar la firma del APK")
        val digest = MessageDigest.getInstance("SHA-256")
        return signatures.map { signature ->
            digest.digest(signature.toByteArray()).joinToString("") { byte -> "%02x".format(byte) }
        }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    private companion object {
        const val RELEASE_API_URL = "https://api.github.com/repos/Chihector/mi-tv-chile/releases/latest"
        const val APK_ASSET_NAME = "mi-tv-chile.apk"
        const val MAX_RELEASE_INFO_BYTES = 2L * 1024 * 1024
        const val MAX_APK_BYTES = 100L * 1024 * 1024
    }
}

internal object AppVersion {
    private val versionPattern = Regex("""v?(\d+(?:\.\d+)*)(?:[-+][0-9A-Za-z.-]+)?""")

    fun parse(value: String): List<Long>? {
        val match = versionPattern.matchEntire(value) ?: return null
        return match.groupValues[1].split('.').map { it.toLongOrNull() ?: return null }
    }

    fun compare(left: List<Long>, right: List<Long>): Int {
        val count = maxOf(left.size, right.size)
        for (index in 0 until count) {
            val comparison = (left.getOrElse(index) { 0L }).compareTo(right.getOrElse(index) { 0L })
            if (comparison != 0) return comparison
        }
        return 0
    }
}
