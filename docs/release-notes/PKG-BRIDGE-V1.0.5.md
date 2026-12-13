# PKG BRIDGE V1.0.5

## Relay estable en cualquier Wi-Fi doméstica

- **La descarga ya no se corta cuando la red parpadea.** Antes el Relay copiaba el PKG en vivo, una
  sola vez: si el enlace de origen o la Wi-Fi se interrumpían, se cerraba una respuesta que ya
  estaba anunciada y la PS4 marcaba el cuerpo como incompleto (CE-32918-3). Ahora reabre el origen
  con `Range: bytes=<enviado>-` y continúa escribiendo en la misma conexión desde el byte exacto.
- **Reintentos acotados y aviso claro.** Se reintenta un número limitado de veces con una pausa
  corta. Si el servidor del enlace ignora los rangos al reanudar, la app lo avisa y deja que la
  consola reinicie su propia petición en vez de servir datos corruptos.
- **El Relay sobrevive a la pantalla apagada.** Vive fuera de la pantalla principal, se reengancha
  al volver a la app y no se cierra si hay una transferencia activa. Mientras sirve, mantiene un
  wake lock parcial y un Wi-Fi lock de alto rendimiento (permiso normal `WAKE_LOCK`).
- **Seis conexiones a la vez.** BGFT pide varios rangos en paralelo; el servidor admite hasta seis
  conexiones y cierra las extra en vez de dejar hilos colgados.
- **Diagnóstico visible.** El panel muestra las reconexiones, a qué MB se cortó el origen y avisa
  cuando el tamaño que declara la cabecera del PKG (0x430) no coincide con el que entrega el
  servidor: un enlace truncado nunca va a instalar, aunque la descarga "termine".

## Pie del actualizador

- El pie pasa a ser una tarjeta con esquinas superiores redondeadas y más aire abajo, para que el
  botón no quede pegado al gesto de navegación del sistema.
- El botón dice siempre **Actualizar**. Cuando ya estás al día, tocarlo vuelve a comprobar la
  última release en vez de quedar deshabilitado. La línea de estado sigue mostrando
  "Estás al día (V1.0.5)".

## Lo incluido en V1.0.4

- Cancelar una descarga en la PS4 ya no bloquea el reenvío de esa tarea.
- Reintento de conexión con el Payload Server y verificación real del estado al volver a la app.

## Nota sobre CE-32918-3

Ese código aparece cuando la consola recibe un PKG incompleto o cortado. Con este Relay reanudable,
un corte de red deja de producir un cuerpo truncado: la conexión se reabre donde quedó. Si el
error persiste, revisá que el enlace entregue el archivo completo (la app avisa si el tamaño no
coincide) y que el teléfono y la consola sigan en la misma red durante el Relay.
