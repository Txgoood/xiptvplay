package com.xiptvplay.universalremote

import org.junit.Assert.*
import org.junit.Test

class RouteSafetyTest {
    @Test fun longBackThreshold() {
        assertFalse(RouteSafety.longBack(-1))
        assertFalse(RouteSafety.longBack(999))
        assertTrue(RouteSafety.longBack(1000))
        assertTrue(RouteSafety.longBack(2000))
    }
    @Test fun rejectsMissingAndFutureSource() {
        assertFalse(RouteSafety.freshSource(100,0))
        assertFalse(RouteSafety.freshSource(100,101))
    }
    @Test fun sourceFreshnessBoundary() {
        assertTrue(RouteSafety.freshSource(10001,1))
        assertFalse(RouteSafety.freshSource(10002,1))
        assertTrue(RouteSafety.freshSource(100,100))
    }
}
