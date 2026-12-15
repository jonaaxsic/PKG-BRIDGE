### Correcciones

- Los enlaces firmados muy largos (rootz/R2) ya no se intentan en modo directo: la consola los rechazaba siempre. Ahora se envían por Relay y la app muestra el motivo.
- Cuando la PS4 informa un error, la app dice qué hacer en cada caso: borrar la descarga fallida en Notificaciones → Descargas, reabrir el enlace caducado o reintentar por Relay. El reintento es manual, con un botón visible tras el error.
- Si la consola entra en reposo durante una descarga, la transferencia continúa igual y la app retoma el progreso al volver, en vez de dar la tarea por perdida.

### Novedades

- Caducidad visible del enlace antes de enviar: la app muestra cuánto falta para que expire (enlaces de MoCha y firmas de rootz/R2).
- Avisos previos según el host: Gofile necesita tu sesión, 1fichier no permite reanudar, y los enlaces firmados largos de rootz van por Relay.
- Cuando un servidor limita las descargas (rootz), la app espera el tiempo que pide el servidor y reintenta una sola vez, sin quedarse en bucle.
