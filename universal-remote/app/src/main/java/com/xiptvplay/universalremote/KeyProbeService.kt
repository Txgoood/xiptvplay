package com.xiptvplay.universalremote

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

class KeyProbeService : AccessibilityService() {
    companion object {
        private var instance: KeyProbeService? = null
        private var activityOwnsConnection = false
        internal fun suspendStandby() { activityOwnsConnection = true; instance?.standby?.stop() }
        internal fun resumeStandby() { activityOwnsConnection = false; refreshStandby() }
        internal fun refreshStandby() { instance?.updateStandby() }
        @Volatile internal var observer: ((String) -> Unit)? = null
        @Volatile internal var router: ((String) -> Boolean)? = null
        @Volatile internal var onExit: ((String) -> Unit)? = null
        @Volatile internal var connected = false
        internal fun clearRoute() {
            router = null
            onExit = null
        }
    }
    private val consumed = mutableSetOf<Int>()
    private lateinit var standby: StandbyConnection
    private fun updateStandby() {
        if (!::standby.isInitialized) return
        if (activityOwnsConnection || !getSharedPreferences("tv", MODE_PRIVATE).getBoolean("standby_enabled", false)) standby.stop()
        else standby.start()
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
        // Never inspect screen content.
        // Launcher transition is a conservative fallback for HOME events
        // intercepted by the operating system before accessibility.
        if (router != null && event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg == "com.google.android.tvlauncher" || pkg == "com.google.android.apps.tv.launcherx" || pkg == "com.android.tv.launcher") exitRoute("Android başlatıcı ekranı")
        }
    }
    override fun onInterrupt() { exitRoute("Erişilebilirlik kesintisi") }
    override fun onDestroy() { if (::standby.isInitialized) standby.dispose(); if (instance === this) instance = null; connected = false; exitRoute("Erişilebilirlik servisi kapandı"); consumed.clear(); super.onDestroy() }
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && consumed.remove(code)) return true
        if (code == KeyEvent.KEYCODE_HOME || code == KeyEvent.KEYCODE_POWER) {
            if (event.action == KeyEvent.ACTION_DOWN) exitRoute("HOME veya POWER")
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
