package com.xiptvplay.universalremote

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.Locale
import android.os.SystemClock

internal object LgDiscovery {
    data class Result(val addresses: List<String>,val identities: Map<String,String>)
    fun scan(): List<String> = scanDetailed().addresses
    fun scanDetailed(probeIp: String? = null): Result {
        val found = linkedSetOf<String>()
        val hints = mutableMapOf<String,MutableList<TvIdentity.Hint>>()
        val destination = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900)
        DatagramSocket().use { socket ->
            socket.soTimeout = 500
            val targets = listOf("urn:lge-com:service:webos-second-screen:1", "urn:schemas-upnp-org:device:MediaRenderer:1", TvIdentity.DIAL)
            for (target in targets) {
                val message = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n"
                val bytes = message.toByteArray(Charsets.US_ASCII)
                socket.send(DatagramPacket(bytes, bytes.size, destination))
                if (probeIp != null && LocalNetworkPolicy.privateIpv4(probeIp))
                    socket.send(DatagramPacket(bytes,bytes.size,InetSocketAddress(probeIp,1900)))
            }
            val deadline = SystemClock.elapsedRealtime() + 4500
            val buffer = ByteArray(8192)
            while (SystemClock.elapsedRealtime() < deadline && !Thread.currentThread().isInterrupted) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val response = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).lowercase(Locale.ROOT)
                    val sender = packet.address.hostAddress ?: continue
                    TvIdentity.parse(response,sender)?.let { hint -> hints.getOrPut(sender) { mutableListOf() }.add(hint) }
                    if (response.contains("webos-second-screen") || response.contains("lge-com") || response.contains("lg electronics") || response.contains("webos")) {
                        val ip = packet.address.hostAddress ?: continue
                        if (LocalNetworkPolicy.privateIpv4(ip)) found.add(ip)
                    }
                } catch (_: SocketTimeoutException) { }
            }
        }
        return Result(found.toList(),hints.mapNotNull { (ip,items) -> TvIdentity.fingerprint(items)?.let { ip to it } }.toMap())
    }
}
