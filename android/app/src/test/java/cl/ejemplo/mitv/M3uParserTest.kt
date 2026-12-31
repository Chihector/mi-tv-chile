package cl.ejemplo.mitv

import cl.ejemplo.mitv.data.M3uParser
import org.junit.Assert.*
import org.junit.Test

class M3uParserTest {

    private val sample = """
        \uFEFF#EXTM3U
        #EXTGRP:Chile
        #EXTINF:-1 tvg-id="TVN.cl@SD" tvg-logo="https://i.imgur.com/a.png?x=1&y=2" group-title="General;Canales de Chile",TVN (1080p)
        https://origin.dpsgo.com/ssai/event/abc/master.m3u8
        #EXTINF:-1 tvg-id="Cine.cl@SD" group-title="Cine;Series",Cine, Acción y Aventura
        https://cdn.ejemplo.cl/cine/master.m3u8
        https://respaldo.cl/cine/master.m3u8
        #EXTINF:-1 tvg-id="Bob.us@LatAm" group-title="Animación;Infantil",Bob Esponja
        http://138.59.177.78:9999/play/bob/index.m3u8
        #EXTINF:-1 tvg-id="UA.us@SD" http-user-agent="Mozilla/5.0 (X11; Linux)" http-referrer="https://vaughn.live/" group-title="Cine",Con Cabeceras
        https://cdn.ejemplo.cl/ua/master.m3u8
        #EXTINF:-1 tvg-id="Geo.us@SD" group-title="Cine",Bloqueado [Geo-blocked]
        https://geo.example/live.m3u8
        #EXTINF:-1 tvg-id="Evil.us@SD" group-title="Cine",Inyección
        javascript:alert(1)
        #EXTINF:-1 tvg-id="WorldNews.us@SD" group-title="Noticias;Series",Noticias del Mundo
        https://news.example/live.m3u8
    """.trimIndent()

    @Test
    fun parseaComasDentroDelNombreYCategoriasMultiples() {
        val canales = M3uParser.parse(sample)
        val cine = canales.first { it.id == "Cine.cl@SD" }
        assertEquals("Cine, Acción y Aventura", cine.nombre)
        assertTrue(cine.categorias.contains("Películas"))
        assertTrue(cine.categorias.contains("Canales de Chile"))
        assertEquals(2, cine.urls.size)
        assertEquals("https://respaldo.cl/cine/master.m3u8", cine.urls[1])
    }

    @Test
    fun conservaLogoConQueryYDetectaChile() {
        val canales = M3uParser.parse(sample)
        val tvn = canales.first { it.id == "TVN.cl@SD" }
        assertEquals("https://i.imgur.com/a.png?x=1&y=2", tvn.logo)
        assertTrue(tvn.categorias.contains("Canales de Chile"))
    }

    @Test
    fun extraeCabecerasDeExtinf() {
        val canales = M3uParser.parse(sample)
        val ua = canales.first { it.id == "UA.us@SD" }
        assertEquals("Mozilla/5.0 (X11; Linux)", ua.headers["User-Agent"])
        assertEquals("https://vaughn.live/", ua.headers["Referer"])
    }

    @Test
    fun descartaUrlsNoValidas() {
        val canales = M3uParser.parse(sample)
        assertFalse(canales.any { it.id == "Evil.us@SD" })
        assertTrue(canales.any { it.id == "WorldNews.us@SD" })
        assertTrue(M3uParser.isAllowedUrl("https://a.cl/live.m3u8"))
        assertTrue(M3uParser.isAllowedUrl("http://186.33.57.100:8000/play/a/index.m3u8"))
        assertFalse(M3uParser.isAllowedUrl("file:///etc/passwd"))
        assertFalse(M3uParser.isAllowedUrl("https://user:pass@a.cl/x.m3u8"))
        assertFalse(M3uParser.isAllowedUrl("https://a.cl/x\r\n#EXTINF:-1,Malo"))
        assertFalse(M3uParser.isAllowedUrl("http://a.cl/x.m3u8", httpsOnly = true))
    }

