# PKG BRIDGE V1.0.3

## Conexión con el payload más fiable

- **Reintento automático al conectar.** Si el PayLoader de GoldHEN acaba de activarse, el
  puerto 9090 puede tardar en aceptar. La app reintenta el envío mientras no sea aceptado y
  espera a que el 12800 responda, sin reenviar el payload (reenviarlo reiniciaría el payload de
  la consola).
- **Dos intentos antes de fallar**, con la causa real en el mensaje: "no se pudo enviar el
  payload" (9090 cerrado) o "el payload se envió, pero el puerto 12800 no respondió".
- **El "Conectado" guardado ya no se cree a ciegas.** Al volver a la app se comprueba el 12800
  y, si no responde, se recarga el payload una vez; si tampoco así responde, se pasa a
  Desconectado y se pide reconectar. Ya no hace falta borrar los datos de la app.

## Rediseño y actualizaciones

- **Home nuevo, sin barra de pestañas, con dos tarjetas.** `CONEXIÓN` reúne la consola, la
  píldora de estado, la IP, el botón Conectar/Desconectar y el acceso al navegador.
  `TRANSFERENCIA DE ARCHIVO` reúne la URL, el envío, la cola, el progreso y el cuadro de estado.
  Se mantiene la cabecera con el logo nuevo, la tuerca con aviso y el fondo original de ondas
  PlayStation.
- **Splash de entrada** corto con el logo nuevo, el fondo y la versión.
- **Configuración** con la flecha `<` para volver: tarjeta General (comprobación de
  actualizaciones) y tarjeta Información (Acerca de, Créditos y Licencias) con diálogos propios.
  No hay selector de tema porque todavía no existen temas definidos. La página de inicio del
  navegador se elige desde el menú de tres puntos del navegador.
- **Créditos unificados**: la app fue creada por jonaaxsic y se agradece a SuperPSX por el
  catálogo y los enlaces de juegos. Ya no hay una fila separada de Desarrollador.
- **Actualizaciones discretas**: el botón aparece dentro de General solo cuando hay una versión
  más nueva con APK, y pasa por Descargar → Descargando → Instalar. Si ya estás al día no queda
  ningún cartel de actualización. Se limpia una descarga vieja para evitar el "Instalar" fantasma.
- **Aviso del modo de transferencia antes de enviar**: Relay pide mantener el teléfono y la
  consola en la misma red hasta terminar; el modo directo permite cerrar la app. El aviso se
  muestra durante la preparación y queda visible en el panel de envío.
- **Un solo mensaje en el home**: los avisos y errores van únicamente al cuadro de estado. El
  banner flotante queda para el navegador y Configuración, así no tapa el pie de versión.
- **Legibilidad sobre el fondo**: cards al 95%, campos al 90%, cuadro de estado al 92%, avisos de
  modo al 60% y una capa oscura al 30% sobre las ondas. El botón de Configuración es sólido, sin
  vidrio. El pie de versión pasa a un tono claro.
- **Listas y diálogos del navegador** con el mismo estilo: la selección de página de inicio y la
  edición de la URL personalizada ya no usan los diálogos del sistema.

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
