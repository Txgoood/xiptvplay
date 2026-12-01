package com.xiptvplay.universalremote
internal object BackgroundRouteSafety {
    fun validBox(box: String): Boolean = box.matches(Regex("com\\.webos\\.app\\.hdmi[1-9][0-9]*"))
    fun valid(source: String, box: String, now: Long, observed: Long): Boolean =
        validBox(box) && source.isNotBlank() && source != box && !source.contains("hdmi", true) && RouteSafety.freshSource(now, observed)
}
