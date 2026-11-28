package com.toolkit.qrscanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 剪贴板中转：只存在内存里，App 进程被杀后自动清空。
 */
object ClipboardStore {

    private const val MAX_LENGTH = 100_000

    /** 电脑 → 手机：手机 App 里复制取用 */
    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text.asStateFlow()

    /** 手机 → 电脑：电脑网页自动显示并复制 */
    private val _phoneText = MutableStateFlow("")
    val phoneText: StateFlow<String> = _phoneText.asStateFlow()

    /** 电脑端提交过来的文本 */
    fun post(value: String) {
        _text.value = value.take(MAX_LENGTH)
    }

    /** 手机端提交过来、要给电脑的文本 */
    fun postToPc(value: String) {
        _phoneText.value = value.take(MAX_LENGTH)
    }

    fun clear() {
        _text.value = ""
        _phoneText.value = ""
    }
}
