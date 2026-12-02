package com.xiptvplay.universalremote
import org.junit.Assert.*
import org.junit.Test
class AddressMigrationTest {
    @Test fun copiesOnlyNonSecurityDataWithoutOverwrite() {
        val old = "192.168.3.12"; val dest = "192.168.3.13"
        val entries = mapOf("favorites_$old" to "old", "favorites_$dest" to "new",
            "recent_targets_$old" to "history", "input_label_${old}_HDMI_1" to "PS5",
            "key_$old" to "secret", "box_app_$old" to "hdmi2", "auto_route_$old" to true)
        assertEquals(listOf(old),AddressMigration.sources(entries.keys,dest))
        assertEquals(mapOf("recent_targets_$dest" to "history","input_label_${dest}_HDMI_1" to "PS5"),AddressMigration.copies(entries,old,dest))
        val plan = AddressMigration.plan(entries,old,dest)
        assertEquals(1,plan.preserved)
        assertEquals(3,AddressMigration.plan(entries + plan.copies,old,dest).preserved)
        assertTrue(AddressMigration.plan(entries + plan.copies,old,dest).copies.isEmpty())
        assertTrue(AddressMigration.copies(entries,old,old).isEmpty())
        assertTrue(AddressMigration.copies(entries,old,"8.8.8.8").isEmpty())
    }
    @Test fun mergesEmptyAndExistingFavoritesWithoutDuplicates() {
        val old = "192.168.3.12"; val dest = "192.168.3.19"
        val a = """{"kind":"channelNumber","id":"66","title":"old"}"""
        val b = """{"kind":"channelNumber","id":"66","title":"new"}"""
        val c = """{"kind":"channelNumber","id":"24","title":"other"}"""
        val entries = mapOf("favorites_$old" to "[$a,$c]", "favorites_$dest" to "[$b]")
        val merged = org.json.JSONArray(AddressMigration.copies(entries,old,dest).getValue("favorites_$dest"))
        assertEquals(2,merged.length())
        assertEquals("new",merged.getJSONObject(0).getString("title"))
        assertEquals("24",merged.getJSONObject(1).getString("id"))
        val empty = entries + ("favorites_$dest" to "[]")
        assertEquals(2,org.json.JSONArray(AddressMigration.copies(empty,old,dest).getValue("favorites_$dest")).length())
        assertTrue(AddressMigration.copies(entries + AddressMigration.copies(entries,old,dest),old,dest).isEmpty())
        assertTrue(AddressMigration.copies(entries + ("favorites_$dest" to "invalid"),old,dest).isEmpty())
    }
}
