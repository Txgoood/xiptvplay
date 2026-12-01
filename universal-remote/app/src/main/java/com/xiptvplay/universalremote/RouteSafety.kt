package com.xiptvplay.universalremote

internal object RouteSafety {
    const val LONG_BACK_MS = 1000L
    const val SOURCE_MAX_AGE_MS = 10000L
    fun longBack(heldMs: Long): Boolean = heldMs >= LONG_BACK_MS
    fun freshSource(now: Long, observed: Long): Boolean =
        observed > 0 && now >= observed && now - observed <= SOURCE_MAX_AGE_MS
}
