package com.toolkit.qrscanner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.toolkit.qrscanner.databinding.ActivityScannerBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val TAG = "QRScanner"

/** 摄像头帧和相册图片共用同一套识别配置：只认 QR_CODE */
private fun createQrScanner() = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()
)

class ScannerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScannerBinding
    private lateinit var cameraExecutor: ExecutorService

    // 结果展示期间暂停识别，避免同一二维码反复触发
    private var resultShowing = false
    private var scannedText = ""

    /** 相册选图：系统图库选择器，无需任何存储权限 */
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scanImage(uri)
    }

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(
                this,
                getString(R.string.camera_permission_denied),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()

        binding.copyButton.setOnClickListener {
            if (scannedText.isNotEmpty()) copyToClipboard(scannedText)
        }

        binding.rescanButton.setOnClickListener { resetResult() }

        binding.albumButton.setOnClickListener {
            resetResult()
            pickImage.launch("image/*")
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()

                val preview = Preview.Builder().build().also { p ->
                    p.setSurfaceProvider(binding.previewView.surfaceProvider)
                }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(cameraExecutor, QrCodeAnalyzer { text ->
                            onQrCodeDetected(text)
                        })
                    }

                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis)
            } catch (e: Exception) {
                Log.e(TAG, "相机启动失败", e)
                Toast.makeText(
                    this,
                    getString(R.string.camera_error, e.message ?: "unknown"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun resetResult() {
        binding.resultCard.visibility = View.GONE
        binding.hintText.visibility = View.VISIBLE
        scannedText = ""
        resultShowing = false
    }

    /** 从相册选中的图片里识别二维码，复用与摄像头相同的识别逻辑 */
    private fun scanImage(uri: Uri) {
        // 大图解码放后台线程，避免卡住界面
        cameraExecutor.execute {
            try {
                val image = InputImage.fromFilePath(this, uri)
                val scanner = createQrScanner()
                scanner.process(image)
                    .addOnSuccessListener(ContextCompat.getMainExecutor(this)) { barcodes ->
                        val text = barcodes.mapNotNull { it.rawValue }
                            .firstOrNull { it.isNotBlank() }
                        if (text != null) {
                            onQrCodeDetected(text)
                        } else {
                            Toast.makeText(this, R.string.qr_not_found, Toast.LENGTH_SHORT).show()
                        }
                    }
                    .addOnFailureListener(ContextCompat.getMainExecutor(this)) { e ->
                        Log.e(TAG, "相册二维码识别失败", e)
                        Toast.makeText(this, R.string.image_read_error, Toast.LENGTH_SHORT).show()
                    }
                    .addOnCompleteListener { scanner.close() }
            } catch (e: Exception) {
                Log.e(TAG, "读取相册图片失败", e)
                runOnUiThread {
                    Toast.makeText(this, R.string.image_read_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun onQrCodeDetected(text: String) {
        if (resultShowing || text.isBlank()) return
        resultShowing = true
        scannedText = text
        runOnUiThread {
            binding.resultText.text = text
            binding.resultCard.visibility = View.VISIBLE
            binding.hintText.visibility = View.GONE
            vibrate()
            Toast.makeText(this, R.string.scan_success, Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("二维码内容", text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun vibrate() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(80)
            }
        } catch (e: Exception) {
            Log.w(TAG, "震动反馈失败", e)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    /**
     * 摄像头帧分析器：只识别 QR_CODE 格式，识别后关闭 ImageProxy 继续取帧。
     */
    private class QrCodeAnalyzer(
        private val onResult: (String) -> Unit
    ) : ImageAnalysis.Analyzer {

        private val scanner = createQrScanner()

        override fun analyze(imageProxy: ImageProxy) {
            val mediaImage = imageProxy.image
            if (mediaImage == null) {
                imageProxy.close()
                return
            }

            val image = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees
            )

            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    barcodes.mapNotNull { it.rawValue }
                        .firstOrNull { it.isNotBlank() }
                        ?.let { text -> onResult(text) }
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "二维码识别失败", e)
                }
                .addOnCompleteListener { imageProxy.close() }
        }
    }

}
