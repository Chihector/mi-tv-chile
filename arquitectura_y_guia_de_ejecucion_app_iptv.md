# App IPTV Multiplataforma (Android TV y Celular Android)

> Guía de arquitectura, implementación y ejecución · Proyecto funcional · Actualizada diciembre 2026

Aplicación nativa en **Kotlin + Jetpack Compose** que reproduce canales nacionales e internacionales desde una lista remota `.m3u`, con un único APK para **Android TV (control remoto)** y **celulares/tablets Android (pantalla táctil)**. La lista se genera y publica en la nube, así que cambiar un enlace **no requiere recompilar ni reinstalar** la app.

> [!NOTE]
> **Alcance:** esta guía es técnica. La redistribución o reproducción de señales de terceros puede requerir autorización de sus titulares. El generador excluye señales de pago redistribuidas y se limita a fuentes free-to-air / FAST / oficiales; usa únicamente fuentes sobre las que tengas derechos o licencia.

---

## Índice

1. [Alcance, decisiones y límites reales](#1-alcance-decisiones-y-límites-reales)
2. [Arquitectura y estructura real del proyecto](#2-arquitectura-y-estructura-real-del-proyecto)
3. [Compatibilidad dual: Android TV + Celular](#3-compatibilidad-dual-android-tv--celular)
4. [Reproducción y calidad adaptativa (ABR)](#4-reproducción-y-calidad-adaptativa-abr)
5. [Fuentes, generador y configuración](#5-fuentes-generador-y-configuración)
6. [Fases ejecutadas y verificación](#6-fases-ejecutadas-y-verificación)
7. [Pruebas y despliegue en tus dispositivos](#7-pruebas-y-despliegue-en-tus-dispositivos)
8. [Seguridad y solución de problemas](#8-seguridad-y-solución-de-problemas)
9. [Checklist y siguientes mejoras](#9-checklist-y-siguientes-mejoras)

---

## 1. Alcance, decisiones y límites reales

| Decisión | Elección | Por qué |
| --- | --- | --- |
| Plataforma | Un solo módulo `:app`, Kotlin + Compose | Evita duplicar catálogo, red y reproductor |
| Reproductor | **Media3 / ExoPlayer** (`1.11.2`) | HLS, ABR, reintentos y ciclo de vida robustos |
| Contenido | `content/generate_playlist.py` → `canales.m3u` propio | Lista curada, en español, con categorías fijas |
| Navegación | UI adaptativa según `UiModeManager` | D-Pad en TV, táctil en celular |
| Transporte | **HTTPS por defecto**; HTTP solo para hosts autorizados | minimiza tráfico en claro |

```mermaid
flowchart LR
    A[iptv-org: cl.m3u + spa.m3u + us_pluto.m3u] -->|generate_playlist.py| B[canales.m3u + config.json<br/>+ network_security_config.xml]
    B -->|GitHub Raw / CDN| C[M3uRepository<br/>OkHttp + caché + fallback assets]
    C -->|State / lista| D[HomeScreen · Compose<br/>pestañas + búsqueda]
    D -->|UiModeManager| E[TV: foco D-Pad / Móvil: táctil]
    D -->|Canal + cabeceras| F[PlayerScreen · ExoPlayer]
    F -->|HLS / IP directa| G[Stream del canal]
    F -.->|ABR: hasta 4K si la fuente lo ofrece| F
```

### ⚠️ Límite importante sobre la "calidad adaptativa"

ExoPlayer **solo puede subir o bajar la calidad automáticamente (ABR)** si el enlace es un **master playlist `.m3u8`** con varias variantes (360p, 480p, 720p, 1080p con distintos bitrates).

- ✅ **Master HLS con varias variantes** → ABR real y fluido.
- ❌ **`.m3u8` de una sola variante, stream directo o IP** → no existe cambio de calidad posible; solo se puede amortiguar o fallar.

La app permite la resolución y bitrate de la fuente; ExoPlayer usa ABR para bajar o subir entre variantes según el ancho de banda disponible.

---

## 2. Arquitectura y estructura real del proyecto

```text
.
├── arquitectura_y_guia_de_ejecucion_app_iptv.md
├── README.md
├── .gitignore
├── content/
│   ├── generate_playlist.py          # descarga, filtra, deduplica y genera M3U + config + NS config
│   ├── generate_assets.py            # genera iconos y banner PNG
│   ├── canales.m3u                   # 125 canales curados (salida)
│   ├── config.json                   # URL del playlist, intervalo y cabeceras (salida)
│   └── tests/test_generate_playlist.py
└── android/
    ├── gradlew / gradle/wrapper/     # Gradle 9.6.0
    ├── gradle/libs.versions.toml     # versiones centralizadas
    └── app/src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/cl/ejemplo/mitv/
        │   │   ├── MainActivity.kt
        │   │   ├── data/{Canal,M3uParser,RemoteConfigParser,M3uRepository,NetworkMonitor}.kt
        │   │   ├── ui/{Theme,HomeScreen,PlayerScreen}.kt
        │   │   └── util/DeviceMode.kt
        │   ├── assets/{canales.m3u,config.json}   # fallback offline dentro del APK
        │   └── res/xml/network_security_config.xml # generado por el script
        └── test/java/cl/ejemplo/mitv/M3uParserTest.kt
```

**Stack verificado (diciembre 2026):** Android Studio Quail 4+ · **AGP 9.4.1** (Kotlin integrado, ya no usa `org.jetbrains.kotlin.android`) · **Gradle 9.6.0** · **JDK 17+** · `compileSdk 37.2` · `targetSdk 36` · `minSdk 26` · **Media3 1.11.2** · **Compose BOM 2026.12.00** · **OkHttp 5.5.1** · Coil 2.7.0 · Coroutines 1.11.0 · tv-material 1.1.0.

---

## 3. Compatibilidad dual: Android TV + Celular

### 3.1 `AndroidManifest.xml`

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

<uses-feature android:name="android.hardware.touchscreen" android:required="false" />
<uses-feature android:name="android.software.leanback" android:required="false" />
<uses-feature android:name="android.hardware.wifi" android:required="false" />

<application
    android:banner="@drawable/tv_banner"
    android:networkSecurityConfig="@xml/network_security_config"
    ... >
    <activity android:name=".MainActivity" android:exported="true"
        android:configChanges="orientation|screenSize|screenLayout|keyboardHidden|uiMode">
        <intent-filter> <!-- LAUNCHER --> ... </intent-filter>
        <intent-filter> <!-- LEANBACK_LAUNCHER --> ... </intent-filter>
    </activity>
</application>
```

`android:banner` es **obligatorio** para aparecer en el launcher de Android TV (PNG 320 × 180 en `res/drawable-nodpi/`).

### 3.2 Tráfico HTTP sin SSL, acotado y generado

`content/generate_playlist.py --ns-config android/app/src/main/res/xml/network_security_config.xml` genera un whitelist **solo con los hosts HTTP presentes en tu lista curada**:

```xml
<network-security-config>
    <base-config cleartextTrafficPermitted="false" />
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">138.59.177.78</domain>
        <!-- ... resto de hosts HTTP de la lista ... -->
    </domain-config>
    <debug-overrides cleartextTrafficPermitted="true" />
</network-security-config>
```

Si editas la lista a mano, vuelve a ejecutar el generador para mantener el whitelist sincronizado. Lo recomendable sigue siendo migrar canales a HTTPS.

### 3.3 Detección e interfaz adaptativa (`util/DeviceMode.kt`, `ui/HomeScreen.kt`)

```kotlin
fun isTv(context: Context): Boolean {
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}
```

| Aspecto | Celular / Tablet | Android TV |
| --- | --- | --- |
| Grilla | 2 columnas, scroll táctil | 4 columnas, foco D-Pad |
| Foco | No aplica | `focusable()` + `FocusRequester` + `rememberSaveable` + `key = { canal.id }` |
| Márgenes | 12 dp | *Overscan*: 48 dp |
| Orientación | Horizontal solo al reproducir | Sin rotación |
| Librería | Material 3 | `androidx.tv:tv-material` (disponible para componentes TV) |

---

## 4. Reproducción y calidad adaptativa (ABR)

### 4.1 Dependencias y configuración del build

`android/gradle/libs.versions.toml` fija las versiones; `android/app/build.gradle.kts` aplica `com.android.application` + `org.jetbrains.kotlin.plugin.compose` (AGP 9 compila Kotlin directamente). `android/app/lint.xml` registra el opt-in de `androidx.media3.common.util.UnstableApi`, exigido por Lint al usar `OkHttpDataSource` y `DefaultLoadErrorHandlingPolicy`.

`BuildConfig.DEFAULT_CONFIG_URL` apunta a la URL Raw de tu `config.json`; puedes sobreescribirla al compilar:

```bash
./gradlew assembleDebug -PconfigUrl=https://raw.githubusercontent.com/Chihector/mi-tv-chile/main/content/config.json
```

### 4.2 Cabeceras HTTP (`ui/PlayerScreen.kt`)

`OkHttpDataSource.Factory(okHttp).setDefaultRequestProperties(defaultHeaders + canal.headers)` envía `User-Agent`/`Referer` tanto al master playlist como a los segmentos. Las cabeceras por canal provienen de `#KODIPROP:http-*` o de atributos `http-user-agent`/`http-referrer` dentro de `#EXTINF`, y las globales de `config.json` (lista blanca de nombres de cabecera en `RemoteConfigParser`).

### 4.3 Tope de calidad según red (`data/NetworkMonitor.kt`)

```kotlin
fun trackParamsFor(context: Context): TrackSelectionParameters =
    TrackSelectionParameters.Builder()
        .setMaxVideoSize(Int.MAX_VALUE, if (isOnCellular(context)) 720 else 1080)
        .setMaxVideoBitrate(if (isOnCellular(context)) 2_500_000 else Int.MAX_VALUE)
        .build()
```

> En Media3 1.11.2 el método es `setMaxVideoSize(width, height)` (no `setMaxVideoHeight`) y `Builder()` no recibe `Context`.

### 4.4 `PlayerScreen` con ciclo de vida y respaldo

- `DefaultLoadErrorHandlingPolicy(3)` para reintentos ante cortes breves.
- Si un canal tiene varias URLs, `Player.Listener.onPlayerError` avanza a la siguiente; si todas fallan, muestra pantalla de error con **Reintentar** y **Volver**.
- `FLAG_KEEP_SCREEN_ON` se restaura en `onDispose`; el reproductor respeta la orientación y tamaño de ventana del dispositivo.
- `player.release()` en `DisposableEffect` al salir o cambiar de canal.
- `BackHandler` importado desde `androidx.activity.compose.BackHandler`.

---

## 5. Fuentes, generador y configuración

### 5.1 Fuentes reales utilizadas (iptv-org, en español)

| Fuente | URL | Uso |
| --- | --- | --- |
| Chile | `https://iptv-org.github.io/iptv/locales/es/countries/cl.m3u` | Canal 13, Chilevisión, Mega, 24 Horas, señales regionales |
| Español | `https://iptv-org.github.io/iptv/locales/es/languages/spa.m3u` | Cine, animación, deportes y noticias en español |
| Deportes | `https://iptv-org.github.io/iptv/categories/sports.m3u` | Señales FAST gratuitas con host verificado; prioriza Latinoamérica y conserva beIN XTRA |
| Pluto TV (FAST oficial) | `https://iptv-org.github.io/iptv/locales/es/sources/us_pluto.m3u` | *Cine en español*, *Cine Adrenalina*, *Cine Terror*, *Nickelodeon en español*, *Bob Esponja*, *Avatar* |
| Animation, Movies y Music | `https://iptv-org.github.io/iptv/categories/{animation,movies,music}.m3u` | Complementos filtrados a variantes en español y hosts HTTPS FAST/FTA reconocidos |

El generador **excluye**: canales `[Geo-blocked]`, `[Not 24/7]`, contenido adulto y señales de pago o no verificadas (*ESPN, Fox Sports, DSports, TNT Sports, DAZN, Movistar+, El Canal del Fútbol…*). Para Fútbol y Deportes conserva señales FAST gratuitas verificadas: **FIFA+ Hispanoamérica**, **beIN SPORTS XTRA** y **beIN SPORTS XTRA en Español**.

**Categorías de la app** (un canal puede pertenecer a varias; `group-title` usa `;`):

`Canales de Chile` (11 nacionales clásicos, en este orden: **TVN, ChileVisión, Mega, Canal 13, La Red, TV+, 24 Horas, T13, TV Chile, ADN TV, Mega 2**) · `Monitos` · `Fútbol y Deportes` · `Películas` · `Series` · `Música`.

Resultado actual: **125 canales** (Canales de Chile 11, Monitos 35, Fútbol y Deportes 3, Películas 40, Series 30, Música 10, además de General, Noticias y Documentales; un canal puede estar en más de una categoría). Se conservan canales FAST gratuitos de Pluto TV y fuentes en español; las nuevas incorporaciones se limitan a hosts reconocidos y se prioriza Latinoamérica/Chile. Las señales redistribuidas, adultas, geo-bloqueadas y los canales regionales chilenos no nacionales se excluyen.

### 5.2 Generador y parser

`python content/generate_playlist.py --ns-config android/app/src/main/res/xml/network_security_config.xml`:

1. Descarga las 9 fuentes por **HTTPS** con timeout y límite de 12 MB; las listas globales de categorías pasan filtros adicionales de host FAST/FTA y región española/latinoamericana.
2. Parsea `#EXTINF` con la **primera coma fuera de comillas** (soporta nombres con comas), BOM/CRLF, `#EXTGRP`, `#KODIPROP`, `http-user-agent`/`http-referrer` y URLs de respaldo.
3. Sanea atributos contra **inyección de líneas M3U** (CR/LF/comillas), valida esquema `http/https` y rechaza credenciales embebidas.
4. Mapea categorías, deduplica prefiriendo HTTPS + logo, aplica topes por categoría y escribe `canales.m3u`, `config.json` y `network_security_config.xml`.

En la app, `data/M3uParser.kt` implementa la misma lógica de lectura, y `data/M3uRepository.kt` descarga con OkHttp + caché de 10 MB, cache-busting por intervalo, modo `FORCE_CACHE` sin red y **fallback al `canales.m3u` empaquetado en `assets/`**.

### 5.3 `config.json` remoto

```json
{
  "playlistUrl": "https://raw.githubusercontent.com/Chihector/mi-tv-chile/main/content/canales.m3u",
  "refreshIntervalMin": 30,
  "defaultHeaders": { "User-Agent": "Mozilla/5.0 (Linux; Android 14; MiTV)" },
  "categories": ["Canales de Chile", "Monitos", "Fútbol y Deportes", "Películas", "Series", "Música"],
  "generator": { "generatedAt": "...", "counts": {}, "total": 125, "sha256": "..." }
}
```

Repo público: `https://github.com/Chihector/mi-tv-chile`. `RemoteConfigParser` exige HTTPS y filtra los nombres de cabecera permitidos.

### 5.4 Actualización sin intervención (`refresh-playlist.yml`)

`.github/workflows/refresh-playlist.yml` se ejecuta **cada 6 horas** (cron `0 */6 * * *`, también disparable a mano): ejecuta los tests, regenera `canales.m3u`, `config.json` y `network_security_config.xml`, y hace commit/push **solo si hubo cambios útiles**.

Cadena completa sin mantenimiento manual:

```text
iptv-org cambia un enlace → GitHub Actions (≤6 h) → push a main →
app descarga config.json + canales.m3u al abrir / cada 30 min → canal actualizado
```

Esto actualiza **el contenido**, no el código Kotlin: si cambiamos la app habrá que instalar un APK nuevo.

### 5.5 Publicar una APK firmada

`.github/workflows/release-android.yml` construye la APK y la publica como `mi-tv-chile.apk` al subir un tag `v*` que coincida con `versionName`. Requiere los secretos de GitHub Actions `MITV_KEYSTORE_BASE64`, `MITV_KEYSTORE_PASSWORD`, `MITV_KEY_ALIAS` y `MITV_KEY_PASSWORD`. La clave local vive en `android/mitv-release-v1.1.jks` y `android/key.properties`; ambos se excluyen de Git y deben guardarse con respaldo seguro.

La transición de `v1.0` usa una clave nueva, así que primero hay que desinstalar la versión anterior e instalar `v1.1.0`; después, todas las APK futuras deben conservar la nueva clave y subir `versionCode`.

---

## 6. Fases ejecutadas y verificación

| Fase | Entregable | Verificación ejecutada |
| --- | --- | --- |
| **0. Contenido** | `generate_playlist.py`, `canales.m3u`, `config.json`, `network_security_config.xml`, assets PNG | `python -m unittest discover -s content/tests -v` → **19/19 OK**; generación real → 125 canales |
| **1. Datos** | `Canal`, `M3uParser`, `RemoteConfigParser`, `M3uRepository`, `NetworkMonitor`, `DeviceMode` | `./gradlew :app:testDebugUnitTest` → **13/13 OK** |
| **2. Catálogo** | `HomeScreen`, `ChannelCard`, `Theme`, `MainActivity` | Compilación + lint sin errores |
| **3. Reproductor** | `PlayerScreen` con cabeceras, tope por red, respaldo y `release()` | `assembleDebug` + unit tests |
| **4. Seguridad** | Whitelist cleartext, validación de URLs/cabeceras, OSV, Lint | OSV.dev: **0 CVEs** en deps fijadas; `lintDebug` → **0 errores** |
| **5. Build** | `app-debug.apk` (19 MB) y `app-release-unsigned.apk` (2,4 MB con R8) | `aapt2 dump badging`: LAUNCHER + LEANBACK_LAUNCHER + banner + features `required=false` |

**Correcciones detectadas por las pruebas durante la ejecución:** parser tomaba la última coma en vez de la primera; categorías chilenas sobrescribían Películas/Monitos (se pasó a categorías múltiples); `group-title` propio no era idempotente al reparsear; `ExoPlayer.Builder` no tiene `setTrackSelectorParameters`; `setMaxVideoHeight` no existe en Media3 1.11.2 (`setMaxVideoSize`); AGP 9 elimina el plugin `kotlin.android` y `kotlinOptions`; Lint exige opt-in de `UnstableApi` vía `lint.xml`; `PATH` del entorno tenía una comilla sobrante que rompía el worker de pruebas de Gradle.

---

## 7. Pruebas y despliegue en tus dispositivos

### 7.1 Celular Android

1. *Ajustes > Acerca del teléfono* → 7 toques en **Número de compilación**.
2. Activar **Depuración por USB** (o inalámbrica: `adb pair IP:puerto` y `adb connect IP:5555`).
3. `adb install -r android/app/build/outputs/apk/debug/app-debug.apk` o **Run (▶)** en Android Studio.

### 7.2 Android TV / TV Box

1. *Configuración > Preferencias del dispositivo > Información* → 7 toques en **Compilación**.
2. Activar **Depuración de red (ADB)** y anotar la IP.

```bash
adb connect 192.168.1.45:5555
adb -s 192.168.1.45:5555 install -r app-debug.apk
```

> En esta máquina **no hay dispositivos ADB conectados** (`adb devices` vacío), así que la instalación y la reproducción en hardware físico quedan pendientes de tu prueba.

### 7.3 APK de producción firmado

```bash
keytool -genkeypair -v -keystore mitv.jks -keyalg RSA -keysize 2048 -validity 10000 -alias mitv
# Configura signingConfigs.release en app/build.gradle.kts con mitv.jks
./gradlew assembleRelease
```

Para instalar fuera de Play Store habilita **Instalar aplicaciones desconocidas** (explorador o *Send Files to TV*). Si publicas en Play para TV: banner 320 × 180 y capturas 1280 × 720.

---

## 8. Seguridad y solución de problemas

**Controles implementados:** HTTPS obligatorio para URL de configuración y descarga de listas; whitelist de cleartext generada desde la propia lista; saneamiento anti-inyección M3U; validación `java.net.URI` (sin `file:`, `javascript:`, credenciales `@`, caracteres de control); lista blanca de cabeceras HTTP desde `config.json`; límites de tamaño y timeouts; sin WebView ni almacenamiento de secrets; R8/minify en release; 0 CVEs conocidos en OSV.dev para las versiones fijadas.

| Síntoma | Causa probable | Solución |
| --- | --- | --- |
| `Cleartext HTTP traffic ... not permitted` | Host HTTP añadido a la lista sin regenerar el XML | Ejecutar `generate_playlist.py --ns-config ...` o migrar a HTTPS |
| `403 / 401` en un canal | Falta `User-Agent`/`Referer` o token caducado | Probar con `curl`; actualizar `#KODIPROP` en la lista |
| El canal no cambia de calidad | Stream único, no master HLS | No hay ABR posible; buscar `master.m3u8` |
| En TV las flechas no mueven el foco | Tarjeta no enfocable o foco perdido al recargar | `focusable()` + `focusRequester()` + `key` estable + `rememberSaveable` |
| La app no aparece en el launcher de TV | Falta `LEANBACK_LAUNCHER` o banner | Verificar manifiesto y `res/drawable-nodpi/tv_banner.png` |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Distinta clave de firma | En la transición v1.0, desinstalar la versión anterior; luego conservar la nueva clave |
| `adb connect` no conecta | Otra red, firewall o ADB de red apagado | Mismo Wi-Fi, puerto `5555`, `adb pair` en Android 11+ |
| Tests Gradle fallan con `Could not find or load main class` | `PATH` con comillas mal formadas | Sanear `PATH` antes de invocar `./gradlew` |

---

## 9. Checklist y siguientes mejoras

**Verificado automáticamente:**

- [x] `canales.m3u` (125 canales, 11 nacionales al frente) y `config.json` generados y parseables
- [x] Manifiesto dual + banner + `network_security_config.xml` acotado
- [x] Catálogo con pestañas, búsqueda, logos y foco D-Pad persistente
- [x] Reproductor con cabeceras, tope por red, respaldo de URL y `release()`
- [x] 19 tests Python + 13 tests Kotlin + `lintDebug` + `assembleDebug`

**Pendiente de tu entorno:**

- [x] Repo público `Chihector/mi-tv-chile` + GitHub Actions cada 6 h y APK apuntando a la URL real
- [ ] Probar instalación y reproducción en **celular y TV físicos**
- [ ] Crear `mitv.jks`, configurar firma release y generar APK firmado

**Siguiente nivel:** EPG XMLTV · favoritos con `DataStore` · Picture-in-Picture y Cast · caché de logos con Coil/OkHttp Cache · registro local de canales fallidos para curar la lista.
