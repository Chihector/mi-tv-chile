#!/usr/bin/env python3
"""Genera un canales.m3u curado, en espanol y con categorias fijas para la app IPTV.

Fuentes: listas publicas de iptv-org (solo enlaces, no alojan video).
El generador descarga, filtra, deduplica y escribe el archivo que publicaras en tu repo.
No requiere dependencias externas (solo Python 3.10+).
"""

from __future__ import annotations

import argparse
import html
import hashlib
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter
from dataclasses import dataclass, field, replace
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable

SOURCES = {
    "chile": "https://iptv-org.github.io/iptv/locales/es/countries/cl.m3u",
    "espanol": "https://iptv-org.github.io/iptv/locales/es/languages/spa.m3u",
    "pluto": "https://iptv-org.github.io/iptv/locales/es/sources/us_pluto.m3u",
    "latam": "https://iptv-org.github.io/iptv/regions/latam.m3u",
    "hispano": "https://raw.githubusercontent.com/oscarbol09/Lista_M3U_VLC/main/canales-hispano-latino-vlc.m3u",
    "sports": "https://iptv-org.github.io/iptv/categories/sports.m3u",
    "animation": "https://iptv-org.github.io/iptv/categories/animation.m3u",
    "movies": "https://iptv-org.github.io/iptv/categories/movies.m3u",
    "music": "https://iptv-org.github.io/iptv/categories/music.m3u",
}

MAX_DOWNLOAD_BYTES = 12 * 1024 * 1024  # 12 MB por fuente
REQUEST_TIMEOUT = 25

# Categorias de la app, en orden de prioridad para group-title multiples ("Cine;Series")
CATEGORY_MAP = {
    "Cine": "Películas",
    "Clásicos": "Películas",
    "Classic": "Películas",
    "Movies": "Películas",
    "Animación": "Monitos",
    "Animation": "Monitos",
    "Infantil": "Monitos",
    "Kids": "Monitos",
    "Familiar": "Monitos",
    "Family": "Monitos",
    "Deportes": "Fútbol y Deportes",
    "Sports": "Fútbol y Deportes",
    "Noticias": "Noticias",
    "Series": "Series",
    "Comedia": "Entretenimiento",
    "Entretenimiento": "Entretenimiento",
    "Documental": "Documentales",
    "Música": "Música",
    "Music": "Música",
    "Cultura": "Documentales",
    "General": "General",
}

APP_CATEGORIES = set(CATEGORY_MAP.values()) | {"Canales de Chile"}

# Orden canonico de las categorias/tabs de la app.
APP_CATEGORY_ORDER = [
    "Canales de Chile",
    "Monitos",
    "Fútbol y Deportes",
    "Películas",
    "Series",
    "Música",
]

CATEGORY_SOURCE_CATEGORIES = {
    "animation": "Monitos",
    "movies": "Películas",
    "music": "Música",
    "sports": "Fútbol y Deportes",
}
CURATED_MIXED_SOURCES = {"chile", "latam", "hispano", "espanol", "pluto"}
CATEGORY_ONLY_MIXED_SOURCES = {"latam", "hispano"}
CURATED_MIXED_CATEGORIES = ("Películas", "Series", "Música")

SPANISH_REGION_PATTERN = re.compile(
    r"(?i)(?:\.(?:cl|ar|mx|co|pe|uy|ve|bo|py|ec|pa|cr|gt|hn|sv|ni|do|cu|pr)@"
    r"|@(?:es|latam|hispanic(?:america)?|mexico|argentina|chile|peru|colombia|"
    r"uruguay|venezuela|bolivia|paraguay|ecuador|panama|costarica|guatemala|honduras|"
    r"elsalvador|nicaragua|dominicanrepublic|cuba|puertorico)(?:@|\s|$)"
    r"|\b(?:español|espanol|spanish|latino|latina|latin.?america)\b)"
)
NON_SPANISH_NAME_PATTERN = re.compile(
    r"(?i)\b(?:germany|german|deutsch|france|french|italy|italian|brazil|brazilian|"
    r"portuguese|united kingdom|poland|polish|turkiye|turkish|alemania|alem[aá]n|"
    r"francia|franc[eé]s|italia|italian[oa]|brasil|brasileñ[oa]|portugu[eé]s|"
    r"reino unido|polonia|polac[oa]|turqu[ií]a|turc[oa])\b"
)

