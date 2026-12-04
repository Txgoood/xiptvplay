package com.xiptvplay.universalremote

/** One explicit HOME press, bound to the connection and a fresh source reply. */
internal data class IdleHomeRequest(val id: String, val generation: Int, val ip: String, val box: String, val deadline: Long) {
    fun allows(replyId: String, currentGeneration: Int, currentIp: String, currentBox: String,
               optedIn: Boolean, source: String, now: Long): Boolean =
        optedIn && replyId == id && generation == currentGeneration && ip == currentIp &&
        box == currentBox && BackgroundRouteSafety.validBox(box) &&
        source == "com.webos.app.livetv" && BackgroundRouteSafety.grantFresh(now,deadline)
}
