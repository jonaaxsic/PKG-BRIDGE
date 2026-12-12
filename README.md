

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_ps4icon.webp" alt="PKG BRIDGE" width="330">
</p>

<h1 align="center">PKG BRIDGE 🌉</h1>

## ¿Qué es PKG BRIDGE?

**PKG BRIDGE** es un gestor de archivos PKG que permite enviarlos directamente a una consola PS4 para su descarga e instalación mediante el payload.

La aplicación funciona como un puente entre el enlace del archivo PKG y la PS4:

1. Copia la URL directa del archivo PKG.
2. Pégala dentro de PKG BRIDGE.
3. Activa el Payload Server de GoldHEN en la PS4 y escribe la dirección IP del servidor en la app.
4. Envía la tarea directamente al Payload Server de la consola.
5. La PS4 recibe el archivo PKG y se encarga de descargarlo e instalarlo.

El archivo PKG **no se guarda en el teléfono**. El teléfono solo transmite la información y el enlace de descarga a la consola, y la PS4 realiza la descarga e instalación.

## Novedades de V1.0.1

- **Identidad nueva:** el paquete pasa a `com.jonaaxsic.pkgbridge`. Android la instala como una
  aplicación separada de V1.0; no hereda su configuración ni su cola. V1.0 puede seguir instalada.
- **Campo de URL cómodo:** al enfocar se selecciona todo el texto, el doble toque también, y el
  teclado ya no tapa el campo (`adjustResize`). Borrar o pegar texto no dispara una preparación
  automática: la URL se prepara con **Listo** en el teclado, **Pegar**, **Enviar a PS4**, la cola
  o un enlace compartido desde otra app.
- **Navegador libre con inicio configurable:** SuperPSX es el inicio predeterminado, pero el menú
  permite usar Google, una URL personalizada, la página actual o restaurar SuperPSX. Las pestañas
  nuevas abren el inicio elegido y cualquier sitio HTTP(S) se puede navegar.
- **Seguridad del relay:** el puente se enlaza a la interfaz local que llega a la PS4, exige un
  token aleatorio por transferencia y valida la IP de la consola. Un dispositivo desconocido recibe
  403.
- **Estados de tarea separados:** `ACCEPTED` ya no significa `COMPLETED`; la app distingue
  descarga en curso, completada, fallida y `UNKNOWN`, y no reenvía a ciegas una tarea que pudo
  aceptarse.
- **Firma release persistente:** V1.0.1 se firma con un keystore propio. Las releases manuales del
  workflow exigen los secretos `PKG_BRIDGE_KEYSTORE_BASE64`, `PKG_BRIDGE_KEYSTORE_PASSWORD`,
  `PKG_BRIDGE_KEY_ALIAS` y `PKG_BRIDGE_KEY_PASSWORD`; si faltan, el job falla antes de publicar.

## Descarga autónoma (V1.0)

Cuando el enlace final del PKG se puede descargar sin cookies ni Referer (por ejemplo, los enlaces
firmados de MoCha y SuperPSX), la app envía esa URL directamente a la consola:

- La PS4 descarga **desde el servidor del archivo**, no a través del teléfono.
- Puedes cerrar la app, apagar el teléfono o sacarlo de la red: la descarga continúa en la PS4,
  siempre que la consola siga conectada a un Wi-Fi con Internet.
- La comprobación se hace desde el teléfono, en la misma red que la PS4.
- Si el enlace requiere cookies o Referer, la app usa el modo puente y muestra el aviso de
  mantenerla abierta hasta que la descarga termine.
- La cola de varios PKG se envía en orden desde la app: solo la descarga en curso continúa sin el
  teléfono; la siguiente espera a que la app vuelva a la red y confirme que terminó la anterior.

## Navegador

El navegador tiene una barra de una sola fila con Inicio, dirección, nuevo botón (+), contador de
pestañas y menú. El contador abre un selector de pestañas en cuadrícula: cada pestaña muestra su
título, una miniatura de la página y un botón para cerrarla; tocar una tarjeta la activa.

El menú incluye **Página de inicio…** para elegir SuperPSX (predeterminada), Google, una URL
personalizada, la página actual o restaurar SuperPSX. La preferencia se guarda y se aplica a las
pestañas nuevas. La navegación no está limitada a SuperPSX: cualquier sitio HTTP(S) funciona y la
captura de PKG se valida igual en todas las páginas.

## Compatibilidad

- Compatible con consolas PS4 que tengan **GoldHEN activo** y el **Payload Server activo**.
- Compatible con dispositivos Android **8.0 o superior**.
- Requiere que el teléfono y la PS4 estén en la misma red para conectar y enviar la tarea. Después de un envío directo, el teléfono ya no es necesario.
- Permite gestionar archivos PKG base, actualizaciones y DLC mediante una cola secuencial.

## Configuración de conexión

1. Activa **GoldHEN** en la PS4.
2. Entra en el **Payload Server** de GoldHEN y deja el servidor activo.
3. En PKG BRIDGE, escribe la dirección IP del Payload Server de la PS4. No confundas esta dirección con la IP Wi-Fi general del teléfono.
4. Usa el puerto configurado por el Payload Server (por defecto puede variar según la versión de GoldHEN) y toca **Conectar**.

> **Importante:** la dirección que se introduce en el campo de IP debe ser la del Payload Server activo en la consola, no una IP de ejemplo ni la IP del contenido publicado en la red.

## Vista previa

Desplaza las capturas horizontalmente para ver el funcionamiento de la aplicación:

<table>
  <tr>
    <td><img src="screenshots/app.jpeg" alt="Pantalla principal de PKG BRIDGE" width="180"></td>
    <td><img src="screenshots/app-conectada.jpeg" alt="PKG BRIDGE conectado a la PS4" width="180"></td>
    <td><img src="screenshots/app-enlacelisto.jpeg" alt="Enlace PKG preparado" width="180"></td>
    <td><img src="screenshots/app-descargando.jpeg" alt="Descarga PKG en progreso" width="180"></td>
  </tr>
</table>

## Importante

- PKG BRIDGE es un proyecto de código abierto.
- PKG BRIDGE no descarga el archivo en el teléfono: transmite la tarea al Payload Server y la PS4 descarga e instala el PKG.
- La aplicación no proporciona juegos, enlaces de juegos ni ningún otro tipo de contenido.
- No es una tienda ni un catálogo de contenido.
- Solo funciona como gestor y puente de instalación para archivos PKG proporcionados por el usuario.

## Versiones

- Cada push a `main` compila y ejecuta los tests, pero **no publica una release**.
- Una versión nueva se publica solo al lanzar manualmente el workflow **Build and Release APK** (Actions → Run workflow) e indicar el número, por ejemplo `1.1` o `1.0.1`.
- Los cambios entre releases se acumulan en la misma versión hasta que se decida publicar la siguiente. El `versionCode` se incrementa solo en cada release.