# Los canales nacionales se incluyen y priorizan con enlaces verificados (PRIORITY_OVERRIDES).
# --omit-chile los excluye por completo si se desea un catalogo solo internacional.
INCLUDE_CHILE = True

# Enlaces verificados (master + variante + segmento HTTP 200, con audio AAC) para los
# canales nacionales principales. Sustituyen los enlaces 403/geo-bloqueados de iptv-org.
PRIORITY_OVERRIDES: dict[str, list[str]] = {
    "TVN.cl@SD": [
        "https://iptv.bitred.cl/tvn/index.m3u8",
        "http://186.33.57.100:8000/play/a10b/index.m3u8",
        "http://138.121.15.230:9002/TVN/index.m3u8",
    ],
    "ChileVision.cl@SD": [
        "https://redirector.dps.live/hls/chv/playlist.m3u8",
        "http://186.33.57.100:8000/play/a13e/index.m3u8",
    ],
    "Mega.cl@SD": [
        "http://tr.live.clarovtrcdn.vtrplay.com/megahdchi/vxfmt=dp/playlist.m3u8?device_profile=STB_HLS_VCAS_LIVE_HD",
        "https://pantera1-100gb-cl-movistar.dps.live/mega/mega.smil/playlist.m3u8",
        "http://186.33.57.100:8000/play/a1h4/index.m3u8",
    ],
    "Canal13.cl@SD": [
        "https://redirector.dps.live/hls/13cl/playlist.m3u8",
    ],
    "LaRed.cl@SD": [
        "https://ddycmnicl95kp.cloudfront.net/live/xmw27slnrnv8/master.m3u8",
    ],
    "Mega2.cl@SD": [
        "http://186.33.57.100:8000/play/a2q5/index.m3u8",
    ],
}

# Canales nacionales clasicos: siempre incluidos y al principio de la grilla (si --include-chile)
PRIORITY_IDS = [
    "TVN.cl@SD",
    "ChileVision.cl@SD",
    "Mega.cl@SD",
    "Canal13.cl@SD",
    "LaRed.cl@SD",
    "TVPlus.cl@SD",
    "24Horas.cl@SD",
    "T13EnVivo.cl@SD",
    "TVChile.cl@SD",
    "ADNTV.cl@SD",
    "Mega2.cl@SD",
    "TVN3.cl@SD",
]

# Mega Ficucion y Meganoticias Ahora se descuentan: sus unicos enlaces
# (15.204.196.147:22880) responden 400 y no hay fuentes verificadas publicas.

# Senales de pago redistribuidas en listas publicas: se excluyen por legalidad y estabilidad.
PAY_TV_PATTERNS = re.compile(
    r"(?i)(?:^|[^a-z])(?:espn|foxsports|fox sports|dsports|tntsports|tnt sports"
    r"|dazn|movistar|canal\+|star\+|sky sports|eurosport|nbc sports|cbs sports"
    r"|golf channel|nba tv|mlb network|bein sports(?! xtra)|claro video"
    r"|el canal del futbol)"
)

BAD_NAME_PATTERNS = re.compile(
    r"(?i)(?:geo-blocked|not 24/7|\bxxx\b|\badult\b|\bnsfw\b)"
)

# Marcas deportivas gratuitas permitidas; las fuentes de terceros no verificadas se excluyen.
ALLOWED_SPORTS = re.compile(
    r"(?i)(?:fifaplus|beinsportsxtra|crtv\.cl|"
    r"deportes13|canal13|tvn|chilevision|mega\b)"
)

ATTR_RE = re.compile(r"""([\w-]+)="([^"]*)""")
NAME_RE = re.compile(r"[^a-zA-Z0-9áéíóúñÁÉÍÓÚÑ _\-().&/+:¡!¿?,'’]", re.UNICODE)
CONTROL_RE = re.compile(r"[\x00-\x1f\x7f]")


@dataclass
class Canal:
    tvg_id: str
    nombre: str
    logo: str
    categorias: list[str]
    urls: list[str]
    headers: dict[str, str] = field(default_factory=dict)
    source: str = ""

    @property
    def url(self) -> str:
        return self.urls[0] if self.urls else ""

    @property
    def categoria(self) -> str:
        return self.categorias[0] if self.categorias else "General"

    @property
    def dedup_key(self) -> str:
        base = self.tvg_id or self.nombre.casefold()
        return re.sub(r"@.*$", "", base).strip().casefold()


