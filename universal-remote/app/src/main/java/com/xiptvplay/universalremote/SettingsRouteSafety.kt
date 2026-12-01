package com.xiptvplay.universalremote

internal object SettingsRouteSafety {
    const val LEASE_MS = 120000L
    fun valid(now: Long, until: Long, observed: Long, source: String, initial: String): Boolean =
        until > 0 && now < until && initial.isNotBlank() &&
        (source == initial || source == "com.webos.app.settings") &&
        RouteSafety.freshSource(now, observed)
}
