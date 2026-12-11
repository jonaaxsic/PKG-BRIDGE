# Descarga autonoma directa + registro de tareas

Objetivo: que la app entregue a la PS4 un enlace que la consola pueda descargar sola, sin que el
telefono ni el relay sigan conectados, conservando el puente como respaldo. Rama: main. Entrega:
release V1.0 con APK. Test runner: Gradle 8.10 (`gradle test`).

## Specs

S1 - Descarga autonoma cuando el enlace lo permite: si la URL final del PKG responde por rangos
sin cookies ni Referer, la PS4 debe recibir esa URL directamente y continuar sola aunque la app
se cierre o el telefono salga de la Wi-Fi. Precondicion de la app: telefono y PS4 en la misma red
para conectar y enviar; despues del envio directo la PS4 sigue en esa red y el telefono ya no
hace falta. Requisito del usuario: "la app solo sirve de puente para el link" y la consola
descarga por su cuenta.

S2 - Respaldo obligatorio: si la comprobacion directa falla (403, HTML de verificacion, timeout,
cuerpo que no es PKG), se mantiene el relay de siempre y el aviso de mantener la app abierta.

S3 - Sin regresiones en MoCha ni en SuperPSX: se conservan la cadena SuperPSX -> pagina del juego
-> MoCha, el orden de la cola, los proveedores que ya funcionan, la captura del navegador y el
guard "MoCha solo entrega desde SuperPSX", limitado a enlaces MoCha pegados o directos.

S4 - Sin envios duplicados: una misma descarga, identificada por host + content_id + tamano, no
debe enviarse dos veces. El error del payload "Ya instalado en el sistema o en cola" se trata como
tarea ya encolada, no como fallo. Un registro local en estado ACCEPTED nunca bloquea un reenvio
sin confirmar antes contra la PS4.

S5 - Version: la release es V1.0 (versionCode 10), superior a la V0.9 publicada (versionCode 9).
No se publica hasta que el usuario lo indique.

## Tasks

- T1 | S1-S2 | inline | hecho | `PkgNet.probeDirect` + decision directo/relay en `send()` (MainActivity.kt, PkgNet.kt)
- T2 | S4 | inline | hecho | registro `ConnState.tasks`, `checkTask`, `isAlreadyQueued` (ConnState.kt, MainActivity.kt)
- T3 | S3 | inline | hecho | BrowserScreen/ChainPolicy/cola sin cambios de comportamiento
- T4 | S5 | inline | hecho | versionName 1.0, versionCode 10, APK PKG-BRIDGE-V1.0.apk
- T5 | S1-S5 | pendiente | prueba en dispositivo: PS4 en Wi-Fi compartido, cerrar la app o sacar el telefono de la red y verificar avance hasta 100% en MoCha y SuperPSX

## Log

L1 - "esta sera la release V1.0 pero no la subas hasta que yo te lo diga"

L2 - Requisito de autonomia tomado del plan del usuario
`PKG-BRIDGE-plan-trabajo-V5-auditoria-y-descarga-autonoma.md` y del plan aprobado: la app entrega
el enlace, la PS4 descarga sin depender del telefono.

L3 - Auditoria: `send()` siempre llamaba a `startRelay()` y enviaba el relay; `PkgNet.inspect()` ya
resolvia y guardaba la URL firmada final en `Pkg.url`. La autonomia aparente de V0.1/V0.5/V0.9
venia del servicio en primer plano manteniendo vivo el relay.

L4 - Prueba real del enlace firmado (sin cookies): 206 Partial Content, `Content-Range: bytes
0-511/43523964928`, magic PKG `7F 43 4E 54`. Mismo resultado desde Java puro con el algoritmo de
`probeDirect`. Vigencia del enlace: 24 h desde la captura.

L5 - Defecto propio detectado y corregido: el chequeo temprano de duplicados confiaba en un
ACCEPTED persistido y bloqueaba para siempre el reenvio de una tarea que la PS4 ya habia olvidado.
Ahora solo un SUBMITTING reciente bloquea localmente; ACCEPTED se confirma con `get_task_progress`.