def clean_raw(value: str, limit: int = 500) -> str:
    """Elimina saltos de linea, caracteres de control y comillas (previene inyeccion M3U)."""
    value = CONTROL_RE.sub("", value).replace('"', "").replace("\r", "").replace("\n", "")
    return value.strip()[:limit]


def clean_attr(value: str, limit: int = 300) -> str:
    """Para nombres y atributos de texto (no URLs ni cabeceras)."""
    return NAME_RE.sub("", clean_raw(value, limit)).strip()[:limit]


# Hosts de solo geo/404: se descartan para que no queden canales que no pueden reproducirse.
DEAD_HOSTS = {"15.204.196.147", "15.204.246.24"}


def is_dead_host_url(url: str) -> bool:
    try:
        host = urllib.parse.urlsplit(url).hostname
    except ValueError:
        return True
    return host in DEAD_HOSTS


def is_allowed_url(url: str, allow_http: bool = True) -> bool:
    """Valida esquema y evita credenciales embebidas o caracteres de control."""
    if not url or CONTROL_RE.search(url):
        return False
    schemes = ("https://", "http://") if allow_http else ("https://",)
    if not url.startswith(schemes):
        return False
    try:
        parsed = urllib.parse.urlsplit(url)
    except ValueError:
        return False
    if parsed.scheme not in (("https", "http") if allow_http else ("https",)):
        return False
    if not parsed.hostname or parsed.username or parsed.password:
        return False
    return True


def parse_extinf(line: str) -> tuple[dict[str, str], str]:
    """Parsea #EXTINF con atributos entre comillas y nombre tras la ultima coma."""
    if not line.startswith("#EXTINF:"):
        raise ValueError("La linea no empieza con #EXTINF:")
    body = line[len("#EXTINF:") :]
    # El nombre va despues de la PRIMERA coma fuera de comillas
    in_quotes = False
    name_idx = -1
    for i, ch in enumerate(body):
        if ch == '"':
            in_quotes = not in_quotes
        elif ch == "," and not in_quotes:
            name_idx = i
            break
    if name_idx < 0:
        raise ValueError("#EXTINF sin nombre")
    attrs = {k: v for k, v in ATTR_RE.findall(body[:name_idx])}
    nombre = clean_attr(body[name_idx + 1 :], limit=120)
    attrs = {k: clean_raw(v) for k, v in attrs.items()}
    return attrs, nombre


def is_nacional(attrs: dict[str, str]) -> bool:
    tid = attrs.get("tvg-id", "").casefold()
    return any(
        tid == pid.casefold() or tid.startswith(pid.split("@")[0].casefold() + "@")
        for pid in PRIORITY_IDS
    )


def map_categories(attrs: dict[str, str], nombre: str) -> list[str]:
    """Nacionales clasicos en 'Canales de Chile'; los demas .cl@ se excluyen."""
    es_chile = ".cl@" in attrs.get("tvg-id", "").lower()
    if es_chile and not is_nacional(attrs):
        # Canales regionales: se excluyen del catalogo.
        return []

    raw = attrs.get("group-title", "")
    parts = [p.strip() for p in raw.split(";") if p.strip()]
    cats: list[str] = []
    if es_chile:
        cats.append("Canales de Chile")
    for part in parts:
        cat = CATEGORY_MAP.get(part) or (part if part in APP_CATEGORIES else None)
        if cat and cat != "Canales de Chile":
            if cat == "Fútbol y Deportes" and not is_allowed_sport(attrs, nombre):
                continue
            if cat not in cats:
                cats.append(cat)
    return cats


def curated_source_categories(canal: Canal) -> list[str]:
    categoria = CATEGORY_SOURCE_CATEGORIES.get(canal.source)
    if categoria:
        return [categoria] if categoria in canal.categorias else []
    if canal.source in CURATED_MIXED_SOURCES:
        return [cat for cat in CURATED_MIXED_CATEGORIES if cat in canal.categorias]
    return []


def is_curated_category_channel(canal: Canal) -> bool:
    """Solo acepta listas curadas para FAST/FTA HTTPS y variantes en español."""
    if not curated_source_categories(canal):
        return False
    if NON_SPANISH_NAME_PATTERN.search(canal.nombre):
        return False
    trusted_urls = bool(canal.urls) and all(
        is_allowed_url(url, allow_http=False) and is_curated_fast_url(url)
        for url in canal.urls
    )
    if not trusted_urls:
        return False
    if canal.source in {"espanol", "pluto"}:
        return True
    if canal.source == "sports" and canal.tvg_id.casefold() == "beinsportsxtra.us@sd":
        return True
    return bool(SPANISH_REGION_PATTERN.search(f"{canal.tvg_id} {canal.nombre}"))


