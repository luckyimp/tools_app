package com.toolkit.qrscanner

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.toolkit.qrscanner.databinding.ActivityTransferBinding
import kotlinx.coroutines.launch

class TransferActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTransferBinding

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startServiceSafely()
        else Toast.makeText(this, "需要通知权限才能显示服务状态与访问地址", Toast.LENGTH_LONG).show()
    }

    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            FileShareManager.setFolder(uri)
            updateFolderStatus()
            Toast.makeText(this, "已选择下载文件夹", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTransferBinding.inflate(layoutInflater)
        setContentView(binding.root)

        FileShareManager.init(this)

        binding.toggleButton.setOnClickListener { onToggleClicked() }
        binding.copyAddressButton.setOnClickListener { copyAddress() }
        binding.qrCodeButton.setOnClickListener { showQrDialog() }
        binding.chooseFolderButton.setOnClickListener { chooseFolder() }
        binding.copyClipboardButton.setOnClickListener { copyClipboardText() }
        binding.readClipboardButton.setOnClickListener { readPhoneClipboard() }
        binding.sendToPcButton.setOnClickListener { sendToPc() }

        updateFolderStatus()
        observeState()

        if (intent.getBooleanExtra(EXTRA_SHOW_QR, false)) {
            showQrDialog()
        } else if (intent.getStringExtra(EXTRA_FOCUS) == FOCUS_CLIPBOARD) {
            binding.rootScroll.post {
                binding.rootScroll.scrollTo(0, binding.clipboardCard.top)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SHOW_QR, false)) {
            showQrDialog()
        } else if (intent.getStringExtra(EXTRA_FOCUS) == FOCUS_CLIPBOARD) {
            binding.rootScroll.post {
                binding.rootScroll.scrollTo(0, binding.clipboardCard.top)
            }
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TransferState.running.collect { running ->
                    binding.statusText.text = getString(if (running) R.string.service_on else R.string.service_off)
                    binding.statusDot.setBackgroundResource(
                        if (running) R.drawable.bg_status_dot_on else R.drawable.bg_status_dot_off
                    )
                    binding.toggleButton.text = getString(
                        if (running) R.string.stop_service else R.string.start_service
                    )
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TransferState.ip.collect { url ->
                    binding.addressText.text = if (url.isEmpty()) {
                        getString(R.string.address_placeholder)
                    } else {
                        url
                    }
                    binding.copyAddressButton.isEnabled = url.isNotEmpty()
                    binding.qrCodeButton.isEnabled = url.isNotEmpty()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ClipboardStore.text.collect { text ->
                    binding.clipboardText.text = text.ifEmpty { getString(R.string.clipboard_empty) }
                    binding.copyClipboardButton.isEnabled = text.isNotEmpty()
                }
            }
        }
    }

    private fun onToggleClicked() {
        if (TransferState.running.value) {
            stopService(Intent(this, HttpTransferService::class.java).setAction(HttpTransferService.ACTION_STOP))
        } else {
            if (!FileShareManager.hasFolder()) {
                Toast.makeText(this, "请先选择「下载」文件夹", Toast.LENGTH_LONG).show()
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
            startServiceSafely()
        }
    }

    private fun startServiceSafely() {
        val intent = Intent(this, HttpTransferService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun copyAddress() {
        val url = TransferState.ip.value
        if (url.isEmpty()) return
        copyText(url)
        Toast.makeText(this, "访问地址已复制", Toast.LENGTH_SHORT).show()
    }

    /** 弹出访问地址二维码，方便别人直接扫码打开 */
    private fun showQrDialog() {
        val url = TransferState.ip.value
        if (url.isEmpty()) return
        val bitmap = try {
            QrCodeGenerator.generate(url)
        } catch (e: Exception) {
            Log.e(TAG, "生成二维码失败", e)
            Toast.makeText(this, R.string.qr_generate_error, Toast.LENGTH_SHORT).show()
            return
        }
        val view = layoutInflater.inflate(R.layout.dialog_qr, null)
        view.findViewById<ImageView>(R.id.qrImage).setImageBitmap(bitmap)
        view.findViewById<TextView>(R.id.qrUrlText).text = url
        AlertDialog.Builder(this)
            .setView(view)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun copyClipboardText() {
        val text = ClipboardStore.text.value
        if (text.isEmpty()) return
        copyText(text)
        Toast.makeText(this, "已复制到手机剪贴板", Toast.LENGTH_SHORT).show()
    }

    /** 读取手机系统剪贴板，填进输入框让用户确认后再发送 */
    private fun readPhoneClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = try {
            cm.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(this)
                ?.toString()
                .orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (text.isEmpty()) {
            Toast.makeText(this, "手机剪贴板里没有文字", Toast.LENGTH_SHORT).show()
        } else {
            binding.sendTextInput.setText(text)
            Toast.makeText(this, "已读取，可修改后发送到电脑", Toast.LENGTH_SHORT).show()
        }
    }

    /** 手机 → 电脑：写入同进程内存，电脑网页轮询自动取到 */
    private fun sendToPc() {
        val text = binding.sendTextInput.text?.toString().orEmpty()
        if (text.isBlank()) {
            Toast.makeText(this, "请先输入或读取要发送的文字", Toast.LENGTH_SHORT).show()
            return
        }
        ClipboardStore.postToPc(text)
        if (TransferState.running.value) {
            Toast.makeText(this, "已发送，电脑网页会自动显示", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "已暂存，开启 HTTP 服务后电脑才能看到", Toast.LENGTH_LONG).show()
        }
    }

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("工具箱", text))
    }

    private fun chooseFolder() {
        val initialUri = try {
            DocumentsContract.buildTreeDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Download"
            )
        } catch (_: Exception) {
            null
        }
        pickFolder.launch(initialUri)
    }

    private fun updateFolderStatus() {
        val tree = FileShareManager.getTreeUri()
        val name = try {
            tree?.let { DocumentsContract.getTreeDocumentId(it).substringAfterLast(':') }
        } catch (_: Exception) {
            null
        }
        binding.folderStatusText.text = if (name.isNullOrEmpty()) {
            getString(R.string.folder_not_set)
        } else {
            getString(R.string.folder_set, name)
        }
    }

    companion object {
        const val EXTRA_FOCUS = "extra_focus"
        const val FOCUS_CLIPBOARD = "clipboard"
        const val EXTRA_SHOW_QR = "extra_show_qr"
        private const val TAG = "TransferActivity"
    }
}
