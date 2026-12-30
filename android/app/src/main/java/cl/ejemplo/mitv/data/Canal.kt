package cl.ejemplo.mitv.data

data class Canal(
    val id: String,
    val nombre: String,
    val logo: String? = null,
    val categorias: List<String> = emptyList(),
    val urls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
) {
    val url: String get() = urls.firstOrNull().orEmpty()
    val categoriaPrincipal: String get() = categorias.firstOrNull() ?: "General"
}

data class RemoteConfig(
    val playlistUrl: String,
    val refreshIntervalMin: Int = 30,
    val defaultHeaders: Map<String, String> = emptyMap(),
)