def is_curated_fast_url(url: str) -> bool:
    parsed = urllib.parse.urlsplit(url)
    host = (parsed.hostname or "").lower()
    if host.endswith((".amagi.tv", ".wurl.tv", ".wurl.com", ".otteravision.com")):
        return True
    if host == "jmp2.uk" and parsed.path.startswith("/plu-"):
        return True
    return host == "origin.dpsgo.com"


def is_allowed_sport(attrs: dict[str, str], nombre: str) -> bool:
    key = f"{attrs.get('tvg-id', '')} {nombre}"
    if PAY_TV_PATTERNS.search(key):
        return False
    return bool(ALLOWED_SPORTS.search(key))


def should_exclude(attrs: dict[str, str], nombre: str, url: str) -> str | None:
    combined = f"{attrs.get('tvg-id', '')} {nombre}"
    if not INCLUDE_CHILE and ".cl@" in attrs.get("tvg-id", "").lower():
        return "canal-chileno-omitido"
    if BAD_NAME_PATTERNS.search(combined):
        return "geo-blocked/no-24x7/adulto"
    if PAY_TV_PATTERNS.search(combined) and not re.search(r"(?i)bein sports xtra", combined):
        return "senal-de-pago"
    if not is_allowed_url(url):
        return "url-invalida"
    return None


def parse_playlist(text: str, source: str = "") -> list[Canal]:
    """Parsea un M3U remoto y devuelve canales curados."""
    text = text.lstrip("\ufeff")
    lines = [ln.strip() for ln in text.splitlines()]
    pending: tuple[dict[str, str], str] | None = None
    headers: dict[str, str] = {}
    canales: list[Canal] = []

    urls: list[str] = []

    def flush() -> None:
        nonlocal pending, headers, urls
        if pending is None:
            headers = {}
            urls = []
            return
        attrs, nombre = pending
        tvg_id = attrs.get("tvg-id", "")
        valid = [u for u in urls if is_allowed_url(u) and should_exclude(attrs, nombre, u) is None]
        # Los enlaces verificados reemplazan a los 403/geo-bloqueados de iptv-org
        final_urls = [u for u in PRIORITY_OVERRIDES.get(tvg_id, valid) if is_allowed_url(u)]
        # Hosts de solo geo/404: se descartan para que no queden canales que no pueden reproducirse.
        final_urls = [u for u in final_urls if not is_dead_host_url(u)]
        categorias = map_categories(attrs, nombre)
        if final_urls and categorias and nombre and should_exclude(attrs, nombre, final_urls[0]) is None:
            canales.append(
                Canal(
                    tvg_id=tvg_id,
                    nombre=nombre,
                    logo=attrs.get("tvg-logo", ""),
                    categorias=categorias,
                    urls=final_urls,
                    headers=dict(headers),
                    source=source,
                )
            )
        pending = None
        headers = {}
        urls = []

    for line in lines:
        if not line or line.startswith("#EXTM3U"):
            continue
        if line.startswith("#EXTINF:"):
            flush()
            try:
                pending = parse_extinf(line)
            except ValueError:
                pending = None
            headers = {}
            if pending:
                if pending[0].get("http-user-agent"):
                    headers["User-Agent"] = clean_raw(pending[0]["http-user-agent"], 300)
                if pending[0].get("http-referrer"):
                    headers["Referer"] = clean_raw(pending[0]["http-referrer"], 300)
        elif line.startswith("#KODIPROP:"):
            kv = line[len("#KODIPROP:") :].split("=", 1)
            if len(kv) == 2 and kv[0].startswith("http-"):
                headers[kv[0][5:]] = clean_raw(kv[1], 300)
        elif line.startswith("#"):
            continue
        elif pending is not None:
            urls += [clean_raw(line, 600)]
    flush()
    return canales


def score(canal: Canal) -> tuple:
    """Prioriza HTTPS, metadatos y la variante de FIFA+ para Hispanoamérica."""
    return (
        1 if canal.url.startswith("https://") else 0,
        1 if canal.logo else 0,
        1 if canal.headers else 0,
        1 if canal.source == "chile" else 0,
        1 if canal.tvg_id.casefold() == "fifaplus.uk@hispanicamerica" else 0,
        -len(canal.nombre),
    )


