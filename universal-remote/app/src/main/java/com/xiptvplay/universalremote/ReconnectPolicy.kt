package com.xiptvplay.universalremote

/** Bounded exponential backoff; never stop retrying a previously paired TV solely because it is offline. */
internal object ReconnectPolicy {
    const val FAST_ATTEMPTS = 8
    fun delaySeconds(attempt: Int): Long =
        if (attempt >= FAST_ATTEMPTS) 120L else (2L shl attempt.coerceIn(0, 4)).coerceAtMost(30L)
    fun standbyDelaySeconds(attempt: Int): Long =
        (5L shl attempt.coerceIn(0, 6)).coerceAtMost(300L)
}
