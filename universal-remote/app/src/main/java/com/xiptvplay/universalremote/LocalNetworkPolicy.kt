package com.xiptvplay.universalremote

internal object LocalNetworkPolicy {
    const val SCAN_INTERVAL_MS = 120000L
    fun privateIpv4(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } || (it.length > 1 && it.startsWith("0")) }) return false
        val p = parts.map { it.toIntOrNull() ?: -1 }
        return p.all { it in 0..255 } && (p[0] == 10 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31)
    }
    fun shouldScan(attempt: Int, now: Long, last: Long): Boolean =
        attempt >= 1 && now >= last && now - last >= (if (attempt <= 3) 15000L else SCAN_INTERVAL_MS)
}
