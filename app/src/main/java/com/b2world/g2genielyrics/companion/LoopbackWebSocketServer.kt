package com.b2world.g2genielyrics.companion

import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * 아주 가벼운 RFC 6455 WebSocket 서버.
 *
 *  - InetAddress.getByName("127.0.0.1") 로만 바인딩한다 → 이 휴대폰 밖에서는 접속할 수 없다.
 *  - 클라이언트로 JSON 텍스트 프레임만 보내고, 클라이언트의 ping(0x9)에는 pong(0xA)으로 답한다.
 *  - 외부 라이브러리 없이 ServerSocket + 스레드 1개(클라이언트당 1개)로 동작한다.
 */
class LoopbackWebSocketServer(
    private val port: Int = AppPrefs.PORT,
    private val host: String = AppPrefs.HOST,
    private val stateProvider: () -> String,
    private val onClientsChanged: (Int) -> Unit = {},
) {
    private val running = AtomicBoolean(false)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null
    private val clients = CopyOnWriteArrayList<Client>()

    val clientCount: Int get() = clients.size
    val isRunning: Boolean get() = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val ss = ServerSocket()
        try {
            ss.reuseAddress = true
            // 루프백(127.0.0.1) 에만 바인딩 — 이 기기 밖으로 열리지 않는다.
            ss.bind(InetSocketAddress(InetAddress.getByName(host), port), 4)
        } catch (e: Exception) {
            running.set(false)
            try {
                ss.close()
            } catch (_: IOException) {
            }
            throw e
        }
        serverSocket = ss
        acceptThread = thread(start = true, isDaemon = true, name = "g2genie-ws-accept") {
            acceptLoop(ss)
        }
        Log.i(TAG, "loopback WebSocket listening on ws://$host:$port")
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        for (c in clients.toList()) c.close()
        clients.clear()
        onClientsChanged(0)
        acceptThread?.interrupt()
        acceptThread = null
    }

    /** 연결된 모든 G2 앱에 같은 텍스트를 보낸다. */
    fun broadcast(text: String) {
        for (c in clients) c.sendText(text)
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running.get()) {
            val socket: Socket = try {
                ss.accept()
            } catch (e: IOException) {
                if (running.get()) Log.w(TAG, "accept failed", e)
                break
            }
            thread(start = true, isDaemon = true, name = "g2genie-ws-client") {
                handleClient(socket)
            }
        }
    }

    private fun handleClient(socket: Socket) {
        var client: Client? = null
        try {
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            if (!performHandshake(input, output)) {
                try {
                    socket.close()
                } catch (_: IOException) {
                }
                return
            }
            val c = Client(socket, output)
            client = c
            clients.add(c)
            onClientsChanged(clients.size)
            // 연결 직후 현재 상태를 바로 보낸다.
            val first = try {
                stateProvider()
            } catch (e: Exception) {
                TrackSnapshot.idleJson()
            }
            c.sendText(first)
            readLoop(c, input)
        } catch (e: Exception) {
            Log.d(TAG, "client ended: ${e.message}")
        } finally {
            val c = client
            if (c != null) {
                clients.remove(c)
                c.close()
                onClientsChanged(clients.size)
            } else {
                try {
                    socket.close()
                } catch (_: IOException) {
                }
            }
        }
    }

    // ───────────────────────────── WebSocket 핸드셰이크 ─────────────────────────────

    private fun readHttpHeader(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var matched = 0
        // 종료 시퀀스: \r\n\r\n
        while (buf.size() < 16 * 1024) {
            val b = input.read()
            if (b == -1) return null
            buf.write(b)
            if (b == '\r'.code) {
                matched = if (matched == 2) 3 else 1
            } else if (b == '\n'.code) {
                matched = if (matched == 3) 4 else if (matched == 1) 2 else 0
                if (matched == 4) return buf.toString(Charsets.ISO_8859_1.name())
            } else {
                matched = 0
            }
        }
        return null
    }

    private fun performHandshake(input: InputStream, output: OutputStream): Boolean {
        val header = readHttpHeader(input) ?: return false
        val lines = header.split("\r\n")
        if (lines.isEmpty() || !lines[0].startsWith("GET ")) return false
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
            }
        }
        val key = headers["sec-websocket-key"] ?: return false
        val upgrade = headers["upgrade"]?.lowercase() ?: ""
        if (!upgrade.contains("websocket")) return false
        val accept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1")
                .digest((key + WS_GUID).toByteArray(Charsets.US_ASCII))
        )
        val response = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $accept\r\n" +
            "\r\n"
        output.write(response.toByteArray(Charsets.US_ASCII))
        output.flush()
        return true
    }

    // ───────────────────────────── 프레임 읽기 ─────────────────────────────

    private fun readLoop(client: Client, input: InputStream) {
        while (running.get() && !client.closed) {
            val b0 = input.read()
            if (b0 == -1) break
            val b1 = input.read()
            if (b1 == -1) break
            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var length = (b1 and 0x7F).toLong()
            if (length == 126L) {
                val hi = input.read()
                val lo = input.read()
                if (hi == -1 || lo == -1) break
                length = ((hi shl 8) or lo).toLong()
            } else if (length == 127L) {
                var l = 0L
                var ok = true
                repeat(8) {
                    val b = input.read()
                    if (b == -1) ok = false
                    l = (l shl 8) or b.toLong()
                }
                if (!ok) break
                length = l
            }
            if (length < 0 || length > 1_048_576L) break
            val mask = if (masked) ByteArray(4).also { readFully(input, it) } else null
            val payload = ByteArray(length.toInt()).also { readFully(input, it) }
            if (mask != null) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                }
            }
            when (opcode) {
                0x8 -> break // close
                0x9 -> client.sendPong(payload) // ping → pong
                0xA -> Unit // pong — 무시
                0x1 -> Unit // 클라이언트 텍스트 메시지 — 이 프로토콜에서는 쓰지 않는다
                else -> Unit
            }
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) throw IOException("EOF")
            off += n
        }
    }

    private fun encodeFrame(opcode: Int, payload: ByteArray): ByteArray {
        val len = payload.size
        val header: ByteArray
        when {
            len < 126 -> header = byteArrayOf((0x80 or opcode).toByte(), len.toByte())
            len <= 0xFFFF -> header = byteArrayOf(
                (0x80 or opcode).toByte(),
                126,
                (len shr 8 and 0xFF).toByte(),
                (len and 0xFF).toByte(),
            )
            else -> {
                val h = ByteArray(10)
                h[0] = (0x80 or opcode).toByte()
                h[1] = 127
                var l = len.toLong()
                for (i in 9 downTo 2) {
                    h[i] = (l and 0xFF).toByte()
                    l = l ushr 8
                }
                header = h
            }
        }
        val out = ByteArray(header.size + len)
        System.arraycopy(header, 0, out, 0, header.size)
        System.arraycopy(payload, 0, out, header.size, len)
        return out
    }

    private inner class Client(val socket: Socket, private val output: OutputStream) {
        private val writeLock = Any()

        @Volatile
        var closed: Boolean = false
            private set

        fun sendText(text: String) {
            if (closed) return
            val payload = text.toByteArray(Charsets.UTF_8)
            synchronized(writeLock) {
                try {
                    output.write(encodeFrame(0x1, payload))
                    output.flush()
                } catch (e: IOException) {
                    markClosed()
                }
            }
        }

        fun sendPong(payload: ByteArray) {
            if (closed) return
            synchronized(writeLock) {
                try {
                    output.write(encodeFrame(0xA, payload))
                    output.flush()
                } catch (e: IOException) {
                    markClosed()
                }
            }
        }

        fun close() {
            if (closed) return
            synchronized(writeLock) {
                if (!closed) {
                    try {
                        output.write(encodeFrame(0x8, ByteArray(0)))
                        output.flush()
                    } catch (_: IOException) {
                    }
                }
                markClosed()
            }
        }

        private fun markClosed() {
            closed = true
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }
    }

    companion object {
        private const val TAG = "G2GenieWsServer"
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    }
}
