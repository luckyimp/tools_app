package com.toolkit.qrscanner

import android.util.Log
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 极简 HTTP/1.1 服务：只实现文件互传和剪贴板需要的路由。
 * 上传/下载全程流式处理，不经内存，无文件大小限制。
 */
internal class TinyHttpServer(
    private val port: Int,
    private val handler: RequestHandler
) : Closeable {

    data class Request(
        val method: String,
        val path: String,
        val params: Map<String, String>,
        val headers: Map<String, String>,
        val body: InputStream,
        val contentLength: Long,
        val remoteIp: String
    )

    data class Response(
        val status: String = "200 OK",
        val contentType: String = "text/html; charset=utf-8",
        val body: ByteArray = ByteArray(0),
        val stream: InputStream? = null,
        val streamLength: Long = 0,
        val headers: Map<String, String> = emptyMap()
    )

    fun interface RequestHandler {
        fun handle(request: Request): Response
    }

    private val serverSocket = ServerSocket()
    private val pool: ExecutorService = Executors.newCachedThreadPool()
    @Volatile
    private var running = false

    fun start() {
        serverSocket.reuseAddress = true
        serverSocket.bind(InetSocketAddress(port))
        running = true
        pool.execute {
            while (running) {
                try {
                    val client = serverSocket.accept()
                    client.soTimeout = 60_000
                    pool.execute { serve(client) }
                } catch (e: IOException) {
                    if (!running) break
                    Log.w(TAG, "accept 失败", e)
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        try {
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            // 逐字节读请求头：绝不能预读请求体，否则上传文件会被吃掉字节
            val requestLine = readLineExact(input) ?: return
            val first = requestLine.split(" ")
            if (first.size < 2) return
            val method = first[0].uppercase()
            val target = first[1]

            val headers = HashMap<String, String>()
            while (true) {
                val line = readLineExact(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            val length = headers["content-length"]?.toLongOrNull()?.coerceAtLeast(0) ?: 0L
            val qIndex = target.indexOf('?')
            val path = if (qIndex >= 0) target.substring(0, qIndex) else target
            val params = if (qIndex >= 0) parseQuery(target.substring(qIndex + 1)) else emptyMap()

            val response = handler.handle(
                Request(
                    method = method,
                    path = path,
                    params = params,
                    headers = headers,
                    body = input,
                    contentLength = length,
                    remoteIp = socket.inetAddress?.hostAddress ?: ""
                )
            )
            writeResponse(output, response)
        } catch (e: Exception) {
            Log.w(TAG, "处理请求异常", e)
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    /** 只读到 \r\n 为止，不多读一个字节 */
    private fun readLineExact(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val result = HashMap<String, String>()
        query.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (pair.isEmpty()) return@forEach
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            try {
                result[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            } catch (_: Exception) {
                // 忽略非法编码
            }
        }
        return result
    }

    private fun writeResponse(output: OutputStream, response: Response) {
        val bytes = response.body
        val length = response.stream?.let { response.streamLength } ?: bytes.size.toLong()

        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(response.status).append("\r\n")
        head.append("Content-Type: ").append(response.contentType).append("\r\n")
        head.append("Content-Length: ").append(length).append("\r\n")
        head.append("Cache-Control: no-store\r\n")
        head.append("Connection: close\r\n")
        response.headers.forEach { (k, v) -> head.append(k).append(": ").append(v).append("\r\n") }
        head.append("\r\n")

        output.write(head.toString().toByteArray(StandardCharsets.UTF_8))
        if (response.stream != null) {
            response.stream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    output.write(buffer, 0, n)
                }
            }
        } else {
            output.write(bytes)
        }
        output.flush()
    }

    override fun close() {
        running = false
        try { serverSocket.close() } catch (_: Exception) {}
        pool.shutdownNow()
    }

    companion object {
        private const val TAG = "TinyHttpServer"
    }
}
