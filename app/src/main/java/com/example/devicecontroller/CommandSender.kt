package com.example.devicecontroller

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL

/** Nagpapadala ng command sa device. Blocking ito, kaya tawagin sa background thread. */
object CommandSender {

    fun send(
        host: String,
        port: Int,
        protocol: Protocol,
        path: String,
        payload: String
    ): String = when (protocol) {
        Protocol.HTTP_GET -> http(host, port, path, payload, post = false)
        Protocol.HTTP_POST -> http(host, port, path, payload, post = true)
        Protocol.TCP -> tcp(host, port, payload)
        Protocol.UDP -> udp(host, port, payload)
    }

    private fun bracket(host: String): String =
        if (host.contains(":") && !host.startsWith("[")) "[$host]" else host

    private fun http(host: String, port: Int, path: String, payload: String, post: Boolean): String {
        val p = when {
            path.isBlank() -> "/"
            path.startsWith("/") -> path
            else -> "/$path"
        }
        val conn = URL("http://${bracket(host)}:$port$p").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            if (post) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                val t = payload.trimStart()
                val contentType =
                    if (t.startsWith("{") || t.startsWith("[")) "application/json" else "text/plain"
                conn.setRequestProperty("Content-Type", contentType)
                conn.outputStream.use { it.write(payload.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty().take(1000)
            return "HTTP $code $body".trim()
        } finally {
            conn.disconnect()
        }
    }

    private fun tcp(host: String, port: Int, payload: String): String {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 3000)
            socket.soTimeout = 1500
            socket.getOutputStream().apply {
                write((payload + "\n").toByteArray())
                flush()
            }
            return try {
                val buf = ByteArray(1024)
                val n = socket.getInputStream().read(buf)
                if (n > 0) String(buf, 0, n).trim() else "Naipadala (walang sagot)"
            } catch (e: SocketTimeoutException) {
                "Naipadala (walang sagot)"
            }
        }
    }

    private fun udp(host: String, port: Int, payload: String): String {
        DatagramSocket().use { socket ->
            socket.soTimeout = 1500
            val data = payload.toByteArray()
            socket.send(DatagramPacket(data, data.size, InetAddress.getByName(host), port))
            return try {
                val buf = ByteArray(1024)
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                String(packet.data, 0, packet.length).trim()
            } catch (e: SocketTimeoutException) {
                "Naipadala (walang sagot)"
            }
        }
    }
}
