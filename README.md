# Mi TV Chile — App IPTV para Android TV y Celular

APK único en **Kotlin + Jetpack Compose** con catálogo en español (*Canales de Chile, Monitos, Fútbol y Deportes, Películas, Series, Música*) y reproductor **Media3/ExoPlayer** con calidad adaptativa cuando el canal ofrece HLS multi-variante.

Repo público: **https://github.com/Chihector/mi-tv-chile** · Lista: `https://raw.githubusercontent.com/Chihector/mi-tv-chile/main/content/canales.m3u`

> **Actualizaciones:** la app puede recargar canales manualmente y buscar nuevas versiones en GitHub Releases. Las actualizaciones del APK requieren confirmación del instalador de Android. `.github/workflows/refresh-playlist.yml` regenera la lista cada **6 horas**.

## Estructura rápida

- `content/generate_playlist.py` — genera `canales.m3u`, `config.json` y `network_security_config.xml` desde iptv-org y una lista hispano-latina, filtrando señales de pago, geo-bloqueadas, adultas y canales no localizados.
- `android/` — proyecto Android Studio (Gradle 9.6, AGP 9.4.1, compileSdk 37.2, Media3 1.11.2).
- `arquitectura_y_guia_de_ejecucion_app_iptv.md` — guía técnica completa.

## 1. Regenerar la lista de canales

```bash
python content/generate_playlist.py --ns-config android/app/src/main/res/xml/network_security_config.xml
python content/generate_assets.py   # solo si quieres regenerar iconos/banner
```

Salida actual: **125 canales**; *Canales de Chile* (11), *Monitos* (35), *Fútbol y Deportes* (3), *Películas* (40), *Series* (30) y *Música* (10), además de General, Noticias y Documentales. Un canal puede estar en más de una categoría. Se conservan canales gratuitos de Pluto TV y fuentes en español; el contenido añadido exige hosts FAST/FTA reconocidos y se prioriza Latinoamérica/Chile.

Para que la app se actualice sin recompilar, sube `content/canales.m3u` y `content/config.json` a tu repositorio de GitHub.

## 2. URL remota configurada

La app ya apunta a `https://raw.githubusercontent.com/Chihector/mi-tv-chile/main/content/config.json` (y `config.json` apunta a `content/canales.m3u` del mismo repo). Para usar otro repo, compila con:

```bash
cd android
./gradlew assembleDebug -PconfigUrl=https://raw.githubusercontent.com/TU_USUARIO/TU_REPO/main/content/config.json
```

Si no hay red, la app usa el `canales.m3u` incluido en `assets/`.

## 3. Compilar y probar

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:assembleRelease      # APK optimizado con R8 (firmar antes de distribuir)
```

APKs: `android/app/build/outputs/apk/debug/app-debug.apk` y `.../release/app-release-unsigned.apk`.

Instalación por ADB (celular o TV con depuración de red activa):

```bash
adb devices
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
# En TV: adb connect 192.168.1.45:5555
```

## 4. Pruebas automatizadas

```bash
PYTHONIOENCODING=utf-8 python3 -m unittest discover -s content/tests -v   # 19 pruebas
cd android && ./gradlew :app:testDebugUnitTest                            # 13 pruebas Kotlin
```

> [!NOTE]
> Si Gradle falla al lanzar los tests con `Could not find or load main class`, revisa que tu `PATH` no contenga comillas sobrantes (en este entorno había una entrada `GitHub CLI":` que se sanea antes de ejecutar `./gradlew`).

## 5. Publicar y actualizar la APK

La app consulta GitHub Releases y espera un asset llamado `mi-tv-chile.apk`. El workflow `release-android.yml` crea ese release al subir un tag que coincida con `versionName` (ahora `v1.1.0`) y firma con la configuración privada.

Esta versión usa una **clave nueva**. Para el primer cambio desde el APK público `v1.0`, Android exige desinstalar la instalación anterior e instalar `mi-tv-chile.apk` de `v1.1.0`; después, las versiones futuras deben conservar esta clave y aumentar `versionCode`/`versionName`. La desinstalación puede borrar los datos locales de la app.

La clave y `android/key.properties` son locales e ignorados por Git. Consérvalos con una copia de seguridad segura. Para habilitar el workflow, guarda en GitHub Actions los secretos `MITV_KEYSTORE_BASE64`, `MITV_KEYSTORE_PASSWORD`, `MITV_KEY_ALIAS` y `MITV_KEY_PASSWORD`. No subas el keystore ni pegues contraseñas en commits o issues. Android pide confirmar la instalación cuando la app detecta un release nuevo.

## Seguridad y legalidad

- HTTPS por defecto; HTTP solo para los hosts concretos listados en `network_security_config.xml` (generado automáticamente).
- Validación de URLs y cabeceras, saneamiento anti-inyección M3U, límites de descarga y sin credenciales embebidas.
- El generador excluye señales de pago redistribuidas y contenido adulto; usa únicamente fuentes que tengas autorización a reproducir.
