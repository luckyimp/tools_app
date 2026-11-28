package com.toolkit.qrscanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 供界面观察的 HTTP 服务状态 */
object TransferState {

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _ip = MutableStateFlow("")
    val ip: StateFlow<String> = _ip.asStateFlow()

    fun set(running: Boolean, ip: String) {
        _running.value = running
        _ip.value = ip
    }
}
