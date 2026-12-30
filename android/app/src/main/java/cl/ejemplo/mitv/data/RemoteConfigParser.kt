package cl.ejemplo.mitv.data

import org.json.JSONObject

object RemoteConfigParser {
    private val ALLOWED_HEADERS = setOf("user-agent", "referer", "origin", "accept", "accept-language")
    private val CONTROL = Regex("[\\x00-\\x1f\\x7f]")

    fun parse(raw: String): RemoteConfig? {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val url = json.optString("playlistUrl", "").trim()
        if (!M3uParser.isAllowedUrl(url, httpsOnly = true)) return null

        val interval = json.optInt("refreshIntervalMin", 30).coerceIn(5, 24 * 60)
        val headers = mutableMapOf<String, String>()
        val obj = json.optJSONObject("defaultHeaders")
        if (obj != null) {
            for (key in obj.keys()) {
                if (key.lowercase() !in ALLOWED_HEADERS) continue
                val value = obj.optString(key, "").replace(CONTROL, "").take(300)
                if (value.isNotEmpty()) headers[key] = value
            }
        }
        return RemoteConfig(url, interval, headers)
    }
}
