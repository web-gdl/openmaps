# Historial de versiones

## 1.2.1 — 20-nov-2026
- La app se llama ahora **Open Maps** (antes «Mapa Ligero»). Mismo paquete y misma firma: se instala encima de la versión anterior y conserva lo guardado.
- Publicación en GitHub con documentación, imágenes y enlace de descarga fijo.
- `tools/setup.sh` descarga las herramientas de compilación.

## 1.2.0 — 20-nov-2026
- **Mis lugares**: lugares guardados con nombre propio, tipo Lugar, **Casa** o **Trabajo** (Casa y Trabajo únicos), y «Guardar mi ubicación actual».
- **Historial de destinos**: cada destino se anota al iniciar la navegación, con fecha y número de veces. Un destino a menos de 60 m de otro cuenta como el mismo. Se puede desactivar o borrar desde Ajustes.
- Botón de Mis lugares en la barra de búsqueda. Al tocar la búsqueda vacía aparecen guardados y destinos recientes; al escribir también coinciden.
- Mantener presionado un lugar: Ir ahora, Ver en el mapa, Cambiar nombre o tipo, Guardar, Quitar.
- Los datos se guardan en `lugares.json` con escritura atómica. Los favoritos y recientes de versiones anteriores se migran solos.
- La «X» de la búsqueda solo aparece con texto.

## 1.1.1 — 17-nov-2026
- Se quita el mapa de CARTO: ahora exige clave y entregaba imágenes con la marca «API KEY REQUIRED».
- OpenStreetMap a resolución real por defecto (más nítido); opción de letra ampliada.
- Diseño vertical para teléfonos: tarjetas a todo el ancho.

## 1.1.0 — 17-nov-2026
- **Sugerencias mientras escribes**, con coincidencias de lugares guardados sin importar acentos.
- Búsqueda completa que combina tres fuentes, quita duplicados, ordena por cercanía y muestra el tipo de lugar y la distancia.
- La ruta se calcula desde la última ubicación conocida si el GPS aún no tiene señal (antes se quedaba esperando).
- Navegación más precisa: la flecha se dibuja donde estará el auto y el mapa se acerca al llegar a cada maniobra.
- **Ajustes ▸ Diagnóstico** con el estado del GPS, el último cierre inesperado y un registro de errores.

## 1.0.0 — 15-nov-2026
- Primera versión: mapa de OpenStreetMap, búsqueda, ruta en auto, navegación guiada con avisos de voz grabados en español de México, modo noche y caché de mapas.
