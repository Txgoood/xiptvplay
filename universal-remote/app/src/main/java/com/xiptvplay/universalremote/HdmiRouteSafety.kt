package com.xiptvplay.universalremote

internal object HdmiRouteSafety {
    fun validHdmi(app: String): Boolean = app.matches(Regex("com\\.webos\\.app\\.hdmi[1-9][0-9]*"))
    fun appForInput(id: String): String? =
        Regex("HDMI[_-]?([1-9][0-9]*)", RegexOption.IGNORE_CASE).matchEntire(id)?.groupValues?.get(1)?.let { "com.webos.app.hdmi$it" }
    fun canReturn(source: String, target: String, box: String, now: Long, observed: Long): Boolean =
        validHdmi(target) && validHdmi(box) && target != box && source == target && RouteSafety.freshSource(now, observed)
}
