package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class LocalNetworkPolicyTest {
    @Test fun localAddressesOnly() {
        for (ip in listOf("192.168.3.12","10.0.0.5","172.16.0.1","172.31.0.1")) assertTrue(ip,LocalNetworkPolicy.privateIpv4(ip))
        for (ip in listOf("8.8.8.8","172.32.0.1","127.0.0.1","192.168.1.256","192.168.01.2","192.168.1.+2","192.168.1.2/path","::1")) assertFalse(ip,LocalNetworkPolicy.privateIpv4(ip))
    }
    @Test fun scansAreRateLimited() {
        assertFalse(LocalNetworkPolicy.shouldScan(0,120000,0))
        assertFalse(LocalNetworkPolicy.shouldScan(2,14999,0))
        assertTrue(LocalNetworkPolicy.shouldScan(1,15000,0))
        assertTrue(LocalNetworkPolicy.shouldScan(1,0,-120000))
        assertFalse(LocalNetworkPolicy.shouldScan(4,119999,0))
        assertTrue(LocalNetworkPolicy.shouldScan(4,120000,0))
    }
}
