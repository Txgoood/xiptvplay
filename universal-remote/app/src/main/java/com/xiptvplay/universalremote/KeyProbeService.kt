package com.xiptvplay.universalremote
import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
class KeyProbeService : AccessibilityService() {
    companion object {
        @Volatile internal var observer: ((String) -> Unit)? = null
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && RemoteKeyMap.name(event.keyCode) != null) {
            observer?.invoke("Tuş testi: " + KeyEvent.keyCodeToString(event.keyCode))
        }
        return false
    }
}
