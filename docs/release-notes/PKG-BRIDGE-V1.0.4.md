# PKG BRIDGE V1.0.4

## Cancelar en la consola ya no bloquea el reenvío

- **La tarea cancelada en la PS4 se detecta.** Si inicias una descarga, la cancelas desde la
  consola y vuelves a tocar Enviar, la app antes respondía "La PS4 ya tiene esta descarga en
  curso" y no hacía nada, aunque la tarea ya no existiera. Ahora distingue dos casos:
  - La consola respondió que la tarea no existe (cancelada): la marca como cancelada y permite
    reenviarla de inmediato, sin reiniciar la app.
  - No se pudo hablar con la consola (duda de red): se mantiene el bloqueo para no duplicar el
    install.
- **El mensaje es claro**: "La PS4 ya no tiene esta descarga: se canceló en la consola. Puedes
  enviarla otra vez." en lugar de "Reanudando el progreso" sobre una tarea fantasma.

## Lo incluido en V1.0.3

- Reintento automático de la conexión con el PayLoader de GoldHEN y verificación real del
  "Conectado" guardado al volver a la app.
- Home con la fila Navegador + Conectar/Desconectar y el pie fijo del actualizador con progreso
  y autoinstalación.
- Navegador con aviso claro al tocar el botón de descarga por hilos: ese botón descarga dentro
  del navegador y la PS4 no puede abrirlo; hay que usar Download normal.
- Compatibilidad con sitios con anti-hotlink y enlaces sin `.pkg` en el path (Relay).

## Instalación

El APK está firmado con la misma clave que V1.0.3, se instala encima y conserva los datos
(IP, cola y preferencias). Requiere Android 8.0 o superior.
