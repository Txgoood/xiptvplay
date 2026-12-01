package com.xiptvplay.universalremote

internal object ChannelNumber {
    fun keys(number: String): List<String> =
        if (number.length in 1..4 && number.all { it in '0'..'9' }) number.map { it.toString() } + "ENTER" else emptyList()
}
