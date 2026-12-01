# Compilar Open Maps

Open Maps se compila sin Gradle ni Android Studio, con una cadena corta:

```
aapt2 (recursos) → javac (Java 8) → D8 (dex) → alinear → apksig (firma v1 + v2 + v3)
```

## Requisitos

- Linux, con `curl`, `unzip`, `tar` con soporte xz, `zip`, `git` y `python3`
- Java 17 o posterior (JDK, con `javac` y `keytool`)

## Pasos

```sh
tools/setup.sh    # solo la primera vez
./test.sh
./build.sh
```

| Paso | Qué hace |
|---|---|
| `tools/setup.sh` | Descarga en `tools/bin`: `android.jar` y `api-versions.xml` (API 33, del SDK que publica AndroidIDE), `aapt2` (de apktool 2.11.1) y `jadx-all.jar` (jadx 1.5.1, que incluye D8 y apksig). Son unos 230 MB de descarga. Después llama a `tools/mapsforge.sh` |
| `tools/mapsforge.sh` | Descarga el código de Mapsforge (commit fijo `f136dce`) y AndroidSVG (`Release_1.4`), los compila con `javac` en `tools/bin/mapsforge.jar` y copia a `tools/bin/mapsforge-assets/` el tema «default» con solo los símbolos que usa |
| `./test.sh` | Corre las 114 pruebas de la lógica en Java puro, sin Android |
| `./build.sh` | Deja el APK firmado en `out/OpenMaps.apk` y su suma en `out/SHA256SUMS.txt` |

Si ya tienes esas herramientas, indícalas con `TOOLS`, `ANDROID_JAR`, `AAPT2`, `JADX_JAR`, `MAPSFORGE_JAR` o `MAPSFORGE_ASSETS`.

`build.sh` añade al APK el código de `mapsforge.jar` (en el mismo `classes.dex`) y junta `assets/` con el tema del mapa sin conexión.

## Comprobar la compatibilidad con Android 8.0

Se compila contra la API 33, pero la app no debe llamar a nada posterior a la API 26:

```sh
python3 tools/apicheck.py tools/bin/api-versions.xml out/build/classes 26
```

Revisa cada referencia del código a clases y métodos de la plataforma, incluidas las heredadas. Si alguna es más nueva, la muestra como «NO DISPONIBLE».

Para revisar también Mapsforge, extrae `tools/bin/mapsforge.jar` en una carpeta y pásala en lugar de `out/build/classes`. Marca dos falsos positivos: `LineBreaker` (Android 10) se usa solo tras comprobar `Build.VERSION.SDK_INT`, y `StringBuilder.setLength` sí existe (es heredado).

## Firma

`build.sh` firma con `keystore/release.p12`, que **no se publica**. La contraseña se toma de `KEYSTORE_PASSWORD`; si no está definida, se usa la de `build.sh`. Si el archivo no existe, `build.sh` crea una clave nueva.

Android solo instala una actualización firmada con la misma clave. Un APK compilado con tu propia clave no se instala encima del publicado: hay que desinstalar antes, y eso borra los lugares guardados.

Para comprobar que un APK es el publicado, compara su certificado con el del README:

```sh
keytool -printcert -jarfile descargas/OpenMaps.apk | grep SHA256
```

## Publicar una versión

1. Cambia `VERSION` y `VERSION_CODE` en `src/com/webgdl/mapa/BuildInfo.java` (el número de versión solo puede subir).
2. Anota los cambios en `CHANGELOG.md`.
3. Ejecuta `./test.sh && ./build.sh`.
4. Copia `out/OpenMaps.apk` a `descargas/` y regenera la suma: `(cd descargas && sha256sum OpenMaps.apk > SHA256SUMS.txt)`.
5. Actualiza en el README la versión, el tamaño y el SHA-256.

El enlace `https://github.com/web-gdl/openmaps/raw/main/descargas/OpenMaps.apk` siempre sirve el archivo de la rama `main`. GitHub puede tardar unos minutos en servir la versión nueva.

## Estructura

```
AndroidManifest.xml         permisos, actividad, servicio y enlaces geo:
build.sh  test.sh           compilación y pruebas
src/com/webgdl/mapa/
  App.java                  arranque: caché de mapas, GPS, voz, navegación y Mis lugares
  MainActivity.java         toda la interfaz (hecha en código, sin layouts XML)
  MapView.java              dibujo del mapa, gestos, ruta, marcadores y modo noche
  TileStore.java            imágenes del mapa: memoria → disco → red
  LocationSource.java       GPS en un hilo propio
  NavEngine.java            navegación en curso (sigue con la pantalla en otra app)
  NavService.java           servicio en primer plano durante la navegación
  Voice.java                avisos de voz grabados y foco de audio
  Ui.java                   tarjetas, botones y filas
  Diag.java                 registro de diagnóstico y último cierre inesperado
  Errors.java               mensajes de error en español
  geo/Geo.java              Mercator, distancias, rumbos y polilíneas
  net/Http.java, Json.java  red y lector JSON mínimo
  route/                    Router (OSRM), Route, Navigator (lógica de guía), Instructions (textos y voz)
  search/                   Geocoder (Nominatim y Photon), Place, PlaceStore (Mis lugares e historial)
  offline/                  OfflineMaps (abre los .map y dibuja teselas con Mapsforge), MapCatalog (lista de
                            mapas del servidor), MapDownloadService (descarga con reanudación)
res/                        iconos vectoriales, textos y tema
assets/voz/                 29 avisos de voz en OGG
assets/licencias/           textos de LGPL-3.0, GPL-3.0 y Apache 2.0 (van dentro del APK)
test/Tests.java             pruebas de la lógica
tools/                      setup.sh, mapsforge.sh, Sign.java, align.py, apicheck.py, generar_voz.py
docs/preview/               generador de las imágenes del README
descargas/                  APK publicado y su suma
```

## Regenerar la voz

Los avisos se generan con el modelo Piper `es_MX-claude-high` mediante sherpa-onnx:

```sh
pip install 'sherpa-onnx<2' soundfile numpy
# modelo: vits-piper-es_MX-claude-high.tar.bz2 del release «tts-models» de k2-fsa/sherpa-onnx
python3 tools/generar_voz.py vits-piper-es_MX-claude-high assets/voz
```

Necesita `ffmpeg` con libvorbis. Las frases están al principio de `tools/generar_voz.py`; si añades un aviso, enlázalo en `route/Instructions.java`.

## Regenerar las imágenes

```sh
cd docs/preview
npm install @resvg/resvg-js@2 roboto-fontface
pip install fonttools pillow
mkdir -p fonts && python3 -c "
from fontTools.ttLib import TTFont
for w in ('Regular','Medium','Bold'):
    f = TTFont(f'node_modules/roboto-fontface/fonts/roboto/Roboto-{w}.woff'); f.flavor = None; f.save(f'fonts/Roboto-{w}.ttf')"
python3 render.py fonts
```

`render.py` dibuja cada pantalla con las medidas, colores e iconos del código sobre un mapa de ejemplo con calles inventadas. Los colores de noche usan la misma matriz que la app. El resultado son **ilustraciones**, no capturas.
