package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class TvIdentityTest {
    private val u = "12345678-1234-1234-1234-123456789abc"
    private fun reply(service:String, extra:String = "", ip:String = "192.168.3.19") =
        "HTTP/1.1 200 OK\r\nST: $service\r\nUSN: uuid:$u::$service\r\nLOCATION: http://$ip:1566/\r\n$extra\r\n"
    @Test fun twoHintsAndUniqueAddress() {
        val ip = "192.168.3.19"
        val first = TvIdentity.parse(reply(TvIdentity.SECOND),ip)!!
        val second = TvIdentity.parse(reply(TvIdentity.DIAL,"WAKEUP: MAC=aa:bb:cc:dd:ee:ff;Timeout=60"),ip)!!
        val id = TvIdentity.fingerprint(listOf(first,second))!!
        assertNull(TvIdentity.fingerprint(listOf(first)))
        assertNull(TvIdentity.fingerprint(listOf(first,second,second.copy(id="11:22:33:44:55:66"))))
        assertEquals(ip,TvIdentity.uniqueMatch(id,"192.168.3.12",mapOf(ip to id)))
        assertNull(TvIdentity.uniqueMatch(id,"192.168.3.12",mapOf(ip to id,"192.168.3.20" to id)))
        assertNull(TvIdentity.uniqueMatch(id,"192.168.3.12",mapOf(ip to "other")))
        assertNull(TvIdentity.parse(reply(TvIdentity.SECOND,ip="192.168.3.12"),ip))
    }
}
