package com.jonaaxsic.pkgbridge

import android.content.Context
import java.net.InetSocketAddress
import java.net.Socket

/** Utilidades de red hacia la consola, compartidas por la Activity y el servicio de keep-alive. */
object Console {

    fun isOpen(ip: String, port: Int, timeoutMs: Int = 1500): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
        true
    } catch (e: Exception) {
        false
    }

    /**
     * Envía el payload por el PayLoader (9090) si el servidor 12800 todavía no escucha.
     *
     * Activar el PayLoader en GoldHEN y tocar Conectar puede pasar en el mismo segundo: el
     * 9090 tarda en aceptar y el payload tarda en abrir el 12800. Se reintenta el envío
     * mientras el 9090 no acepta, y una vez enviado solo se espera: reenviarlo de nuevo
     * reiniciaría el payload en la consola.
     */
    @Synchronized
    fun loadPayload(context: Context, ip: String, waitMs: Int = 12_000) {
        if (isOpen(ip, 12800)) return
        val bytes = context.assets.open("rpi_payload.bin").use { it.readBytes() }
        val deadline = System.currentTimeMillis() + waitMs
        var sent = false
        var lastError: Exception? = null
        while (System.currentTimeMillis() < deadline) {
            if (!sent) {
                try {
                    Socket().use { s ->
                        s.connect(InetSocketAddress(ip, 9090), 4000)
                        val out = s.getOutputStream()
                        out.write(bytes)
                        out.flush()
                    }
                    sent = true
                } catch (e: Exception) {
                    lastError = e
                }
            }
            // El payload necesita unos segundos para abrir el 12800. No se reenvía mientras espera.
            for (i in 0 until 2) {
                Thread.sleep(1000)
                if (isOpen(ip, 12800)) return
            }
        }
        throw IllegalStateException(
            if (sent) {
                "El payload se envió, pero el puerto 12800 no respondió."
            } else {
                "No se pudo enviar el payload: ${lastError?.message ?: "el puerto 9090 rechazó la conexión"}"
            }
        )
    }
}
