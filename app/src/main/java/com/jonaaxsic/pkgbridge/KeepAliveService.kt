package com.jonaaxsic.pkgbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Mantiene viva la conexion con la consola mientras la Activity no este visible.
 *
 * Android exige una notificacion permanente para que el proceso no lo mate en segundo plano;
 * el usuario la aprobo. El costo es un TCP connect cada 45 segundos, que es insignificante
 * para la bateria.
 *
 * Si el servidor 12800 se cayo, vuelve a cargar el payload solo, para que no haya que
 * activar y desactivar nada en la consola.
 */
class KeepAliveService : Service() {

    @Volatile private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())
        running = true
        worker = Thread {
            var failures = 0
            var lastRelay = false
            while (running) {
                val host = ConnState.host
                val relay = ConnState.relaySession?.active == true
                if (relay != lastRelay) {
                    lastRelay = relay
                    startForeground(NOTIFICATION_ID, buildNotification())
                }
                if (host.isNotEmpty() && ConnState.conn == Conn.ON) {
                    // Dos fallos seguidos con un timeout mas largo: un pico de latencia no
                    // debe reenviar el payload. Y nunca se reenvia durante un Relay activo:
                    // reiniciar el payload en plena descarga corta la transferencia.
                    if (!Console.isOpen(host, 12800, timeoutMs = 3000)) {
                        failures += 1
                        if (!relay && failures >= 2) {
                            try {
                                Console.loadPayload(this, host)
                                failures = 0
                            } catch (e: Exception) {
                                // La consola no responde: se reintenta en el proximo ciclo.
                            }
                        }
                    } else {
                        failures = 0
                    }
                }
                try {
                    Thread.sleep(PING_MS)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                CHANNEL_ID, "Conexion con la consola", NotificationManager.IMPORTANCE_MIN
            )
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val text = if (ConnState.relaySession?.active == true) {
            "Transfiriendo por Relay a ${ConnState.host}."
        } else {
            "Conectado con ${ConnState.host}. La descarga sigue en la consola."
        }
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_ps4icon)
                .setContentTitle("PKG BRIDGE")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_ps4icon)
                .setContentTitle("PKG BRIDGE")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .build()
        }
    }

    companion object {
        private const val CHANNEL_ID = "keepalive"
        private const val NOTIFICATION_ID = 1
        private const val PING_MS = 45_000L

        fun start(context: Context) {
            val i = Intent(context, KeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, KeepAliveService::class.java))
        }
    }
}

