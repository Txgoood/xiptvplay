package com.xiptvplay.universalremote
internal data class RecentTarget(val kind: String,val id: String,val title: String)
internal object RecentTargets {
    fun valid(t: RecentTarget): Boolean = when(t.kind) {
        "channelNumber" -> ChannelNumber.keys(t.id).isNotEmpty()
        "hdmi" -> HdmiRouteSafety.validHdmi(t.id)
        else -> false
    }
    fun add(items: List<RecentTarget>, target: RecentTarget): List<RecentTarget> =
        if (!valid(target)) items.filter(::valid).take(10)
        else (listOf(target) + items.filter { valid(it) && !(it.kind == target.kind && it.id == target.id) }).take(10)
}
