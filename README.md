

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_splash_logo.png" alt="PKG BRIDGE" width="300">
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



## Home y Configuración

El home reúne en una sola pantalla la conexión con la PS4, el envío de PKG y los accesos al
navegador y a la cola de transferencias. La tuerca de **Configuración** (arriba a la derecha)
permite elegir la **página de inicio** del navegador y **comprobar actualizaciones**: descarga e
instala la última release publicada o la abre en el navegador si la descarga directa no está
disponible.

Antes de enviar, la app avisa el **modo de transferencia**. En modo directo la PS4 descarga sola;
en modo Relay hay que mantener el teléfono y la consola en la misma red hasta que termine.

## Relay en Wi-Fi doméstica

El Relay sirve el PKG desde el teléfono a la PS4 y ahora tolera cortes de red domésticos:

- Si el enlace de origen o la Wi-Fi se cortan a mitad de la descarga, el Relay **reanuda desde el
  byte exacto** que ya se entregó (`Range: bytes=<enviado>-`) y sigue en la misma conexión. La PS4
  no recibe un cuerpo truncado.
- Mientras hay una tarea activa, el Relay vive fuera de la pantalla: **no se cierra** al apagar el
  teléfono ni al salir de la app, y mantiene la radio despierta con un wake lock y un Wi-Fi lock.
- La app avisa cuando el servidor del enlace **no permite reanudar**: en ese caso la PS4 reinicia
  la petición desde el principio en vez de fallar con CE-32918-3.
- Se admiten hasta **6 conexiones simultáneas** de la consola, que es lo que usa BGFT para
  descargar por segmentos.

## Compatibilidad

- Compatible con consolas PS4 que tengan **GoldHEN activo** y el **Payload Server activo**.
- Compatible con dispositivos Android **8.0 o superior**.
- Requiere que el teléfono y la PS4 estén en la misma red para conectar y enviar la tarea. Después de un envío directo, el teléfono ya no es necesario.
- Si el enlace exige sesión/Referer (anti-hotlink) o su URL no termina en `.pkg`, la app usa el Relay automáticamente y lo avisa antes de transferir.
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

- Cada push a `main` compila, ejecuta los tests y deja un artifact firmado con la misma clave que las releases, para poder instalarlo encima de la versión publicada.
- Una versión nueva se publica solo al lanzar manualmente el workflow **Build and Release APK** (Actions → Run workflow) e indicar el número, por ejemplo `1.1` o `1.0.1`.
- Los cambios entre releases se acumulan en la misma versión hasta que se decida publicar la siguiente. El `versionCode` se incrementa solo en cada release.
- El workflow verifica que el APK conserve el certificado de la app antes de subirlo.
