package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class StandbyTimingTest {
    @Test fun expiresAtDeadline() {
        assertTrue(BackgroundRouteSafety.grantFresh(14999,15000))
        assertFalse(BackgroundRouteSafety.grantFresh(15000,15000))
        assertFalse(BackgroundRouteSafety.grantFresh(15001,15000))
        assertFalse(BackgroundRouteSafety.grantFresh(-1,15000))
    }
    @Test fun routeCannotFollowSourceChange() {
        assertFalse(BackgroundRouteSafety.sameSource("com.webos.app.hdmi2","com.webos.app.livetv","com.webos.app.hdmi2",1000,1000))
        assertFalse(BackgroundRouteSafety.sameSource("com.webos.app.other","com.webos.app.livetv","com.webos.app.hdmi2",1000,1000))
    }
}