def deduplicate(canales: Iterable[Canal]) -> list[Canal]:
    best: dict[str, Canal] = {}
    for canal in canales:
        key = canal.dedup_key
        if not key:
            continue
        prev = best.get(key)
        if prev is None:
            best[key] = canal
            continue
        primary, secondary = (canal, prev) if score(canal) > score(prev) else (prev, canal)
        categorias = list(dict.fromkeys(primary.categorias + secondary.categorias))
        best[key] = Canal(
            tvg_id=primary.tvg_id,
            nombre=primary.nombre,
            logo=primary.logo or secondary.logo,
            categorias=categorias,
            urls=primary.urls,
            headers=primary.headers or secondary.headers,
            source=primary.source,
        )
    return sorted(best.values(), key=lambda c: (c.categoria, c.nombre.casefold()))


def priority_rank(canal: Canal) -> int:
    key = canal.tvg_id.casefold()
    for idx, pid in enumerate(PRIORITY_IDS):
        if key == pid.casefold() or key.startswith(pid.split("@")[0].casefold() + "@"):
            return idx
    return len(PRIORITY_IDS)


def sort_for_app(canales: list[Canal]) -> list[Canal]:
    """Nacionales clasicos primero, luego el resto."""
    def group(c: Canal) -> int:
        return 0 if "Canales de Chile" in c.categorias else 1

    return sorted(canales, key=lambda c: (group(c), priority_rank(c), c.nombre.casefold()))


def limit_by_category(canales: list[Canal], limits: dict[str, int]) -> list[Canal]:
    counts = Counter()
    ordered = sort_for_app(canales)
    out = []
    # 1) Nacionales clasicos siempre incluidos y al frente
    for canal in ordered:
        if "Canales de Chile" in canal.categorias:
            out.append(canal)
            for c in canal.categorias:
                counts[c] += 1
    # 2) Contenido complementario solo por categorias con limite definido
    for canal in ordered:
        if "Canales de Chile" in canal.categorias:
            continue
        # Solo se admiten canales cuyas categorias esten todas dentro de los limites
        if not all(cat in limits for cat in canal.categorias):
            continue
        for cat in canal.categorias:
            if counts[cat] < limits[cat]:
                out.append(canal)
                for c in canal.categorias:
                    counts[c] += 1
                break
    return sort_for_app(out)


def render_m3u(canales: list[Canal]) -> str:
    lines = ["#EXTM3U"]
    for canal in canales:
        if canal.headers:
            for k, v in canal.headers.items():
                lines.append(f"#KODIPROP:http-{clean_raw(k.lower(), 40)}={clean_raw(v, 300)}")
        lines.append(f"#EXTGRP:{canal.categoria}")
        attrs = [f'tvg-id="{clean_raw(canal.tvg_id)}"' if canal.tvg_id else ""]
        if canal.logo and is_allowed_url(canal.logo):
            attrs.append(f'tvg-logo="{clean_raw(canal.logo, 400)}"')
        attrs.append(f'group-title="{";".join(clean_attr(c) for c in canal.categorias)}"')
        lines.append(f"#EXTINF:-1 {' '.join(a for a in attrs if a)},{clean_attr(canal.nombre, 120)}")
        for u in canal.urls:
            lines.append(clean_raw(u, 600))
    return "\n".join(lines) + "\n"


def http_hosts(canales: Iterable[Canal]) -> list[str]:
    hosts = set()
    for canal in canales:
        for url in canal.urls:
            if url.startswith("http://"):
                host = urllib.parse.urlsplit(url).hostname
                if host:
                    hosts.add(host)
    return sorted(hosts)


def render_network_security_config(hosts: Iterable[str]) -> str:
    """Genera un whitelist de cleartext acotado a los hosts HTTP de la lista curada."""
    domains = "\n".join(
        f"        <domain includeSubdomains=\"false\">{html.escape(h, quote=True)}</domain>"
        for h in sorted(set(hosts))
        if h and not any(c in h for c in '<>&"\'')
    )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<network-security-config>\n"
        '    <base-config cleartextTrafficPermitted="false" />\n'
        '    <domain-config cleartextTrafficPermitted="true">\n'
        f"{domains}\n"
        "    </domain-config>\n"
        '    <debug-overrides cleartextTrafficPermitted="true" />\n'
        "</network-security-config>\n"
    )


