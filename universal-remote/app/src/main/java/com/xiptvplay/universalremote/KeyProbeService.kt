package com.xiptvplay.universalremote

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

class KeyProbeService : AccessibilityService() {
    companion object {
        private var instance: KeyProbeService? = null
        private var activityOwnsConnection = false
        internal fun suspendStandby() { activityOwnsConnection = true; instance?.standby?.stop() }
        internal fun resumeStandby(source: String? = null) { activityOwnsConnection = false; instance?.updateStandby(source) }
        internal fun refreshStandby() { instance?.updateStandby() }
        internal fun standbyStatus(): String = if (activityOwnsConnection) "uygulama bağlantıyı yönetiyor" else instance?.let { if (it::standby.isInitialized) it.standby.status else "hazırlanıyor" } ?: "servis bağlı değil"
        @Volatile internal var observer: ((String) -> Unit)? = null
        @Volatile internal var router: ((String) -> Boolean)? = null
        @Volatile internal var onExit: ((String) -> Unit)? = null
        @Volatile internal var connected = false
        @Volatile internal var onHdmiHome: (() -> Unit)? = null
        @Volatile internal var onIdleHome: (() -> Unit)? = null
        @Volatile internal var onCancelIdleHome: (() -> Unit)? = null
        internal fun clearRoute() {
            router = null
            onExit = null
        }
    }
    private val consumed = mutableSetOf<Int>()
    private lateinit var standby: StandbyConnection
    private fun updateStandby(source: String? = null) {
        if (!::standby.isInitialized) return
        if (activityOwnsConnection || !getSharedPreferences("tv", MODE_PRIVATE).getBoolean("standby_enabled", false)) standby.stop()
        else standby.start(source)
    }
    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
        instance = this
        if (!::standby.isInitialized) standby = StandbyConnection(this)
        updateStandby()
    }
    private fun exitRoute(reason: String) {
        val exit = onExit
        clearRoute()
        exit?.invoke(reason)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Android's background launcher is not evidence of an LG source change.
        // Explicit HOME, long BACK and fresh LG source checks govern routing.
    }
    override fun onInterrupt() { onCancelIdleHome?.invoke(); onHdmiHome = null; exitRoute("Erişilebilirlik kesintisi"); if (::standby.isInitialized) { standby.stop(); updateStandby() } }
    override fun onDestroy() { onCancelIdleHome?.invoke(); onHdmiHome = null; if (::standby.isInitialized) standby.dispose(); if (instance === this) instance = null; connected = false; exitRoute("Erişilebilirlik servisi kapandı"); consumed.clear(); super.onDestroy() }
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && consumed.remove(code)) return true
        if (code == KeyEvent.KEYCODE_HOME || code == KeyEvent.KEYCODE_POWER) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                onCancelIdleHome?.invoke()
                if (::standby.isInitialized) standby.cancelIdleHome()
                val hadRoute = router != null
                val hdmiHome = if (code == KeyEvent.KEYCODE_HOME && !hadRoute) onHdmiHome else null
                onHdmiHome = null
                exitRoute(if (code == KeyEvent.KEYCODE_HOME) "HOME" else "POWER")
                if (hdmiHome != null) hdmiHome.invoke()
                else if (code == KeyEvent.KEYCODE_HOME && !hadRoute) {
                    if (activityOwnsConnection) onIdleHome?.invoke()
                    else if (::standby.isInitialized) standby.requestIdleHome()
                }
            }
            return false
        }
        val name = RemoteKeyMap.name(code) ?: return false
        if (event.action != KeyEvent.ACTION_DOWN) return false
        observer?.invoke("Tuş testi: " + KeyEvent.keyCodeToString(code))
        if (code == KeyEvent.KEYCODE_BACK && event.repeatCount > 0 && consumed.contains(code)) {
            if (RouteSafety.longBack(event.eventTime - event.downTime)) exitRoute("Uzun Geri basışı")
            return true
        }
        if (event.repeatCount > 0 && !consumed.contains(code)) return false
        val send = router ?: return consumed.contains(code)
        if (try { send(name) } catch (_: Exception) { false }) {
            consumed.add(code)
            return true
        }
        exitRoute("Kumanda komutu gönderilemedi")
        return consumed.contains(code)
    }
}
