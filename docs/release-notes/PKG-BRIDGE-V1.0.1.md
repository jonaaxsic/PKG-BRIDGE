### Identidad y version

- Paquete: `com.jonaaxsic.pkgbridge` (aplicacion nueva e independiente de V1.0).
- Version: `1.0.1` (versionCode 13).
- Firma: keystore de release propio y persistente.

### Campo de URL

- El teclado ya no tapa el campo (`adjustResize` + desplazamiento al enfocar).
- Al enfocar se selecciona todo el texto; el doble toque tambien selecciona todo.
- Pegar o borrar ya no dispara una preparacion automatica: el campo se puede limpiar
  caracter por caracter sin que se abra el navegador.
- La URL se prepara con **Listo** del teclado, **Pegar**, **Enviar a PS4**, la cola o un
  enlace compartido desde otra aplicacion.

### Navegador

- Navegacion libre en cualquier sitio HTTP(S), sin dejar de capturar los PKG.
- Pagina de inicio configurable: SuperPSX (predeterminada), Google, URL personalizada,
  pagina actual o restaurar SuperPSX.
- La preferencia se guarda y se aplica a las pestanas nuevas.
- Un solo dialogo a la vez; el tope de pestanas se aplica a todas las pestanas.

### Descarga

- Se mantiene la descarga directa autonoma: la PS4 baja sola aunque la app se desconecte.
- La estrategia `#game.pkg` (CE-32942) sigue vigente y documentada.
- El relay queda solo como respaldo del enlace que no es directo, ahora con token por
  transferencia, validacion de IP y limite de conexiones.
- Estados de tarea separados: aceptada no es completada; no se reenvia a ciegas una tarea
  en curso o desconocida.
- La cola sobrevive fallos de preparacion, se guarda al limpiar/conectar y retira solo la
  URL que se envio.

### Integracion continua

- Las releases manuales exigen los secretos de firma y fallan antes de publicar si faltan.
- Antes de publicar se ejecutan los tests, se compila el release, se verifica la firma y
  se calcula el SHA-256 del APK.
