# Privacidad

Open Maps no tiene cuentas, anuncios, analíticas ni servidores propios, y no incluye bibliotecas de terceros que recojan datos.

## Qué se queda en el equipo

| Dato | Dónde | Cómo borrarlo |
|---|---|---|
| Lugares guardados e historial de destinos | `lugares.json`, dentro de la app | Mis lugares, Ajustes ▸ Borrar historial o desinstalar |
| Última posición, último destino y ajustes | Preferencias de la app | Desinstalar o borrar los datos de la app |
| Mapas ya vistos | Caché de la app (hasta 300 MB) | Ajustes ▸ Mapas guardados en el equipo |
| Mapas sin conexión descargados | `Android/data/com.webgdl.mapa/files/mapas` | Ajustes ▸ Mapas sin conexión ▸ Borrar del equipo, o desinstalar |
| Qué mapas de USB o SD elegiste | Preferencias de la app (solo la ruta del archivo) | Ajustes ▸ Mapas sin conexión ▸ Quitar de la lista |
| Registro de diagnóstico | Solo en memoria; se pierde al cerrar la app | — |
| Último cierre inesperado | `ultimo-cierre.txt`, dentro de la app | Desinstalar o borrar los datos de la app |

La app no permite copias de seguridad automáticas (`allowBackup=false`), así que estos datos no se suben a la nube de Google.

## Qué se envía y a quién

La app solo se conecta cuando necesita algo, siempre por HTTPS:

| Cuándo | Servicio | Qué recibe |
|---|---|---|
| Al ver una zona del mapa que no está guardada | `tile.openstreetmap.org` (Fundación OpenStreetMap) | Qué imágenes del mapa se piden, que revelan la zona que miras |
| Al escribir en la búsqueda (desde 3 letras) | `photon.komoot.io` (Komoot) | El texto y tu posición (redondeada a unos 10 m) para ordenar por cercanía |
| Al pulsar Buscar | `nominatim.openstreetmap.org` y `photon.komoot.io` | El texto y una zona alrededor de tu posición |
| Al mantener presionado el mapa o guardar tu ubicación | `nominatim.openstreetmap.org` | Las coordenadas de ese punto, para obtener su dirección |
| Al calcular o recalcular una ruta | `routing.openstreetmap.de` (FOSSGIS); si falla, `router.project-osrm.org` | El origen y el destino |
| Al descargar un mapa sin conexión (solo si lo pides) | Lista en `download.mapsforge.org`; archivo desde `ftp-stud.hs-esslingen.de` (espejo de la Hochschule Esslingen) o, si falla, `download.mapsforge.org` | Qué mapa descargas; no tu posición |

Con un mapa sin conexión, el mapa de esa zona se dibuja en el equipo y no se pide nada a internet para verlo.

Todas las peticiones llevan el identificador `OpenMaps/1.2 (Android car stereo app; https://github.com/web-gdl/openmaps)`, que estos servicios piden para contactar al autor de la app si hay un problema. No incluye nada tuyo. Como en cualquier conexión, cada servicio ve tu dirección IP; sus políticas de privacidad aplican a esos datos.

## Permisos

| Permiso | Para qué |
|---|---|
| Ubicación precisa y aproximada | Mostrar tu posición y navegar |
| Internet y estado de la red | Mapas, búsqueda y rutas |
| Servicio en primer plano | Seguir guiando, o seguir descargando un mapa, cuando otra app está en pantalla |
| Mantener el equipo despierto | Que una descarga de mapa no se pause si la pantalla se apaga |
| Leer el almacenamiento | Solo al usar «Buscar mapas en el equipo y en USB»: busca archivos `.map`; no lee otros archivos |
