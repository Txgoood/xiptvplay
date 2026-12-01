package com.xiptvplay.universalremote

import org.junit.Assert.*
import org.junit.Test

class WakePacketTest {
    @Test fun normalizesMacFormats() {
        assertEquals("AA:BB:CC:DD:EE:FE", WakePacket.normalize("aa-bb-cc-dd-ee-fe"))
        assertEquals("AA:BB:CC:DD:EE:FE", WakePacket.normalize("aabbccddeefe"))
        assertEquals("AA:BB:CC:DD:EE:FE", WakePacket.normalize("AA:BB:CC:DD:EE:FE"))
    }
    @Test fun rejectsInvalidAddresses() {
        for (value in listOf("", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF", "01:00:00:00:00:00", "GG:BB:CC:DD:EE:FF", "123456")) {
            assertNull(value, WakePacket.normalize(value))
        }
    }
    @Test fun magicPacketHasCorrectHeaderAndSixteenMacCopies() {
        val packet = WakePacket.bytes("02:11:22:33:44:55")
        val mac = byteArrayOf(2,17,34,51,68,85)
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { 0xff.toByte() }, packet.copyOfRange(0,6))
        repeat(16) { i -> assertArrayEquals(mac, packet.copyOfRange(6+i*6,12+i*6)) }
    }
    @Test(expected = IllegalArgumentException::class) fun invalidMacCannotCreatePacket() {
        WakePacket.bytes("invalid")
    }
}
