package com.toolkit.qrscanner

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.toolkit.qrscanner.databinding.ActivityMainBinding

/** 工具箱主页：目前提供扫码、文件互传、剪贴板转发三个功能 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.cardScanner.setOnClickListener {
            startActivity(Intent(this, ScannerActivity::class.java))
        }
        binding.cardTransfer.setOnClickListener {
            startActivity(Intent(this, TransferActivity::class.java))
        }
        binding.cardClipboard.setOnClickListener {
            startActivity(Intent(this, TransferActivity::class.java).apply {
                putExtra(TransferActivity.EXTRA_FOCUS, TransferActivity.FOCUS_CLIPBOARD)
            })
        }
    }
}
