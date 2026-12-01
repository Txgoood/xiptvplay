package com.xiptvplay.universalremote

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectPolicyTest {
    @Test fun fastRetriesThenIdle() {
        assertEquals(listOf(2L,4L,8L,16L,30L,30L,30L,30L,120L), (0..8).map { ReconnectPolicy.delaySeconds(it) })
        assertEquals(120L, ReconnectPolicy.delaySeconds(Int.MAX_VALUE))
        assertEquals(2L, ReconnectPolicy.delaySeconds(-1))
    }
    @Test fun standbyBackoffIsBounded() {
        assertEquals(10L, ReconnectPolicy.standbyDelaySeconds(1))
        assertEquals(300L, ReconnectPolicy.standbyDelaySeconds(6))
        assertEquals(300L, ReconnectPolicy.standbyDelaySeconds(Int.MAX_VALUE))
    }
}
