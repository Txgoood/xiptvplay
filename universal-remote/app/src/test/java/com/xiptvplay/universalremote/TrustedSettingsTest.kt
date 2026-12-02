package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class TrustedSettingsTest {
    private val old = "192.168.3.19"
    private val dest = "192.168.3.39"
    private val sample = mapOf("box_app_$old" to "com.webos.app.hdmi2", "auto_route_$old" to true,"key_$old" to "secret","grant" to "livetv")
    @Test fun identityProfilePreservesLatestExplicitChoice() {
        val id = "sample-uuid|sample-mac"
        val values = sample + ("tv_identity_$old" to id)
        val profile = TrustedSettings.snapshot(values,old)
        assertEquals(mapOf("box_app_$dest" to "com.webos.app.hdmi2","auto_route_$dest" to true),
            TrustedSettings.copies(values + profile + ("auto_route_$dest" to false),old,dest))
        val disabled = values + profile + ("auto_route_$old" to false)
        assertEquals(false,TrustedSettings.restore(disabled + TrustedSettings.snapshot(disabled,old),dest,id)["auto_route_$dest"])
        assertTrue(TrustedSettings.restore(values + profile,dest,"other").isEmpty())
    }
    @Test fun copiesOnlyConfiguration() {
        assertEquals(mapOf("box_app_$dest" to "com.webos.app.hdmi2","auto_route_$dest" to true),TrustedSettings.copies(sample,old,dest))
        assertTrue(TrustedSettings.copies(sample + ("box_app_$dest" to "com.webos.app.hdmi1"),old,dest).isEmpty())
        assertFalse(TrustedSettings.copies(sample + ("auto_route_$dest" to false),old,dest).containsKey("auto_route_$dest"))
        assertTrue(TrustedSettings.copies(sample + ("box_app_$old" to "bad"),old,dest).isEmpty())
        assertTrue(TrustedSettings.copies(sample,old,old).isEmpty())
    }
}
