package com.xiptvplay.universalremote

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.Locale
import android.os.SystemClock

internal object LgDiscovery {
    fun scan(): List<String> {
        val found = linkedSetOf<String>()
        val destination = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900)
        DatagramSocket().use { socket ->
            socket.soTimeout = 500
            val targets = listOf("urn:lge-com:service:webos-second-screen:1", "urn:schemas-upnp-org:device:MediaRenderer:1")
            for (target in targets) {
                val message = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n"
                val bytes = message.toByteArray(Charsets.US_ASCII)
                socket.send(DatagramPacket(bytes, bytes.size, destination))
            }
            val deadline = SystemClock.elapsedRealtime() + 4500
            val buffer = ByteArray(8192)
            while (SystemClock.elapsedRealtime() < deadline && !Thread.currentThread().isInterrupted) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val response = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).lowercase(Locale.ROOT)
                    if (response.contains("webos-second-screen") || response.contains("lge-com") || response.contains("lg electronics") || response.contains("webos")) {
                        val ip = packet.address.hostAddress ?: continue
                        if (packet.address.isSiteLocalAddress && packet.address.address.size == 4) found.add(ip)
                    }
                } catch (_: SocketTimeoutException) { }
            }
        }
        return found.toList()
    }
}