    @Test
    fun deduplicaPrefiriendoHttps() {
        val raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="X.cl@SD" group-title="General",Canal X
            http://a.cl/live.m3u8
            #EXTINF:-1 tvg-id="X.cl@HD" group-title="General",Canal X HD
            https://b.cl/live.m3u8
        """.trimIndent()
        val canales = M3uParser.parse(raw)
        assertEquals(1, canales.size)
        assertTrue(canales.first().url.startsWith("https://"))
    }

    @Test
    fun parseaKodipropYAceptaCategoriasPropias() {
        val raw = """
            #EXTM3U
            #KODIPROP:http-user-agent=MiTV/1.0
            #EXTINF:-1 tvg-id="Pelis.us@SD" group-title="Películas;Canales de Chile",Cine Latino
            https://pluto.tv/live.m3u8
        """.trimIndent()
        val canal = M3uParser.parse(raw).single()
        assertEquals("MiTV/1.0", canal.headers["User-Agent"])
        assertEquals(listOf("Películas", "Canales de Chile"), canal.categorias)
    }

    @Test
    fun mapeaCategoriasDeListasNuevasIncluidaMusica() {
        val raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="X.us@SD" group-title="Animation;Movies;Music",Canal X
            https://cdn.ejemplo.cl/x/master.m3u8
        """.trimIndent()

        val canal = M3uParser.parse(raw).single()

        assertEquals(listOf("Monitos", "Películas", "Música"), canal.categorias)
        assertTrue(M3uParser.APP_CATEGORIES.contains("Música"))
    }

    @Test
    fun conservaCategoriasDePeliculasSeriesYMusica() {
        val raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="Movie.us@LatAm" group-title="Películas",Cine Latino
            https://jmp2.uk/plu-movie.m3u8
            #EXTINF:-1 tvg-id="Series.us@LatAm" group-title="Series",Series Latinas
            https://jmp2.uk/plu-series.m3u8
            #EXTINF:-1 tvg-id="Music.us@LatAm" group-title="Música",Música Latina
            https://jmp2.uk/plu-music.m3u8
        """.trimIndent()

        val canales = M3uParser.parse(raw)

        assertEquals(
            listOf(listOf("Películas"), listOf("Series"), listOf("Música")),
            canales.map { it.categorias },
        )
    }

    @Test
    fun elPlaylistIncluidoConservaLasCategoriasDelCatalogo() {
        val raw = java.io.File("src/main/assets/canales.m3u").readText(Charsets.UTF_8)
        val canales = M3uParser.parse(raw)

        assertTrue(canales.count { "Películas" in it.categorias } >= 30)
        assertTrue(canales.count { "Series" in it.categorias } >= 25)
        assertTrue(canales.count { "Fútbol y Deportes" in it.categorias } >= 3)
        assertTrue(canales.count { "Música" in it.categorias } >= 8)
    }

    @Test
    fun incluyeLosCanalesChilenosDelPlaylist() {
        val raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="TVN.cl@SD" group-title="Canales de Chile",TVN
            https://tvn.example/live.m3u8
            #EXTINF:-1 tvg-id="ChileVision.cl@SD" group-title="Canales de Chile",Chilevisión
            https://chv.example/live.m3u8
            #EXTINF:-1 tvg-id="Mega.cl@SD" group-title="Canales de Chile",Mega
            https://mega.example/live.m3u8
            #EXTINF:-1 tvg-id="Canal13.cl@SD" group-title="Canales de Chile",Canal 13
            https://canal13.example/live.m3u8
            #EXTINF:-1 tvg-id="LaRed.cl@SD" group-title="Canales de Chile",La Red
            https://lared.example/live.m3u8
        """.trimIndent()
        val canales = M3uParser.parse(raw)
        assertEquals(
            listOf("TVN.cl@SD", "ChileVision.cl@SD", "Mega.cl@SD", "Canal13.cl@SD", "LaRed.cl@SD"),
            canales.map { it.id },
        )
        assertTrue(canales.all { it.categorias == listOf("Canales de Chile") })
    }
}
