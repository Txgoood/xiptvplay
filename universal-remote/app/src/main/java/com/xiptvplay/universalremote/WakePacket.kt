package com.xiptvplay.universalremote

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Locale

internal object WakePacket {
    fun normalize(value: String): String? {
        val raw = value.trim().replace(":", "").replace("-", "")
        if (!raw.matches(Regex("[0-9a-fA-F]{12}"))) return null
        val first = raw.substring(0, 2).toInt(16)
        if (first and 1 != 0 || raw.all { it == '0' }) return null
        return raw.uppercase(Locale.ROOT).chunked(2).joinToString(":")
    }
    fun bytes(mac: String): ByteArray {
        val normalized = requireNotNull(normalize(mac))
        val address = normalized.split(":").map { it.toInt(16).toByte() }.toByteArray()
        return ByteArray(102) { index -> if (index < 6) 0xff.toByte() else address[(index - 6) % 6] }
    }
    fun send(mac: String) {
        val data = bytes(mac)
        val targets = linkedSetOf(InetAddress.getByName("255.255.255.255"))
        val interfaces = NetworkInterface.getNetworkInterfaces()
        if (interfaces != null) while (interfaces.hasMoreElements()) {
            val nic = interfaces.nextElement()
            if (!nic.isUp || nic.isLoopback) continue
            for (address in nic.interfaceAddresses) {
                if (address.address.isSiteLocalAddress && address.address.address.size == 4) address.broadcast?.let { targets.add(it) }
            }
        }
        var sent = false
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (target in targets) {
                repeat(3) {
                    try {
                        socket.send(DatagramPacket(data, data.size, target, 9))
                        sent = true
                    } catch (_: java.io.IOException) { }
                }
            }
        }
        check(sent) { "Yerel ağ yayın paketi gönderilemedi." }
    }
}
