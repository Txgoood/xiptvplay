package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class BackgroundRouteSafetyTest {
    @Test fun onlyFreshNonHdmiSource() {
        val box = "com.webos.app.hdmi2"
        assertTrue(BackgroundRouteSafety.valid("com.webos.app.livetv", box, 1000, 999))
        assertFalse(BackgroundRouteSafety.valid(box, box, 1000, 999))
        assertFalse(BackgroundRouteSafety.valid("com.webos.app.hdmi1", box, 1000, 999))
        assertFalse(BackgroundRouteSafety.valid("com.webos.app.livetv", box, 20000, 999))
        assertFalse(BackgroundRouteSafety.valid("com.webos.app.livetv", "", 1000, 999))
    }
}
