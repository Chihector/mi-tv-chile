package cl.ejemplo.mitv.data

import android.content.Context
import cl.ejemplo.mitv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class M3uRepository(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .cache(Cache(File(context.cacheDir, "http_cache"), 10L * 1024 * 1024))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun load(force: Boolean = false): Result<List<Canal>> = withContext(Dispatchers.IO) {
        val config = loadConfig(force)
        val playlistUrl = config?.playlistUrl ?: BuildConfig.DEFAULT_CONFIG_URL
        val headers = config?.defaultHeaders.orEmpty()

        if (M3uParser.isAllowedUrl(playlistUrl, httpsOnly = true)) {
            val version = if (force) System.currentTimeMillis().toString()
            else (System.currentTimeMillis() / TimeUnit.MINUTES.toMillis(
                (config?.refreshIntervalMin ?: 30).toLong()
            )).toString()
            val url = "$playlistUrl${if ("?" in playlistUrl) "&" else "?"}v=$version"
            val cached = fetch(url, headers, forceCache = false)
                ?: if (force) null else fetch(url, headers, forceCache = true)
            val parsed = cached?.let { M3uParser.parse(it) }
            if (!parsed.isNullOrEmpty()) {
                return@withContext Result.success(parsed.withDefaultHeaders(headers))
            }
        }

        // Ultimo recurso sin red: lista incluida en el APK
        val bundled = runCatching {
            context.assets.open("canales.m3u").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
        val canales = bundled?.let { M3uParser.parse(it) }.orEmpty()
        if (canales.isNotEmpty()) Result.success(canales.withDefaultHeaders(headers))
        else Result.failure(IllegalStateException("No se pudo cargar ninguna lista de canales"))
    }

    private fun List<Canal>.withDefaultHeaders(defaults: Map<String, String>): List<Canal> =
        if (defaults.isEmpty()) this else map { it.copy(headers = defaults + it.headers) }

    private fun loadConfig(force: Boolean): RemoteConfig? {
        val base = BuildConfig.DEFAULT_CONFIG_URL
        if (!M3uParser.isAllowedUrl(base, httpsOnly = true)) return null
        val url = if (force) "$base${if ("?" in base) "&" else "?"}v=${System.currentTimeMillis()}" else base
        val fromRed = fetch(url, emptyMap(), forceCache = false)
            ?.let { RemoteConfigParser.parse(it) }
        if (fromRed != null) return fromRed
        return runCatching {
            context.assets.open("config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()?.let { RemoteConfigParser.parse(it) }
    }

    private fun fetch(url: String, headers: Map<String, String>, forceCache: Boolean): String? {
        if (!M3uParser.isAllowedUrl(url, httpsOnly = true)) return null
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", headers["User-Agent"] ?: "MiTV/1.0 (Android)")
        headers.forEach { (k, v) -> if (!k.equals("User-Agent", ignoreCase = true)) builder.header(k, v) }
        if (forceCache) builder.cacheControl(CacheControl.FORCE_CACHE)

        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body
                val max = 8L * 1024 * 1024
                val len = body.contentLength()
                if (len > max) return@use null
                body.source().use { source ->
                    val buffer = okio.Buffer()
                    val read = source.read(buffer, max + 1)
                    if (read > max) return@use null
                    buffer.readUtf8()
                }
            }
        }.getOrNull()
    }
}
