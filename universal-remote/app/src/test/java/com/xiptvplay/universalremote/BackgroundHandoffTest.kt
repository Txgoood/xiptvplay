package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class BackgroundHandoffTest {
    private val live = "com.webos.app.livetv"
    private val box = "com.webos.app.hdmi2"
    @Test fun onlyGrantedFreshSourceCanRetainRoute() {
        assertTrue(BackgroundRouteSafety.sameSource(live,live,box,2000L,1000L))
        assertFalse(BackgroundRouteSafety.sameSource("com.webos.app.browser",live,box,2000L,1000L))
        assertFalse(BackgroundRouteSafety.sameSource(box,box,box,2000L,1000L))
        assertFalse(BackgroundRouteSafety.sameSource(live,live,box,20000L,1000L))
        assertFalse(BackgroundRouteSafety.sameSource(live,live,"",2000L,1000L))
    }
}
