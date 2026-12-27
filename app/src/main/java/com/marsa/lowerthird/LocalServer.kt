package com.marsa.lowerthird

import android.app.*
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.*
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

object LocalServer {
    private var server: ServerSocket? = null
    @Volatile private var state = 0L to "[]"

    fun publish(layers: String) { state = System.currentTimeMillis() to layers }

    fun start(page: ByteArray) {
        if (server != null) return
        try {
            val s = ServerSocket(8080)
            server = s
            thread { while (!s.isClosed) try { val c = s.accept(); thread { handle(c, page) } } catch (e: Exception) {} }
        } catch (e: Exception) { e.printStackTrace() }
    }

    fun stop() { server?.close(); server = null }

    private fun handle(socket: Socket, page: ByteArray) {
        try {
            socket.use { c ->
                c.soTimeout = 3000
                val input = c.getInputStream().bufferedReader()
                val path = input.readLine()?.split(" ")?.getOrNull(1) ?: return
                while (!input.readLine().isNullOrEmpty()) {}
                val (v, layers) = state
                var status = "200 OK"
                var type = "text/html"
                var body = ByteArray(0)
                when {
                    path == "/" -> body = page
                    path == "/state?v=$v" -> status = "204 No Content"
                    path.startsWith("/state") -> {
                        type = "application/json"
                        body = """{"v":$v,"now":${System.currentTimeMillis()},"layers":$layers}""".toByteArray()
                    }
                    else -> status = "404 Not Found"
                }
                val head = "HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\n" +
                    "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
                c.getOutputStream().run { write(head.toByteArray()); write(body); flush() }
            }
        } catch (e: Exception) {}
    }
}

// Service agar server tetap hidup saat layar mati
class ServerService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (wake != null) return START_STICKY
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("srv", "Server", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "srv")
        } else Notification.Builder(this)
        startForeground(1, builder.setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Server overlay aktif").build())
        LocalServer.publish(getSharedPreferences("app", MODE_PRIVATE).getString("layers", "[]")!!)
        LocalServer.start(assets.open("index.html").readBytes())
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lt:server").apply { acquire() }
        wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lt:wifi").apply { acquire() }
        return START_STICKY
    }

    override fun onDestroy() {
        LocalServer.stop()
        wake?.release()
        wifi?.release()
    }
}
