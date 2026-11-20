# Créditos y licencias de terceros

El código de Open Maps es de dominio público ([The Unlicense](../LICENSE)). Usa o incluye estas obras de terceros, que conservan sus propias licencias:

| Qué | Dónde | Autor | Licencia |
|---|---|---|---|
| Mapas y datos de mapas, búsqueda y rutas | Se descargan al usar la app | © Colaboradores de OpenStreetMap | [ODbL 1.0](https://www.openstreetmap.org/copyright); la app muestra «© OpenStreetMap» en el mapa |
| Iconos | `res/drawable/ic_*.xml` (excepto `ic_launcher.xml`), convertidos a vectores Android | Google, [Material Icons](https://github.com/google/material-design-icons) (paquete npm `@material-design-icons/svg` 0.14.13) | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| Avisos de voz | `assets/voz/*.ogg`, generados con `tools/generar_voz.py` | Modelo Piper `es_MX-claude-high` (datos de HirCoir), ejecutado con [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Apache 2.0, según la ficha del modelo |
| Letra Roboto en las imágenes de la documentación | Solo en `docs/screenshots/*.png` | Google (paquete npm `roboto-fontface`) | Apache 2.0, según ese paquete |

Servicios en línea que usa la app (no se incluye su código):

- **Nominatim** (`nominatim.openstreetmap.org`), de la Fundación OpenStreetMap. [Política de uso](https://operations.osmfoundation.org/policies/nominatim/).
- **Teselas de OpenStreetMap** (`tile.openstreetmap.org`). [Política de uso](https://operations.osmfoundation.org/policies/tiles/).
- **Photon** (`photon.komoot.io`), de Komoot.
- **OSRM** en `routing.openstreetmap.de` (FOSSGIS) y `router.project-osrm.org`.

Herramientas de compilación (no van dentro del APK): aapt2 (incluido en apktool), D8 y apksig (incluidos en jadx) y `android.jar` del SDK de Android.

Open Maps no está afiliada a Google, a la Fundación OpenStreetMap ni a los servicios mencionados.
