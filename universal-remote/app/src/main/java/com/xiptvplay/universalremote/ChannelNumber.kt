package com.xiptvplay.universalremote

internal object ChannelNumber {
    const val SETTLE_MS = 2200L
    fun delayAfter(current: String, next: String): Long = if (next == "ENTER" && current != "ENTER") 650L else 450L
    fun keys(number: String): List<String> =
        if (number.length in 1..4 && number.all { it in '0'..'9' }) number.map { it.toString() } + "ENTER" else emptyList()
}
