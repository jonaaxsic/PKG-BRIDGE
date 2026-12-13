# PKG BRIDGE V1.0.3

## Rediseño y actualizaciones

- **Home nuevo, sin barra de pestañas.** Un solo panel con todo a mano: cabecera con el logo,
  tarjeta de la PS4 con la píldora de conexión, IP, navegador, transferencia y cola de descargas.
  Botones grandes, tarjetas tipo vidrio y el fondo original de ondas PlayStation a pantalla
  completa.
- **Splash de entrada** corto con el logo nuevo, el fondo y la versión.
- **Configuración** con la tuerca arriba a la derecha y vuelta con la flecha `<`: tarjeta General
  (tema oscuro y comprobación de actualizaciones) y tarjeta Información (Acerca de, Desarrollador,
  Créditos y Licencias) con diálogos propios. La página de inicio del navegador se elige desde el
  menú de tres puntos del navegador.
- **Aviso del modo de transferencia antes de enviar**: Relay pide mantener el teléfono y la
  consola en la misma red hasta terminar; el modo directo permite cerrar la app. El aviso se
  muestra durante la preparación y queda visible en el panel de envío.
- **Actualizaciones**: consulta la última release publicada en GitHub, permite descargar e
  instalar el APK aunque ya estés al día, y abre la release en el navegador si la descarga
  directa no está disponible. Comprobación silenciosa cada 24 h con aviso en la tuerca.
- **Banner inferior** para mensajes y errores, sin perder el detalle del cuadro de estado.
- **Listas y diálogos del navegador** con el mismo estilo glass: la selección de página de inicio
  y la edición de la URL personalizada ya no usan los diálogos del sistema.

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
