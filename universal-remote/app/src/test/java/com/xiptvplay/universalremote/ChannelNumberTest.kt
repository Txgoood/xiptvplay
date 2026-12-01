package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class ChannelNumberTest {
    @Test fun numericKeysAndEnter() {
        assertEquals(listOf("1","0","5","ENTER"),ChannelNumber.keys("105"))
        assertEquals(listOf("0","7","ENTER"),ChannelNumber.keys("07"))
        assertEquals(listOf("9","ENTER"),ChannelNumber.keys("9"))
    }
    @Test fun rejectInvalidNumbers() {
        for (number in listOf("","12345","-1","1.2","1 2","１２","1\n")) assertTrue(ChannelNumber.keys(number).isEmpty())
    }
}