def download(url: str) -> str:
    if not is_allowed_url(url, allow_http=False):
        raise ValueError(f"Fuente no HTTPS o invalida: {url}")
    req = urllib.request.Request(url, headers={"User-Agent": "MiTV-PlaylistGenerator/1.0"})
    with urllib.request.urlopen(req, timeout=REQUEST_TIMEOUT) as resp:
        ctype = resp.headers.get("Content-Type", "")
        if "text" not in ctype and "mpegurl" not in ctype and "octet-stream" not in ctype:
            raise ValueError(f"Content-Type inesperado ({ctype}) para {url}")
        raw = resp.read(MAX_DOWNLOAD_BYTES + 1)
        if len(raw) > MAX_DOWNLOAD_BYTES:
            raise ValueError(f"Fuente demasiado grande: {url}")
    return raw.decode("utf-8", errors="replace")


def generate(sources: dict[str, str]) -> tuple[str, dict]:
    base_channels = []
    category_channels = []
    for name, url in sources.items():
        text = download(url)
        canales = parse_playlist(text, source=name)
        target_category = CATEGORY_SOURCE_CATEGORIES.get(name)
        if target_category or name in CATEGORY_ONLY_MIXED_SOURCES:
            canales = [canal for canal in canales if is_curated_category_channel(canal)]
            for canal in canales:
                canal.categorias = curated_source_categories(canal)
            category_channels.extend(canales)
        elif name in CURATED_MIXED_SOURCES:
            for canal in canales:
                categorias = curated_source_categories(canal)
                if categorias and is_curated_category_channel(canal):
                    category_channels.append(replace(canal, categorias=categorias))
                categorias_base = [
                    categoria
                    for categoria in canal.categorias
                    if categoria not in CURATED_MIXED_CATEGORIES
                ]
                if categorias_base:
                    base_channels.append(replace(canal, categorias=categorias_base))
        else:
            base_channels.extend(canales)

    base = limit_by_category(
        deduplicate(base_channels),
        {
            "Canales de Chile": 20,
            "Monitos": 25,
            "Fútbol y Deportes": 15,
            "Películas": 25,
            "Series": 12,
        },
    )
    additions = limit_by_category(
        deduplicate(category_channels),
        {
            "Monitos": 10,
            "Fútbol y Deportes": 15,
            "Películas": 40,
            "Series": 30,
            "Música": 20,
        },
    )
    final = sort_for_app(deduplicate(base + additions))
    m3u = render_m3u(final)
    meta = {
        "generatedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "sources": sources,
        "counts": dict(Counter(cat for c in final for cat in c.categorias)),
        "total": len(final),
        "sha256": hashlib.sha256(m3u.encode("utf-8")).hexdigest(),
    }
    return m3u, meta


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parent / "canales.m3u")
    parser.add_argument("--config", type=Path, default=Path(__file__).resolve().parent / "config.json")
    parser.add_argument(
        "--playlist-url",
        default="https://raw.githubusercontent.com/Chihector/mi-tv-chile/main/content/canales.m3u",
    )
    parser.add_argument("--ns-config", type=Path, help="Ruta donde escribir network_security_config.xml")
    parser.add_argument("--omit-chile", action="store_true", help="Omitir todos los canales chilenos")
    args = parser.parse_args()
    global INCLUDE_CHILE
    INCLUDE_CHILE = not args.omit_chile

    m3u, meta = generate(SOURCES)
    args.out.write_text(m3u, encoding="utf-8")
    if args.ns_config:
        canales = parse_playlist(m3u)
        args.ns_config.parent.mkdir(parents=True, exist_ok=True)
        args.ns_config.write_text(render_network_security_config(http_hosts(canales)), encoding="utf-8")
    config = {
        "playlistUrl": args.playlist_url,
        "refreshIntervalMin": 30,
        "defaultHeaders": {
            "User-Agent": "Mozilla/5.0 (Linux; Android 14; MiTV)",
        },
        "categories": list(APP_CATEGORY_ORDER),
        "generator": meta,
    }
    args.config.write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"OK: {meta['total']} canales -> {args.out}")
    print("Por categoria:", ", ".join(f"{k}={v}" for k, v in sorted(meta['counts'].items())))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (urllib.error.URLError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
