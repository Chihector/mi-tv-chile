package cl.ejemplo.mitv.data

import java.net.URI
import kotlin.math.min

object M3uParser {
    private val ATTR = Regex("""([\w-]+)="([^"]*)""")
    private val CONTROL = Regex("[\\x00-\\x1f\\x7f]")

    val APP_CATEGORIES = listOf(
        "Canales de Chile",
        "Monitos",
        "Fútbol y Deportes",
        "Películas",
        "Series",
        "Música",
    )

    private val SOURCE_TO_APP = mapOf(
        "Cine" to "Películas",
        "Clásicos" to "Películas",
        "Classic" to "Películas",
        "Movies" to "Películas",
        "Animación" to "Monitos",
        "Animation" to "Monitos",
        "Infantil" to "Monitos",
        "Kids" to "Monitos",
        "Familiar" to "Monitos",
        "Family" to "Monitos",
        "Deportes" to "Fútbol y Deportes",
        "Noticias" to "Noticias",
        "Series" to "Series",
        "Comedia" to "Entretenimiento",
        "Entretenimiento" to "Entretenimiento",
        "Documental" to "Documentales",
        "Cultura" to "Documentales",
        "Música" to "Música",
        "Music" to "Música",
        "General" to "General",
    )

    private val APP_CATEGORY_SET = APP_CATEGORIES.toSet()

    fun isAllowedUrl(raw: String, httpsOnly: Boolean = false): Boolean {
        if (raw.isEmpty() || CONTROL.containsMatchIn(raw)) return false
        val schemes = if (httpsOnly) listOf("https://") else listOf("https://", "http://")
        if (schemes.none { raw.startsWith(it, ignoreCase = true) }) return false
        return try {
            val uri = URI(raw)
            val schemeOk = if (httpsOnly) uri.scheme.equals("https", ignoreCase = true)
            else uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)
            schemeOk && !uri.host.isNullOrEmpty() && uri.userInfo == null
        } catch (_: Exception) {
            false
        }
    }

    private fun clean(raw: String, limit: Int = 400): String =
        CONTROL.replace(raw, "").replace("\"", "").trim().take(min(limit, raw.length))

    private fun headerName(raw: String): String = when (raw.lowercase()) {
        "user-agent" -> "User-Agent"
        "referer" -> "Referer"
        "origin" -> "Origin"
        "cookie" -> "Cookie"
        else -> raw.replaceFirstChar { it.uppercaseChar() }
    }

    private fun parseExtinf(line: String): Pair<Map<String, String>, String>? {
        val body = line.removePrefix("#EXTINF:")
        var inQuotes = false
        var comma = -1
        for (i in body.indices) {
            when (body[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) { comma = i; break }
            }
        }
        if (comma < 0) return null
        val attrs = ATTR.findAll(body.substring(0, comma))
            .associate { it.groupValues[1] to clean(it.groupValues[2]) }
        val nombre = clean(body.substring(comma + 1), 120)
        if (nombre.isEmpty()) return null
        return attrs to nombre
    }

    private fun mapCategories(attrs: Map<String, String>): List<String> {
        val groups = attrs["group-title"].orEmpty().split(';').map { it.trim() }
        val out = mutableListOf<String>()
        for (g in groups) {
            val cat = SOURCE_TO_APP[g] ?: (g.takeIf { it in APP_CATEGORY_SET })
            if (cat != null && cat !in out) out += cat
        }
        val id = attrs["tvg-id"].orEmpty()
        if (id.contains(".cl@", ignoreCase = true) && "Canales de Chile" !in out) {
            out += "Canales de Chile"
        }
        return out
    }

    fun parse(raw: String): List<Canal> {
        val result = mutableListOf<Canal>()
        var pending: Pair<Map<String, String>, String>? = null
        var urls = mutableListOf<String>()
        var headers = mutableMapOf<String, String>()
        var fallbackGroup = "General"

        fun flush() {
            val p = pending ?: return
            val validUrls = urls.filter { isAllowedUrl(it) }
            if (validUrls.isNotEmpty()) {
                val (attrs, nombre) = p
                val categorias = mapCategories(attrs).ifEmpty { listOf(fallbackGroup) }
                val id = attrs["tvg-id"]?.takeIf { it.isNotEmpty() }
                    ?: attrs["tvg-name"]?.takeIf { it.isNotEmpty() }
                    ?: validUrls.first()
                val logo = attrs["tvg-logo"]?.takeIf { isAllowedUrl(it) }
                result += Canal(
                    id = id,
                    nombre = nombre,
                    logo = logo,
                    categorias = categorias,
                    urls = validUrls,
                    headers = headers.toMap(),
                )
            }
            pending = null
            urls = mutableListOf()
            headers = mutableMapOf()
        }

        raw.removePrefix("\uFEFF").lineSequence()
            .map { it.trim() }
            .forEach { line ->
                when {
                    line.isEmpty() || line.startsWith("#EXTM3U") -> Unit
                    line.startsWith("#EXTGRP:") -> fallbackGroup = line.removePrefix("#EXTGRP:").trim()
                    line.startsWith("#KODIPROP:") -> {
                        val kv = line.removePrefix("#KODIPROP:").split("=", limit = 2)
                        if (kv.size == 2 && kv[0].startsWith("http-", ignoreCase = true)) {
                            headers[headerName(kv[0].removePrefix("http-"))] = clean(kv[1], 300)
                        }
                    }
                    line.startsWith("#EXTINF:") -> {
                        flush()
                        pending = parseExtinf(line)
                        val attrs = pending?.first
                        if (attrs != null) {
                            attrs["http-user-agent"]?.let { headers["User-Agent"] = it }
                            attrs["http-referrer"]?.let { headers["Referer"] = it }
                        }
                    }
                    line.startsWith("#") -> Unit
                    else -> if (pending != null) urls += clean(line, 600)
                }
            }
        flush()

        // Deduplica por id estable, prefiriendo HTTPS
        val byId = LinkedHashMap<String, Canal>()
        for (canal in result) {
            val key = canal.id.substringBefore('@').lowercase()
            val prev = byId[key]
            if (prev == null || (!prev.url.startsWith("https://") && canal.url.startsWith("https://"))) {
                byId[key] = canal
            }
        }
        return byId.values.toList()
    }
}
