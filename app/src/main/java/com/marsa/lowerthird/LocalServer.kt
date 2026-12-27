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
    @Volatile var status = "mati"

    fun publish(layers: String) { state = System.currentTimeMillis() to layers }

    fun start(port: Int, page: ByteArray) {
        if (server?.localPort == port) return
        stop()
        try {
            val s = ServerSocket(port)
            server = s
            status = "aktif di port $port"
            thread { while (!s.isClosed) try { val c = s.accept(); thread { handle(c, page) } } catch (e: Exception) {} }
        } catch (e: Exception) { status = "GAGAL di port $port (${e.message})" }
    }

    fun stop() { server?.close(); server = null; status = "mati" }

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

class ServerService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("srv", "Server", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "srv")
        } else Notification.Builder(this)
        startForeground(1, builder.setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Server overlay aktif").build())
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        LocalServer.publish(prefs.getString("layers", "[]")!!)
        LocalServer.start(prefs.getInt("port", 8080), runCatching { assets.open("index.html").readBytes() }
            .getOrElse { "index.html belum ada di assets".toByteArray() })
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lt:server").apply { acquire() }
            wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lt:wifi").apply { acquire() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        LocalServer.stop()
        wake?.release()
        wifi?.release()
    }
}
