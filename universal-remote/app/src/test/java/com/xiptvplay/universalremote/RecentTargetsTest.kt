package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class RecentTargetsTest {
    @Test fun deduplicatesAndLimits() {
        val entries = (1..12).map { RecentTarget("channelNumber",it.toString(),"Kanal $it") }
        val updated = RecentTargets.add(entries,entries[5])
        assertEquals(10,updated.size)
        assertEquals("6",updated.first().id)
        assertEquals(1,updated.count { it.id == "6" })
    }
    @Test fun rejectsUnknownTargets() {
        assertFalse(RecentTargets.valid(RecentTarget("app","unknown","unknown")))
        assertFalse(RecentTargets.valid(RecentTarget("channelNumber","abc","bad")))
        assertTrue(RecentTargets.valid(RecentTarget("hdmi","com.webos.app.hdmi2","HDMI 2")))
    }
}
