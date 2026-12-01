package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class HdmiRouteSafetyTest {
    @Test fun knownHdmiIdsOnly() {
        assertEquals("com.webos.app.hdmi1", HdmiRouteSafety.appForInput("HDMI_1"))
        assertEquals("com.webos.app.hdmi2", HdmiRouteSafety.appForInput("hdmi2"))
        assertNull(HdmiRouteSafety.appForInput("AV_1"))
        assertNull(HdmiRouteSafety.appForInput("HDMI_0"))
    }
    @Test fun homeReturnOnlyFromConfirmedExternalHdmi() {
        val target = "com.webos.app.hdmi1"
        val box = "com.webos.app.hdmi2"
        assertTrue(HdmiRouteSafety.canReturn(target,target,box,1000,999))
        assertFalse(HdmiRouteSafety.canReturn(box,target,box,1000,999))
        assertFalse(HdmiRouteSafety.canReturn(target,target,box,20000,999))
        assertFalse(HdmiRouteSafety.canReturn(box,box,box,1000,999))
    }
}
