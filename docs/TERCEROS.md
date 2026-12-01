# Créditos y licencias de terceros

El código de Open Maps es de dominio público ([The Unlicense](../LICENSE)). Usa o incluye estas obras de terceros, que conservan sus propias licencias:

| Qué | Dónde | Autor | Licencia |
|---|---|---|---|
| Mapas y datos de mapas, búsqueda y rutas | Se descargan al usar la app | © Colaboradores de OpenStreetMap | [ODbL 1.0](https://www.openstreetmap.org/copyright); la app muestra «© OpenStreetMap» en el mapa |
| Iconos | `res/drawable/ic_*.xml` (excepto `ic_launcher.xml`), convertidos a vectores Android | Google, [Material Icons](https://github.com/google/material-design-icons) (paquete npm `@material-design-icons/svg` 0.14.13) | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| Avisos de voz | `assets/voz/*.ogg`, generados con `tools/generar_voz.py` | Modelo Piper `es_MX-claude-high` (datos de HirCoir), ejecutado con [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Apache 2.0, según la ficha del modelo |
| Lector y dibujo de mapas sin conexión | Dentro del APK (`classes.dex`); se compila desde el código fuente con `tools/mapsforge.sh`, en el commit `f136dce` del 17-nov-2026 | [Mapsforge](https://github.com/mapsforge/mapsforge) | [LGPL-3.0](licencias/LGPL-3.0.txt) (con la [GPL-3.0](licencias/GPL-3.0.txt) a la que remite) |
| Tema de mapa «default» y sus símbolos | `assets/mapsforge/default.xml`, `assets/symbols/`, `assets/patterns/` del APK (copiados por `tools/mapsforge.sh`) | Mapsforge | LGPL-3.0 |
| Dibujo de los símbolos SVG del tema | Dentro del APK; se compila desde el código fuente, versión 1.4 | [AndroidSVG](https://github.com/BigBadaboom/androidsvg) | [Apache 2.0](licencias/Apache-2.0.txt) |
| Archivos de mapa sin conexión (`.map`) | Se descargan al pedirlos; no van en el repositorio ni en el APK | Generados por Mapsforge con datos © colaboradores de OpenStreetMap | ODbL 1.0 |
| Letra Roboto en las imágenes de la documentación | Solo en `docs/screenshots/*.png` | Google (paquete npm `roboto-fontface`) | Apache 2.0, según ese paquete |

Los textos de las licencias LGPL-3.0, GPL-3.0 y Apache 2.0 van en [`docs/licencias/`](licencias/) y también dentro del APK (`assets/licencias/`). Como exige la LGPL, cualquiera puede recompilar la app con una versión modificada de Mapsforge: el código de Open Maps es público y `tools/mapsforge.sh` muestra cómo se compila e integra la biblioteca.

Servicios en línea que usa la app (no se incluye su código):

- **Nominatim** (`nominatim.openstreetmap.org`), de la Fundación OpenStreetMap. [Política de uso](https://operations.osmfoundation.org/policies/nominatim/).
- **Teselas de OpenStreetMap** (`tile.openstreetmap.org`). [Política de uso](https://operations.osmfoundation.org/policies/tiles/).
- **Photon** (`photon.komoot.io`), de Komoot.
- **OSRM** en `routing.openstreetmap.de` (FOSSGIS) y `router.project-osrm.org`.
- **Servidor de mapas de Mapsforge** (`download.mapsforge.org`) y su espejo en la Hochschule Esslingen (`ftp-stud.hs-esslingen.de`), solo para descargar mapas sin conexión.

Herramientas de compilación (no van dentro del APK): aapt2 (incluido en apktool), D8 y apksig (incluidos en jadx) y `android.jar` del SDK de Android.

Open Maps no está afiliada a Google, a la Fundación OpenStreetMap ni a los servicios mencionados.
