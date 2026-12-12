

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



## Navegador

El navegador el menú incluye **Página de inicio…** para elegir  (predeterminada), Google, una URL
personalizada, la página actual o  La de preferencia de cada uno, se guarda y se aplica a las
pestañas nuevas. La navegación no está limitada  cualquier sitio HTTP(S) funciona y la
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
- Solo funciona como gestor y puente de instalación para archivos PKG proporcionados por el usuario. no se almacen en el movil 

## Versiones

- Cada push a `main` compila y ejecuta los tests, pero **no publica una release**.
- Una versión nueva se publica solo al lanzar manualmente el workflow **Build and Release APK** (Actions → Run workflow) e indicar el número, por ejemplo `1.1` o `1.0.1`.
- Los cambios entre releases se acumulan en la misma versión hasta que se decida publicar la siguiente. El `versionCode` se incrementa solo en cada release.
