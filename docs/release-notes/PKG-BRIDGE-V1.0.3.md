# PKG BRIDGE V1.0.3

## Rediseño y actualizaciones

- **Home nuevo, sin barra de pestañas.** Un solo panel con todo a mano: conexión con la PS4,
  accesos al navegador y a la cola de transferencias, y el envío de PKG. Botones grandes,
  tarjetas tipo vidrio y el logo renovado en la cabecera.
- **Splash de entrada** corto con el logo nuevo y la versión.
- **Configuración** con la tuerca arriba a la derecha: elegí la página de inicio del navegador
  y comprobá actualizaciones. Se abre sobre el home y se vuelve con la flecha `<`.
- **Aviso del modo de transferencia antes de enviar**: Relay pide mantener el teléfono y la
  consola en la misma red hasta terminar; el modo directo permite cerrar la app. El aviso se
  muestra durante la preparación y queda visible en el panel de envío.
- **Actualizaciones**: consulta la última release publicada en GitHub, permite descargar e
  instalar el APK aunque ya estés al día, y abre la release en el navegador si la descarga
  directa no está disponible. Comprobación silenciosa cada 24 h con aviso en la tuerca.
- **Banner inferior** para mensajes y errores, sin perder el detalle del cuadro de estado.

## Compatibilidad con sitios con anti-hotlink

- Un enlace pegado a mano envía como `Referer` el origen de su propia URL, que es lo que exigen
  sitios como AkiraBox. Nunca se simula otra página.
- Si el servidor responde 403/429/503 con cuerpo que no es HTML, se informa como rechazo del
  servidor (enlace vencido o limitado) en lugar de "verificación". Solo una página HTML o
  `cf-mitigated` se trata como verificación en el navegador.
- URLs sin extensión `.pkg` en el path (enlaces firmados de S3) se envían por Relay, porque la
  consola valida la extensión y rechaza el modo directo con CE-32942.

## Instalación

El APK está firmado con la misma clave que V1.0.2, se instala encima y conserva los datos
(IP, cola y preferencias). Requiere Android 8.0 o superior.
