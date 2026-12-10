# Keep-alive de conexion + cola de PKG

Objetivo: que la app no pierda la conexion al salir de la Activity, que el boton Pegar
nunca se quede muerto, y poder encolar varios PKG (base -> update -> DLC) para instalarlos
en orden. Rama: main. Estrategia: commits por unidad con CI. Test runner: GitHub Actions.

## Specs

S1 - Pegar siempre funciona: tocar "Pegar" debe disparar la preparacion del enlace aunque el
campo ya tenga una URL. Texto verbatim del bug reportado: "se bugue sin hacer nada el botone
de pegar no hace nada". Comportamiento: `paste()` llama a `resolve()` tras setText; el watcher
reprograma cuando `count >= 10` sin exigir `before == 0`.

S2 - Nunca quedarse en "Preparando el enlace…" eterno: si el resultado de `resolve()` llega
con un `gen` viejo, se debe limpiar `resolving = false` y `refreshSend()`, no retornar dejando
el estado colgado. Texto verbatim: "sale un mensaje de que pegue un url al portaapeles" y la
captura con "Preparando el enlace…" persistente.

S3 - La conexion sobrevive a salir de la Activity: `onDestroy()` NO cierra el relay. El estado
de conexion (conn, host, resolved, URL) se persiste en SharedPreferences y se restaura al
volver. Texto verbatim: "si me salgo de la app pierde la conexion si haces otra cosa la app
pierde la conexion".

S4 - Servicio en primer plano: notificacion permanente "PKG BRIDGE · Conectado" aprobada por el
usuario ("si"). El servicio mantiene el proceso vivo, hace ping a 12800 cada 45 s y re-enciende
el payload solo si se cayo, para eliminar el toggle manual en la PS4. Texto verbatim: "este se
mantiene abierto pero gastando lo minimo de bateria solo para mantener la conexion mienta
exita la red estable para hambos dispositivos".

S5 - Cola secuencial de PKG: agregar varias URLs a una cola visible (agregar/quitar) y enviarlas
una tras otra esperando el task_id anterior. Texto verbatim: "si la consola puede descargar de
mas de 1 archivo se podra cargar mas de 1 url de lo contrario si la consola solo puede descargar
1 archivo a la vez la app funcionara asi para que asi se pueda instalar por ejemplo el juego
(base) luego el pkg de uptade el juego y al final los dlc si requieren la idea espoder instalar
todo tipo de pkg". Orden estricto base -> update -> DLC.

## Tasks

- T1 | S1-S2 | inline | fix estado de resolve/paste en MainActivity.kt
- T2 | S3-S4 | inline | servicio foreground KeepAliveService + persistencia de estado
- T3 | S5 | inline | cola secuencial de URLs en la UI y en send()

## Log

L1 - "1 la app conecta y funciona con los link de vikin pero tiene bug por ejemplo si me salgo
de la app pierde la conexion si haces otra cosa la app pierde la conexion si intente conectar
nuevamente y descargar no hace nada y sale un mensaje de que pegue un url al portaapeles , la
idea es que la app mantenga en todo momento la conexion sin que expire ya que eso provoca bug
en la app en comportamiento en la ps4 se mantiene normal la app conecta y hace que la ps4
descargue solo el archivo sin problemas incluso si ocurre un desconexion de la app el archivo
se sigue descargando igualmente en la ps4 eso esta bien pero de igual forma la app no puede
desconectarse si se cierra inesperadamente la app o se elige otra pp este se mantiene abierta
pero gastando lo minimo de bateria solo para mantener la conexion mientras exista la red
estable para hambos dispositivos"
L2 - "el envio de archivos estara limitado alos que la ps4 pueda descargar si la consola puede
descargar de mas de 1 archivo se podra cargar mas de 1 url de lo contrario si la consola solo
puede descargar 1 archivo a la vez la app funcionara asi para que asi se pueda instalar por
ejemplo el juego (base) luego el pkg de uptade el juego y al final los dlc si requieren la idea
espoder instalar todo tipo de pkg"
L3 - "aves la app tambiense bugue y debo en la play activar y desactivar el payload server para
cuando pegue la url esta genere la accion de ir al navegador a presionar el boton para generar
la descarga"
L4 - captura WhatsApp14.34.04: app atascada en "Preparando el enlace…" con Enviar deshabilitado.
L5 - usuario acepto notificacion permanente ("si") para el servicio en primer plano.
