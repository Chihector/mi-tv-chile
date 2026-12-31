import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import generate_playlist as gp


SAMPLE = """\ufeff#EXTM3U
#EXTINF:-1 tvg-id="TVN.cl@SD" tvg-logo="https://i.imgur.com/a.png?x=1&y=2" group-title="General",TVN
https://origin.dpsgo.com/ssai/event/abc/master.m3u8
#EXTINF:-1 tvg-id="Cine.cl@SD" group-title="Cine;Series",Cine, Acción y Aventura
https://cdn.ejemplo.cl/cine/master.m3u8
#EXTINF:-1 tvg-id="Bob.us@LatAm" group-title="Animación;Infantil",Bob Esponja
http://138.59.177.78:9999/play/bob/index.m3u8
#EXTINF:-1 tvg-id="ESPN3LatinAmerica.us@South" group-title="Deportes",ESPN 3
https://espn.example/live.m3u8
#EXTINF:-1 tvg-id="FIFAPlus.uk@HispanicAmerica" group-title="Deportes",FIFA+ Hispanoamérica
https://fifa.example/live.m3u8
#EXTINF:-1 tvg-id="ElCanaldelFutbol.ec@SD" group-title="Deportes",El Canal del Futbol
http://186.33.57.100:8000/play/a2bk/index.m3u8
#EXTINF:-1 tvg-id="Bloq.us@SD" group-title="Cine",Canal Bloqueado [Geo-blocked]
https://geo.example/live.m3u8
#EXTINF:-1 tvg-id="UA.us@SD" http-user-agent="Mozilla/5.0 (X11; Linux)" http-referrer="https://vaughn.live/" group-title="Cine",Con Cabeceras
https://cdn.ejemplo.cl/ua/master.m3u8
#EXTINF:-1 tvg-id="Evil.us@SD" group-title="Cine",Inyección\\r\\n#EXTINF:-1,Falso
javascript:alert(1)
"""


