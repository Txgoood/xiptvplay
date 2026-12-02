package com.xiptvplay.universalremote
internal object BackgroundRouteSafety {
    fun grantFresh(now: Long, deadline: Long): Boolean = now >= 0L && deadline > now
    fun validBox(box: String): Boolean = box.matches(Regex("com\\.webos\\.app\\.hdmi[1-9][0-9]*"))
    fun sameSource(source: String, granted: String, box: String, now: Long, observed: Long): Boolean =
        source == granted && valid(source, box, now, observed)
    fun valid(source: String, box: String, now: Long, observed: Long): Boolean =
        validBox(box) && source.isNotBlank() && source != box && !source.contains("hdmi", true) && RouteSafety.freshSource(now, observed)
}
