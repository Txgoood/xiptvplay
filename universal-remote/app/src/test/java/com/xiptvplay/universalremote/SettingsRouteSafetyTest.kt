package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class SettingsRouteSafetyTest {
    @Test fun explicitLeaseRequiresFreshAndMatchingSource() {
        val box = "com.webos.app.hdmi2"
        assertTrue(SettingsRouteSafety.valid(1000, 120000, 999, box, box))
        assertTrue(SettingsRouteSafety.valid(1000, 120000, 999, "com.webos.app.settings", box))
        assertFalse(SettingsRouteSafety.valid(120000, 120000, 119999, box, box))
        assertFalse(SettingsRouteSafety.valid(20000, 120000, 999, box, box))
        assertFalse(SettingsRouteSafety.valid(1000, 120000, 999, "com.webos.app.hdmi1", box))
        assertFalse(SettingsRouteSafety.valid(1000, 0, 999, box, box))
    }
}