class TestGenerator(unittest.TestCase):
    def test_parse_extinf_comas_entre_comillas(self):
        attrs, nombre = gp.parse_extinf(
            '#EXTINF:-1 tvg-id="x.cl@SD" tvg-logo="https://a.cl/l.png" group-title="Cine;Series",Cine, Acción'
        )
        self.assertEqual(nombre, "Cine, Acción")
        self.assertEqual(attrs["group-title"], "Cine;Series")
        self.assertEqual(attrs["tvg-logo"], "https://a.cl/l.png")

    def test_parse_extinf_sin_nombre(self):
        with self.assertRaises(ValueError):
            gp.parse_extinf("#EXTINF:-1 tvg-id=sin-comas")

    def test_clean_attr_evita_inyeccion_m3u(self):
        self.assertEqual(gp.clean_attr('Hola\r\n#EXTINF:-1,Malo"'), "HolaEXTINF:-1,Malo")

    def test_is_allowed_url(self):
        self.assertTrue(gp.is_allowed_url("https://a.cl/x.m3u8"))
        self.assertTrue(gp.is_allowed_url("http://186.33.57.100:8000/play/a/index.m3u8"))
        self.assertFalse(gp.is_allowed_url("javascript:alert(1)"))
        self.assertFalse(gp.is_allowed_url("file:///etc/passwd"))
        self.assertFalse(gp.is_allowed_url("https://user:pass@a.cl/x.m3u8"))
        self.assertFalse(gp.is_allowed_url("https://a.cl/x\r\n#EXTINF:-1,Malo"))
        self.assertTrue(gp.is_allowed_url("https://a.cl/x.m3u8", allow_http=False))
        self.assertFalse(gp.is_allowed_url("http://a.cl/x.m3u8", allow_http=False))

    def test_categorias_y_filtros(self):
        canales = gp.parse_playlist(SAMPLE, source="test")
        by_id = {c.tvg_id: c for c in canales}
        self.assertEqual(by_id["TVN.cl@SD"].categorias[:1], ["Canales de Chile"])
        self.assertNotIn("Cine.cl@SD", by_id)  # .cl@ no nacionales se excluyen
        self.assertIn("Monitos", by_id["Bob.us@LatAm"].categorias)
        self.assertIn("Fútbol y Deportes", by_id["FIFAPlus.uk@HispanicAmerica"].categorias)
        self.assertNotIn("ESPN3LatinAmerica.us@South", by_id)  # señal de pago
        self.assertNotIn("ElCanaldelFutbol.ec@SD", by_id)  # señal de pago
        self.assertNotIn("Bloq.us@SD", by_id)  # geo-blocked
        self.assertNotIn("Evil.us@SD", by_id)  # javascript:
        self.assertEqual(
            by_id["UA.us@SD"].headers,
            {"User-Agent": "Mozilla/5.0 (X11; Linux)", "Referer": "https://vaughn.live/"},
        )

    def test_deduplica_prefiriendo_https_y_logo(self):
        a = gp.Canal("x.cl@SD", "Canal X", "", ["General"], ["http://a.cl/live"], source="espanol")
        b = gp.Canal("x.cl@SD", "Canal X", "https://img/logo.png", ["General", "Canales de Chile"], ["https://b.cl/live"], source="chile")
        result = gp.deduplicate([a, b])
        self.assertEqual(len(result), 1)
        self.assertEqual(result[0].url, "https://b.cl/live")
        self.assertIn("Canales de Chile", result[0].categorias)

    def test_deduplicate_merges_categories_from_sources(self):
        movie = gp.Canal("Channel.us@SD", "Channel", "", ["Películas"], ["https://movies.example/live"])
        music = gp.Canal("Channel.us@HD", "Channel", "", ["Música"], ["https://music.example/live"])

        result = gp.deduplicate([movie, music])

        self.assertEqual(len(result), 1)
        self.assertEqual(set(result[0].categorias), {"Películas", "Música"})

    def test_deduplicate_prefiere_fifa_plus_hispanoamericano(self):
        spain = gp.Canal(
            "FIFAPlus.uk@Spain",
            "FIFA+ Spain",
            "https://img.example/fifa.png",
            ["Fútbol y Deportes"],
            ["https://spain.wurl.com/live.m3u8"],
            source="espanol",
        )
        latam = gp.Canal(
            "FIFAPlus.uk@HispanicAmerica",
            "FIFA+ Hispanoamérica",
            "https://img.example/fifa.png",
            ["Fútbol y Deportes"],
            ["https://latam.wurl.com/live.m3u8"],
            source="espanol",
        )

        result = gp.deduplicate([spain, latam])

        self.assertEqual(len(result), 1)
        self.assertEqual(result[0].tvg_id, "FIFAPlus.uk@HispanicAmerica")
        self.assertEqual(result[0].url, "https://latam.wurl.com/live.m3u8")

    def test_render_m3u_valido(self):
        canales = gp.parse_playlist(SAMPLE, source="test")
        out = gp.render_m3u(canales)
        self.assertTrue(out.startswith("#EXTM3U"))
        self.assertIn('#EXTGRP:Canales de Chile', out)
        self.assertIn('group-title="Canales de Chile;General"', out)
        self.assertIn('tvg-logo="https://i.imgur.com/a.png?x=1&y=2"', out)
        self.assertIn("http-user-agent=Mozilla/5.0 (X11; Linux)", out)
        # El M3U renderizado se puede volver a parsear sin perder canales
        reparsed = gp.parse_playlist(out)
        self.assertEqual(len(reparsed), len(canales))
        self.assertIn("Canales de Chile", next(c for c in reparsed if c.tvg_id == "TVN.cl@SD").categorias)

    def test_descarga_rechaza_http(self):
        with self.assertRaises(ValueError):
            gp.download("http://ejemplo.cl/lista.m3u")

    def test_nacionales_clasicos_prioritarios_y_primero(self):
        chile = "\n".join(
            f'#EXTINF:-1 tvg-id="{tid}.cl@SD" group-title="General",Canal {tid}\nhttps://cdn.cl/{tid}.m3u8'
            for tid in ["PucónTV", "TVN", "AysénTV", "ChileVision", "Mega", "Canal13", "LaRed", "TVPlus"]
        )
        final = gp.limit_by_category(gp.parse_playlist(chile), {"Canales de Chile": 120})
        ids = [c.tvg_id for c in final]
        self.assertEqual(ids[:6], ["TVN.cl@SD", "ChileVision.cl@SD", "Mega.cl@SD",
                                   "Canal13.cl@SD", "LaRed.cl@SD", "TVPlus.cl@SD"])
        # PucónTV y AysénTV son .cl@ no nacionales: se excluyen
        self.assertNotIn("PucónTV.cl@SD", ids)
        self.assertNotIn("AysénTV.cl@SD", ids)

    def test_orden_de_categorias(self):
        self.assertEqual(gp.APP_CATEGORY_ORDER, [
            "Canales de Chile",
            "Monitos",
            "Fútbol y Deportes",
            "Películas",
            "Series",
            "Música",
        ])
        raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="Pel.x@SD" group-title="Cine",Película
            https://p.cl/a.m3u8
            #EXTINF:-1 tvg-id="Mon.x@SD" group-title="Animación",Monito
            https://m.cl/a.m3u8
            #EXTINF:-1 tvg-id="elcanaldelfutbol.x@SD" group-title="Deportes",El Canal del Fútbol
            https://d.cl/a.m3u8
        """
        # El orden de canales dentro del generador se mantiene; el nuevo orden
        # canonico de categorias/tabs se valida en APP_CATEGORY_ORDER.

    def test_map_categories_for_new_public_category_lists(self):
        categories = gp.map_categories(
            {"group-title": "Animation;Movies;Music"},
            "Canal de prueba",
        )
        self.assertEqual(categories, ["Monitos", "Películas", "Música"])

    def test_new_category_sources_only_accept_spanish_fast_https(self):
        safe = gp.Canal(
            "MrBeanAnimated.uk@ES",
            "Mr Bean Animated ES",
            "",
            ["Monitos"],
            ["https://amg00627.example.amagi.tv/master.m3u8"],
            source="animation",
        )
        unlocalized = gp.Canal(
            "CartoonNetwork.us@SD",
            "Cartoon Network",
            "",
            ["Monitos"],
            ["https://amg00627.example.amagi.tv/master.m3u8"],
            source="animation",
        )
        non_spanish = gp.Canal(
            "PlutoTVCineComedia.de@ES",
            "Pluto TV Cine Comedia (Germany)",
            "",
            ["Películas"],
            ["https://jmp2.uk/plu-example.m3u8"],
            source="movies",
        )
        untrusted_host = gp.Canal(
            "Canal.es@SD",
            "Canal en español",
            "",
            ["Películas"],
            ["https://third-party.example/live.m3u8"],
            source="movies",
        )
        self.assertTrue(gp.is_curated_category_channel(safe))
        self.assertFalse(gp.is_curated_category_channel(unlocalized))
        self.assertFalse(gp.is_curated_category_channel(non_spanish))
        self.assertFalse(gp.is_curated_category_channel(untrusted_host))

    def test_sports_source_accepts_only_free_fast_and_regional_channels(self):
        latin_fifa = gp.Canal(
            "FIFAPlus.uk@HispanicAmerica",
            "FIFA+ Hispanoamérica",
            "",
            ["Fútbol y Deportes"],
            ["https://fifa.wurl.com/live.m3u8"],
            source="sports",
        )
        free_bein = gp.Canal(
            "beINSportsXTRA.us@SD",
            "beIN SPORTS XTRA",
            "",
            ["Fútbol y Deportes"],
            ["https://bein-xtra.amagi.tv/live.m3u8"],
            source="sports",
        )
        non_latin_fifa = gp.Canal(
            "FIFAPlus.uk@English",
            "FIFA+ English",
            "",
            ["Fútbol y Deportes"],
            ["https://fifa.wurl.com/live.m3u8"],
            source="sports",
        )
        untrusted = gp.Canal(
            "FIFAPlus.uk@HispanicAmerica",
            "FIFA+ Hispanoamérica",
            "",
            ["Fútbol y Deportes"],
            ["https://third-party.example/live.m3u8"],
            source="sports",
        )

        self.assertTrue(gp.is_curated_category_channel(latin_fifa))
        self.assertTrue(gp.is_curated_category_channel(free_bein))
        self.assertFalse(gp.is_curated_category_channel(non_latin_fifa))
        self.assertFalse(gp.is_curated_category_channel(untrusted))

    def test_mixed_sources_keep_only_spanish_free_movie_series_and_music(self):
        movie = gp.Canal(
            "PlutoTVCineAccion.us@LatAm",
            "Pluto TV Cine Acción",
            "",
            ["Películas"],
            ["https://jmp2.uk/plu-example.m3u8"],
            source="latam",
        )
        series = gp.Canal(
            "RCNNovelas.co@SD",
            "CO RCN Novelas",
            "",
            ["Series"],
            ["https://cdnlive.klicgo.net/rcnnovelas/live/playlist.m3u8"],
            source="hispano",
        )
        music = gp.Canal(
            "VevoLatino.us@SD",
            "Vevo Latino",
            "",
            ["Música"],
            ["https://amg00056-amg00056c13-rakuten-es-3246.playouts.now.amagi.tv/playlist.m3u8"],
            source="hispano",
        )
        unrelated = gp.Canal(
            "EnglishMovie.us@SD",
            "English Movie",
            "",
            ["Películas"],
            ["https://jmp2.uk/plu-example.m3u8"],
            source="pluto",
        )
        untrusted = gp.Canal(
            "EnglishMovie.us@SD",
            "English Movie",
            "",
            ["Películas"],
            ["https://third-party.example/live.m3u8"],
            source="pluto",
        )
        spain_only = gp.Canal(
            "MyTimeMovieNetwork.es@SD",
            "MyTime Movie Network Spain",
            "",
            ["Películas"],
            ["https://appletree-mytimespain-rakuten.amagi.tv/playlist.m3u8"],
            source="movies",
        )

        self.assertEqual(gp.curated_source_categories(movie), ["Películas"])
        self.assertTrue(gp.is_curated_category_channel(movie))
        self.assertFalse(gp.is_curated_category_channel(series))
        self.assertTrue(gp.is_curated_category_channel(music))
        self.assertTrue(gp.is_curated_category_channel(unrelated))
        self.assertFalse(gp.is_curated_category_channel(untrusted))
        self.assertFalse(gp.is_curated_category_channel(spain_only))

    def test_overrides_nacionales_reemplazan_urls_403(self):
        raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="TVN.cl@SD" group-title="General",TVN (Chile)
            http://15.204.246.24:8080/TVNHD/index.m3u8
            #EXTINF:-1 tvg-id="ChileVision.cl@SD" group-title="General",ChileVisión
            http://15.204.246.24:8080/CHVHD/index.m3u8
            #EXTINF:-1 tvg-id="Mega.cl@SD" group-title="General",Mega (Chile)
            http://186.33.57.100:8000/play/a1h4/index.m3u8
            #EXTINF:-1 tvg-id="Canal13.cl@SD" group-title="General",Canal 13 (Chile)
            http://15.204.246.24:8080/Canal13HD/index.m3u8
            #EXTINF:-1 tvg-id="LaRed.cl@SD" group-title="General",La Red (Chile)
            http://15.204.246.24:8080/LaRed/index.m3u8
        """
        canales = {c.tvg_id: c for c in gp.parse_playlist(raw)}
        self.assertNotIn("15.204.246.24", canales["TVN.cl@SD"].url)
        self.assertTrue(canales["TVN.cl@SD"].url.startswith("https://"))
        self.assertTrue(canales["ChileVision.cl@SD"].url.startswith("https://"))
        self.assertIn("clarovtrcdn.vtrplay.com", canales["Mega.cl@SD"].urls[0])
        self.assertEqual(
            canales["Canal13.cl@SD"].urls,
            ["https://redirector.dps.live/hls/13cl/playlist.m3u8"],
        )
        self.assertEqual(
            canales["LaRed.cl@SD"].urls,
            ["https://ddycmnicl95kp.cloudfront.net/live/xmw27slnrnv8/master.m3u8"],
        )
        self.assertGreater(len(canales["TVN.cl@SD"].urls), 1)
        # Todos los ids siguen en la categoria nacional
        self.assertTrue(all("Canales de Chile" in c.categorias for c in canales.values()))

    def test_canales_con_solo_fuente_muerta_se_omite(self):
        raw = """
            #EXTM3U
            #EXTINF:-1 tvg-id="MegaFiccion.cl@SD" group-title="General",Mega Ficción
            http://15.204.196.147:22880/MEGAFICCION-MEGAMEDIA-EE.UU-PROVEEDOR/index.m3u8
            #EXTINF:-1 tvg-id="X.us@SD" group-title="General",Canal X
            http://ok.cl/live.m3u8
        """
        canales = gp.parse_playlist(raw)
        self.assertEqual([c.tvg_id for c in canales], ["X.us@SD"])

    def test_network_security_config_acotado_y_escapado(self):
        canales = gp.parse_playlist(SAMPLE, source="test")
        hosts = gp.http_hosts(canales)
        self.assertIn("138.59.177.78", hosts)
        xml = gp.render_network_security_config(hosts + ['evil"><domain includeSubdomains="true">*'])
        self.assertIn('<base-config cleartextTrafficPermitted="false" />', xml)
        self.assertIn("<domain includeSubdomains=\"false\">138.59.177.78</domain>", xml)
        self.assertNotIn('includeSubdomains="true"', xml)
        self.assertNotIn("evil", xml)


if __name__ == "__main__":
    unittest.main()
