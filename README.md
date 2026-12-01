<p align="center">
  <img src="docs/screenshots/00-portada.png" alt="Open Maps: mapa y navegación guiada para autoestéreos Android" width="100%">
</p>

# Open Maps

**Mapa y navegación guiada, ligeros, libres y sin rastreo, para autoestéreos Android baratos.**

Open Maps hace lo esencial de Google Maps Go (ver el mapa, buscar, trazar la ruta y guiarte con voz) en una app nativa de **menos de un megabyte**, y puede mostrar el mapa **sin internet** con un mapa descargado al equipo. Está pensada para los estéreos con chip MediaTek AC8227L y software Jancar, como el JCAC10003: 1 GB de RAM, pantalla de 1024×600 y Android 8.1. También funciona en teléfonos y tabletas con Android 8.0 o posterior.

No pide cuenta, no muestra anuncios y no envía analíticas. Usa los mapas libres de [OpenStreetMap](https://www.openstreetmap.org).

## Descarga

### ⬇️ [Descargar Open Maps 1.3.0 (APK, 927 KB)](https://github.com/web-gdl/openmaps/raw/main/descargas/OpenMaps.apk)

| | |
|---|---|
| Versión | 1.3.0 · 30 de noviembre de 2026 |
| Requiere | Android 8.0 o posterior y GPS; internet para buscar y calcular rutas |
| Paquete | `com.webgdl.mapa` |
| SHA-256 | `5adfd03e01832db665e679a32a27f5e320e9dd522301f18e0875de19ecf7fb77` |
| Certificado de firma (SHA-256) | `30:2B:D7:D2:DC:23:FC:8F:6C:DE:3B:E2:D3:E3:6C:00:9E:ED:42:E7:3E:45:E1:E5:ED:C4:F3:28:6D:9E:60:10` |

El enlace siempre apunta a la última versión. La suma también está en [`descargas/SHA256SUMS.txt`](descargas/SHA256SUMS.txt).

> Si tenías **Mapa Ligero** (el nombre anterior de esta app), Open Maps se instala encima sin desinstalar y conserva tus lugares guardados.

## Imágenes

> Las imágenes son **ilustraciones** generadas con [`docs/preview/render.py`](docs/preview/render.py) a partir de las medidas, colores e iconos del código, sobre un mapa de ejemplo con calles inventadas. No son capturas de un equipo real.

| Mapa | Búsqueda con sugerencias | Lugar |
|---|---|---|
| ![Mapa con la posición del auto](docs/screenshots/01-mapa.png) | ![Sugerencias al escribir](docs/screenshots/02-busqueda.png) | ![Tarjeta de un lugar](docs/screenshots/03-lugar.png) |
| **Vista previa de la ruta** | **Navegación** | **Navegación de noche** |
| ![Ruta con tiempo y distancia](docs/screenshots/04-ruta.png) | ![Próxima maniobra en grande](docs/screenshots/05-navegacion.png) | ![Colores de noche](docs/screenshots/06-navegacion-noche.png) |
| **Mis lugares** | **Historial de destinos** | **En un teléfono** |
| ![Lugares guardados, Casa y Trabajo](docs/screenshots/07-mis-lugares.png) | ![Destinos con fecha y número de veces](docs/screenshots/08-historial.png) | ![Diseño vertical](docs/screenshots/09-telefono.png) |
| **Mapas sin conexión** | | |
| ![Mapas descargados, descarga y archivos de USB](docs/screenshots/10-sin-conexion.png) | | |

## Funciones

- **Mapa sin conexión**: descarga el mapa de tu país o región (México: 686 MB) desde la app, o usa uno copiado a una memoria USB o SD, y el mapa se ve **sin internet** en toda su zona. Fuera de ella se usa el mapa en línea.
- **Mapa de OpenStreetMap** con arrastre, pellizco, doble toque y botones grandes de zoom, nítido a resolución real o con letra ampliada.
- **Tu posición por GPS**, con un botón para centrar y seguir al auto.
- **Búsqueda con sugerencias mientras escribes**, ordenada por cercanía, con el tipo de lugar (Gasolinera, Farmacia, Calle…) y la distancia. También acepta coordenadas («20.67, -103.35»).
- **Mantener presionado el mapa** marca un punto y muestra su dirección.
- **Ruta en auto** con distancia, tiempo y lista de indicaciones.
- **Navegación guiada**: próxima maniobra en grande, mapa con el rumbo arriba, hora de llegada, velocidad, recálculo automático al desviarte y aviso si se pierde el GPS.
- **Avisos de voz grabados** en español de México (muchos estéreos no traen motor de voz). Piden el audio como guía de navegación para que la música baje mientras hablan.
- **Mis lugares**: lugares guardados con nombre propio, Casa y Trabajo, y «Guardar mi ubicación actual».
- **Historial de destinos** con fecha y número de veces. Se puede desactivar o borrar.
- Sigue guiando con otra app en pantalla. Si el estéreo cierra la app al apagar el auto, al volver ofrece **continuar la ruta**.
- **Modo noche** automático de 19:00 a 7:00.
- Guarda en el equipo los mapas ya vistos (hasta 300 MB) para que carguen al instante y gasten menos datos.
- Abre enlaces `geo:` y `google.navigation:` de otras apps.
- **Diagnóstico** en Ajustes: estado del GPS, último cierre inesperado y registro de errores.

Guía completa de uso: [`docs/GUIA.md`](docs/GUIA.md).

## Instalación

1. Descarga [`OpenMaps.apk`](https://github.com/web-gdl/openmaps/raw/main/descargas/OpenMaps.apk) en el estéreo con su navegador, o cópiala a una memoria USB.
2. Ábrela desde el gestor de archivos. Si Android lo pide, permite instalar apps de **orígenes desconocidos** para esa app.
3. Abre **Open Maps** y concede el permiso de **ubicación**.
4. Comprueba que el **GPS** del estéreo esté encendido y que tenga internet (por ejemplo, el Wi-Fi compartido del teléfono).
5. Revisa que la **fecha y la hora** del estéreo sean correctas: si no, las conexiones seguras fallan y no cargan mapas ni rutas.
6. Opcional: en **Ajustes ▸ Mapas sin conexión** descarga el mapa de tu país (mejor con Wi-Fi) para ver el mapa aunque no haya señal. Ver [Mapas sin conexión](docs/GUIA.md#mapas-sin-conexión).

## Por qué es ligera

| | |
|---|---|
| Tamaño del APK | ~927 KB: unos 350 KB de avisos de voz y unos 400 KB del lector de mapas sin conexión con su tema |
| Código | Java 8 puro: sin Gradle, AndroidX, Google Play Services ni WebView |
| Memoria del mapa | Imágenes en RGB_565 con un tope de 32 MB |
| Hilos | 1 de disco, 2 de red, 1 de GPS y 2 para dibujar el mapa sin conexión |
| Dibujo | Una sola vista, sin trabajo periódico cuando el mapa está quieto |
| Compatibilidad | Ninguna llamada posterior a Android 8.0, comprobado con [`tools/apicheck.py`](tools/apicheck.py) |

El GPS se consulta en un hilo propio: en el AC8227L el servicio de ubicación a veces se cuelga y no debe congelar la pantalla.

## Servicios que usa

La app necesita internet para mapas nuevos, búsquedas y rutas:

| Para | Servicio |
|---|---|
| Mapas | `tile.openstreetmap.org` |
| Búsqueda | Nominatim (`nominatim.openstreetmap.org`) y Photon (`photon.komoot.io`) |
| Rutas | OSRM de FOSSGIS (`routing.openstreetmap.de`), con respaldo en `router.project-osrm.org` |
| Mapas sin conexión (solo al descargarlos) | Lista en `download.mapsforge.org`; archivo desde el espejo de la Hochschule Esslingen, con respaldo en `download.mapsforge.org` |

El servidor de OpenStreetMap prohíbe descargar zonas para usarlas sin conexión; por eso los mapas sin conexión son archivos aparte de [Mapsforge](https://github.com/mapsforge/mapsforge), dibujados en el equipo. Todos son servicios gratuitos de la comunidad, pensados para uso moderado. La app se identifica ante ellos, guarda los mapas en el equipo, usa solo dos conexiones a la vez y no repite búsquedas innecesarias. Detalles en [`docs/PRIVACIDAD.md`](docs/PRIVACIDAD.md).

## Límites conocidos

- Sin internet se ve el mapa en la zona de un mapa sin conexión (o lo ya visto en el resto), pero **buscar y calcular rutas necesitan conexión**. Una ruta ya calculada se sigue guiando sin señal; si te desvías, el recálculo espera a que vuelva internet.
- Los mapas sin conexión son por país o región completa (México pesa 686 MB): no se pueden recortar por estado.
- Solo rutas en auto, sin tráfico en vivo ni rutas alternativas.
- Los datos son de OpenStreetMap: en algunas zonas faltan números de casa o negocios que sí están en Google.
- Los lugares guardados y el historial viven solo en el equipo; no se sincronizan entre el estéreo y el teléfono.

## Estado del proyecto

El autor probó las versiones anteriores y confirmó el mapa, la búsqueda y la usabilidad. Siguen en prueba los **mapas sin conexión** (nuevos en la 1.3), **Mis lugares** y el **historial** (de la 1.2), la navegación en carretera y los avisos de voz. Si encuentras un fallo, abre un *issue* con lo que muestra **Ajustes ▸ Diagnóstico**.

Historial de versiones: [`CHANGELOG.md`](CHANGELOG.md).

## Compilar

```sh
tools/setup.sh    # descarga android.jar, aapt2, D8 y apksig, y compila Mapsforge (solo una vez)
./test.sh         # 114 pruebas de la lógica en Java puro
./build.sh        # APK firmado en out/OpenMaps.apk
```

Instrucciones completas, estructura del código y cómo regenerar la voz y las imágenes: [`docs/COMPILAR.md`](docs/COMPILAR.md).

## Licencia

El código de Open Maps es de **dominio público** ([The Unlicense](LICENSE)): un regalo para la humanidad. Puedes usarlo, copiarlo, modificarlo y venderlo sin pedir permiso.

Los mapas y los datos son © [colaboradores de OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL), y la app muestra siempre esa atribución. Los mapas sin conexión se dibujan con [Mapsforge](https://github.com/mapsforge/mapsforge) (LGPL-3.0) y [AndroidSVG](https://github.com/BigBadaboom/androidsvg) (Apache 2.0), que se compilan desde su código fuente. Los iconos son Material Icons (Apache 2.0) y la voz se generó con el modelo Piper `es_MX-claude-high` (Apache 2.0 según su ficha). Detalle en [`docs/TERCEROS.md`](docs/TERCEROS.md).

Open Maps no está afiliada a Google ni a OpenStreetMap. Las indicaciones son una ayuda: respeta siempre las señales y el reglamento de tránsito.
