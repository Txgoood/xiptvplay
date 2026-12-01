package com.xiptvplay.universalremote
import android.view.KeyEvent
internal object RemoteKeyMap {
    fun name(code: Int): String? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> "UP"
        KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"
        KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> "ENTER"
        KeyEvent.KEYCODE_BACK -> "BACK"
        else -> null
    }
}