L6 - Verificacion: `gradle test assembleRelease` -> BUILD SUCCESSFUL, 44 tests, 0 fallos.
APK: PKG-BRIDGE-V1.0.apk, versionCode 10, versionName 1.0, SHA256
24A753A62C43D1E8A9FBC9DB95CEAC28942F2032493C4013A79CECAA587E3C96. No publicado.

L7 - Nota de limite real: la comprobacion se hace desde el telefono, no desde la PS4. Para que la
descarga directa funcione, la consola necesita su propia ruta a Internet; si usa el hotspot del
telefono, apagar el telefono corta la red por definicion.

L8 - Correccion del usuario: "todo bien salvo que los dispositivos deben estar en la misma red".
Precondicion confirmada: telefono y PS4 se comunican por la misma red para conectar y enviar (ya
figura en README). Tras el envio directo el telefono puede salir de esa red: la PS4 sigue en ella
y descarga sola. L7 se lee con esta correccion: el unico caso sin autonomia es que la PS4 se
conecte al hotspot del telefono, porque entonces la red de la PS4 es el telefono.

L9 - Defecto corregido a partir de L8: con el telefono fuera de la red, `post()` lanzaba IOException,
`watch()` la dejaba escapar y `send()` marcaba la tarea como FAILED aunque la PS4 siguiera
descargando. Ahora el modo directo se guarda en la tarea y una perdida de red solo detiene la
lectura del progreso con aviso, sin marcar fallo ni avanzar la cola. En modo puente la perdida de
red sigue siendo error real.

L10 - Verificacion final: `gradle test assembleRelease` -> BUILD SUCCESSFUL, 44 tests, 0 fallos.
APK PKG-BRIDGE-V1.0.apk SHA256 BB1FB178271368F5CC2BCBF120772F8D0EF0A3833E3BE989FC49A9ACBD7B7603.
No publicado.

L11 - CE-32942 al descargar directo desde MoCha (Dragon Ball Xenoverse 2, enlace
`https://mocha.my/share/55vTsiOXwc9jm617jSbEVp2215fzwcUC`): CE-32942-0 es "The extension of the
URL specified with 'Download a Package' > 'Package URL' or the extension of content_url...".
La cadena se mantiene (SuperPSX -> MoCha sigue siendo la unica forma de obtener el enlace); el
problema es la URL que termina en la consola: la URL firmada termina en `.pkg?token=...&expires=...`
y no en `.pkg`, por eso la consola la rechaza. En V0.9 el relay lo ocultaba porque siempre servia
`http://<celular>:<puerto>/game.pkg`. Correccion: `PkgNet.ps4DirectUrl()` entrega la URL directa con
el fragmento `#game.pkg` (no viaja al servidor) para que la URL que ve la PS4 termine en `.pkg`;
`send()` la usa solo en modo directo y el relay queda intacto como respaldo. La descarga sigue
autonoma: si el telefono se desconecta, la consola continua sola.

L12 - Limpieza del campo de URL: al borrar el texto, una URL cortada (>=10 caracteres con http)
disparaba `resolve()` y, al pedir verificacion, abria el navegador con esa URL cortada (404).
Correccion: seleccionar todo y borrar con el teclado deja el campo limpio sin abrir nada (el campo
vacio cancela lo pendiente); `resolve()` descarta el resultado si el campo cambio o se vacio en el
intermedio; `browse()` y `openBrowser()` validan que la URL sea http completa con host antes de
abrir; y `inspect()` trata un 404/410 como error de URL incompleta, nunca como NeedsBrowser.

L13 - Verificacion en la consola real (2026-12-11): el payload en 10.122.4.233:12800 acepto la
instalacion directa con la URL firmada terminada en `#game.pkg` (task_id 268435651, content_id
UP0700-CUSA05350_00-DRAGONBALLXV2000, 12246974464 bytes) y `get_task_progress` reporto
transferencia creciente con error 0: sin CE-32942 y la consola descarga sola desde el anfitrion,
sin el relay del telefono. El share original de MoCha habia expirado (410 "Share link has
expired"); se uso el enlace `/go/mocha/...` de la misma pagina `/dll-dbx2de/`, que resuelve al
mismo PKG. Compilacion final sobre el codigo definitivo: `gradle test assembleRelease` BUILD
SUCCESSFUL, versionCode 12.
