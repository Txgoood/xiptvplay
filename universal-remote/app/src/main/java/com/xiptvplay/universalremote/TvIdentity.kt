package com.xiptvplay.universalremote

import java.util.Locale

/** LAN discovery identifiers are hints, not cryptographic authentication. */
internal object TvIdentity {
    const val SECOND = "urn:lge-com:service:webos-second-screen:1"
    const val DIAL = "urn:dial-multiscreen-org:service:dial:1"
    private val uuid = Regex("uuid:([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(?:::.*)?")
    private val mac = Regex("(?:^|[; ]|^)mac=([0-9a-f]{2}(?::[0-9a-f]{2}){5})(?:;|$)")
    data class Hint(val service: String,val id: String)
    fun parse(raw: String, ip: String): Hint? {
        if (!LocalNetworkPolicy.privateIpv4(ip)) return null
        val lines = raw.lineSequence().toList()
        if (lines.firstOrNull()?.trim()?.uppercase(Locale.ROOT) != "HTTP/1.1 200 OK") return null
        val headers = linkedMapOf<String,String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon > 0) {
                val name = line.substring(0,colon).trim().lowercase(Locale.ROOT)
                val value = line.substring(colon+1).trim().lowercase(Locale.ROOT)
                if (headers.containsKey(name) && headers[name] != value) return null
                headers[name] = value
            }
        }
        val service = headers["st"] ?: return null
        if (service != SECOND && service != DIAL) return null
        val loc = try { java.net.URI(headers["location"] ?: return null) } catch (_: Exception) { return null }
        if (loc.scheme != "http" || loc.host != ip || loc.userInfo != null) return null
        val usn = headers["usn"] ?: return null
        if (!usn.endsWith("::$service")) return null
        val id = uuid.matchEntire(usn)?.groupValues?.get(1) ?: return null
        if (service == SECOND) return Hint(service,id)
        val address = mac.find(headers["wakeup"] ?: "")?.groupValues?.get(1) ?: return null
        if (address == "00:00:00:00:00:00" || address == "ff:ff:ff:ff:ff:ff") return null
        return Hint(service,address)
    }
    fun fingerprint(hints: Collection<Hint>): String? {
        val u = hints.filter { it.service == SECOND }.map { it.id }.distinct()
        val m = hints.filter { it.service == DIAL }.map { it.id }.distinct()
        return if (u.size == 1 && m.size == 1) "${u.single()}|${m.single()}" else null
    }
    fun uniqueMatch(saved: String?, old: String, discovered: Map<String,String>): String? {
        if (saved.isNullOrBlank()) return null
        val matches = discovered.filter { (ip,id) -> LocalNetworkPolicy.privateIpv4(ip) && id == saved }.keys
        return matches.singleOrNull()?.takeIf { it != old }
    }
}
