# PKG-BRIDGE v0.5 (PS4 PKG Manager)

Envía un PKG a la PS4 por payload (GoldHEN PayLoader 9090 + servidor 12800).
El archivo siempre pasa por el celular en **modo puente**: no se guarda en el teléfono.

## Qué cambió en v5 (solo visual + conexión)

- Nuevo diseño oscuro estilo PS4: fondo de la imagen, tarjetas, botones, píldora de estado y barra de progreso.
- Modo puente fijo: ya no hay casilla; todos los envíos pasan por el celular.
- Conectar / Desconectar: se escribe la IP de cualquier consola, se toca **Conectar** (carga el payload),
  y el botón pasa a **Desconectar**. Con la conexión activa la IP queda bloqueada; al desconectar se puede cambiar.
- Botón **Pegar** para el enlace, y barra de progreso durante la descarga de la PS4.
- Lógica de envío (inspección del PKG, relay, payload, progreso) igual que v4.

> El ZIP original era la v0.1 (Compose). Esta base se reconstruyó a partir del APK v4, que es la versión con modo puente.

## Compilar el APK

Requisitos: JDK 17, Android SDK 35 y Gradle 8.9 (o Android Studio).

    ./build_apk.sh            (Windows: build_apk.bat)

Genera `PKG-BRIDGE-v5.apk` en esta carpeta (firmado con la llave de depuración, instalable directo).

Sin instalar nada: sube la carpeta a un repositorio de GitHub; el workflow `.github/workflows/build-apk.yml`
compila y deja el APK en Actions → Artifacts.

## Uso

1. Activa el PayLoader (9090) en GoldHEN.
2. Abre la app, escribe la IP de la PS4 y toca **Conectar**.
3. Pega el enlace del PKG (Drive u otro con descarga por rangos) y toca **Enviar a PS4**.
4. Deja la app abierta hasta que la descarga termine y confirma la instalación en la PS4.

`rpi_payload.bin` ya está incluido en `app/src/main/assets/`.
