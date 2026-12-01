package com.xiptvplay.universalremote

internal object RemotePacket {
    fun button(name: String): String = "type:button\nname:$name\n\n"
}
