package com.toolkit.qrscanner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.nio.charset.StandardCharsets

/**
 * 局域网文件互传 + 剪贴板转发的后台服务。
 * 由用户手动开启/关闭；进程被杀即停止，不做自重启。
 */
class HttpTransferService : Service() {

    private var server: TinyHttpServer? = null

    override fun onCreate() {
        super.onCreate()
        FileShareManager.init(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTransfer()
                return START_NOT_STICKY
            }
            ACTION_COPY -> {
                copyAddressToClipboard()
                return START_NOT_STICKY
            }
            ACTION_QR -> {
                showQrActivity()
                return START_NOT_STICKY
            }
        }

        if (server == null) startTransfer()
        return START_NOT_STICKY
    }

    private fun startTransfer() {
        val ip = NetworkHelper.getLocalIp(this)
        val url = "http://$ip:$PORT"

        try {
            FileShareManager.cleanupTempFiles()

            val tiny = TinyHttpServer(PORT) { request -> handleRequest(request) }
            tiny.start()
            server = tiny
            TransferState.set(true, url)

            startForegroundCompat(buildNotification(url))
            Log.i(TAG, "HTTP 服务已启动：$url")
        } catch (e: Exception) {
            Log.e(TAG, "HTTP 服务启动失败", e)
            Toast.makeText(this, "启动失败：${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun stopTransfer() {
        try {
            server?.close()
        } catch (_: Exception) {
        }
        server = null
        TransferState.set(false, "")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Log.i(TAG, "HTTP 服务已停止")
    }

    private fun handleRequest(request: TinyHttpServer.Request): TinyHttpServer.Response {
        val path = request.path
        return when {
            path == "/" && request.method == "GET" -> html(
                WebPages.homePage(ClipboardStore.phoneText.value)
            )

            path == "/files" && request.method == "GET" -> html(
                WebPages.indexPage(
                    files = FileShareManager.listFiles(),
                    folderReady = FileShareManager.hasFolder(),
                    msg = request.params["msg"]
                )
            )

            path == "/clipboard" && request.method == "GET" -> html(
                WebPages.clipboardPage(
                    fromPc = ClipboardStore.text.value,
                    fromPhone = ClipboardStore.phoneText.value,
                    msg = request.params["msg"]
                )
            )

            path == "/clipboard/live" && request.method == "GET" -> plainText(
                ClipboardStore.phoneText.value
            )

            path == "/clipboard" && request.method == "POST" -> {
                val text = readBodyText(request)
                ClipboardStore.post(text)
                redirect("/clipboard?msg=" + encode("已发送到手机，请在 App 内复制"))
            }

            path == "/upload" && request.method == "POST" -> handleUpload(request)

            path == "/download" && request.method == "GET" -> handleDownload(request)

            path == "/delete" && request.method == "GET" -> {
                val name = request.params["name"] ?: ""
                val file = FileShareManager.findByName(name)
                if (file != null) FileShareManager.delete(file.uri)
                redirect("/files?msg=" + encode(if (file != null) "已删除：$name" else "文件不存在"))
            }

            else -> TinyHttpServer.Response(
                status = "404 Not Found",
                contentType = "text/plain; charset=utf-8",
                body = "404 Not Found".toByteArray(StandardCharsets.UTF_8)
            )
        }
    }

    /** 流式接收上传：写入 .qrpart 临时文件，成功后改回正式名 */
    private fun handleUpload(request: TinyHttpServer.Request): TinyHttpServer.Response {
        if (!FileShareManager.hasFolder()) {
            return redirect("/files?msg=" + encode("请先在手机 App 中选择 Download 文件夹"))
        }

        val fileName = sanitize(request.params["name"] ?: "unnamed.bin")
        val tempUri = FileShareManager.createTempFile(FileShareManager.tempNameFor(fileName))
            ?: return redirect("/files?msg=" + encode("无法创建临时文件"))

        var success = false
        try {
            FileShareManager.openOutput(tempUri)?.use { output ->
                val input = request.body
                val buffer = ByteArray(64 * 1024)
                var remaining = request.contentLength
                while (remaining > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    output.write(buffer, 0, n)
                    remaining -= n
                }
                output.flush()
                success = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "写入上传文件失败", e)
        }

        if (!success) {
            FileShareManager.delete(tempUri)
            return redirect("/files?msg=" + encode("上传失败，请重试"))
        }

        if (!FileShareManager.commitTemp(tempUri, fileName)) {
            FileShareManager.delete(tempUri)
            return redirect("/files?msg=" + encode("保存失败，请重试"))
        }

        return redirect("/files?msg=" + encode("已保存：$fileName"))
    }

    /** 流式下载文件 */
    private fun handleDownload(request: TinyHttpServer.Request): TinyHttpServer.Response {
        val name = request.params["name"] ?: ""
        val file = FileShareManager.findByName(name)
            ?: return TinyHttpServer.Response(
                status = "404 Not Found",
                contentType = "text/plain; charset=utf-8",
                body = "文件不存在".toByteArray(StandardCharsets.UTF_8)
            )

        val stream = FileShareManager.openInput(file)
            ?: return TinyHttpServer.Response(
                status = "500 Internal Server Error",
                contentType = "text/plain; charset=utf-8",
                body = "无法读取文件".toByteArray(StandardCharsets.UTF_8)
            )

        val mime = guessMime(name)
        val encodedName = encode(name).replace("+", "%20")
        return TinyHttpServer.Response(
            status = "200 OK",
            contentType = mime,
            stream = stream,
            streamLength = file.size,
            headers = mapOf(
                "Content-Disposition" to "attachment; filename=\"$encodedName\"; filename*=UTF-8''$encodedName"
            )
        )
    }

    /** 按字节数读取请求体，再统一 UTF-8 解码，避免中文被截断 */
    private fun readBodyText(request: TinyHttpServer.Request): String {
        return try {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var remaining = request.contentLength
            while (remaining > 0) {
                val n = request.body.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n <= 0) break
                out.write(buffer, 0, n)
                remaining -= n
            }
            String(out.toByteArray(), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun sanitize(name: String): String {
        val cleaned = name.trim().replace("/", "_").replace("\\", "_")
        return cleaned.ifEmpty { "unnamed.bin" }.take(200)
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/x-rar-compressed"
            "7z" -> "application/x-7z-compressed"
            "txt", "log", "json", "xml", "csv", "md" -> "text/plain; charset=utf-8"
            "html", "htm" -> "text/html; charset=utf-8"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    private fun html(content: String) = TinyHttpServer.Response(
        contentType = "text/html; charset=utf-8",
        body = content.toByteArray(StandardCharsets.UTF_8)
    )

    /** 供电脑网页轮询，不加缓存，返回手机发给电脑的原文 */
    private fun plainText(content: String) = TinyHttpServer.Response(
        contentType = "text/plain; charset=utf-8",
        body = content.toByteArray(StandardCharsets.UTF_8),
        headers = mapOf("Cache-Control" to "no-store")
    )

    private fun redirect(location: String) = TinyHttpServer.Response(
        status = "302 Found",
        contentType = "text/plain; charset=utf-8",
        headers = mapOf("Location" to location)
    )

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "文件互传服务",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "显示局域网访问地址与服务控制" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(url: String): Notification {
        val openIntent = Intent(this, TransferActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val copyPi = servicePendingIntent(1, ACTION_COPY)
        val qrPi = servicePendingIntent(2, ACTION_QR)
        val stopPi = servicePendingIntent(3, ACTION_STOP)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_transfer)
            .setContentTitle("互传服务已开启")
            .setContentText(url)
            .setStyle(NotificationCompat.BigTextStyle().bigText("电脑浏览器打开：\n$url"))
            .setContentIntent(openPi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_stat_transfer, "复制地址", copyPi)
            .addAction(R.drawable.ic_stat_transfer, "二维码", qrPi)
            .addAction(R.drawable.ic_stat_transfer, "停止服务", stopPi)

        return builder.build()
    }

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent {
        val intent = Intent(this, HttpTransferService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /** 通知栏点「二维码」：打开互传页并立即弹出地址二维码 */
    private fun showQrActivity() {
        val intent = Intent(this, TransferActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(TransferActivity.EXTRA_SHOW_QR, true)
        }
        startActivity(intent)
    }

    private fun copyAddressToClipboard() {
        val url = TransferState.ip.value
        if (url.isEmpty()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("互传地址", url))
        Toast.makeText(this, "地址已复制：$url", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        try {
            server?.close()
        } catch (_: Exception) {
        }
        server = null
        TransferState.set(false, "")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val PORT = 8080
        const val ACTION_STOP = "com.toolkit.qrscanner.STOP_TRANSFER"
        const val ACTION_COPY = "com.toolkit.qrscanner.COPY_ADDRESS"
        const val ACTION_QR = "com.toolkit.qrscanner.SHOW_QR"
        private const val CHANNEL_ID = "transfer_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "HttpTransferService"
    }
}
