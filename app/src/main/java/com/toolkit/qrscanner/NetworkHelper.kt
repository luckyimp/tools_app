package com.toolkit.qrscanner

import android.content.Context
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkHelper {

    /**
     * 获取本机在局域网中的 IPv4 地址，优先返回 wlan0。
     */
    fun getLocalIp(context: Context): String {
        var fallback: String? = null
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback || ni.name.contains("dummy", true)) continue
                val addresses = ni.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        if (ni.name.equals("wlan0", true)) return host
                        if (fallback == null) fallback = host
                    }
                }
            }
        } catch (_: Exception) {
            // 忽略，继续走 WifiManager 兜底
        }

        try {
            @Suppress("DEPRECATION")
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            val ip = wm?.connectionInfo?.ipAddress ?: 0
            if (ip != 0) {
                fallback = String.format(
                    "%d.%d.%d.%d",
                    ip and 0xFF,
                    ip shr 8 and 0xFF,
                    ip shr 16 and 0xFF,
                    ip shr 24 and 0xFF
                )
            }
        } catch (_: Exception) {
            // 忽略
        }

        return fallback ?: "127.0.0.1"
    }
}
