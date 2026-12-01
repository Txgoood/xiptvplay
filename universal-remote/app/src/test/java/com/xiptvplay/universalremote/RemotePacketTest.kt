package com.xiptvplay.universalremote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
class RemotePacketTest {
    @Test fun buttonUsesRealLineBreaks() {
        assertEquals("type:button\nname:DOWN\n\n", RemotePacket.button("DOWN"))
        assertFalse(RemotePacket.button("6").contains("\\n"))
        assertEquals("type:button\nname:6\n\n", RemotePacket.button("6"))
    }
}
