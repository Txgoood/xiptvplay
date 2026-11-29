package com.xiptvplay.app;

import android.os.Bundle;
import android.app.UiModeManager;
import android.content.res.Configuration;
import android.view.KeyEvent;
import android.view.WindowInsets;
import android.os.Build;
import android.webkit.WebView;
import android.webkit.JavascriptInterface;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    private boolean tvMode;
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(NativeCastPlugin.class);
        registerPlugin(NativeMediaPlayerPlugin.class);
        registerPlugin(NativeDownloadPlugin.class);
        registerPlugin(NativeNotificationsPlugin.class);
        registerPlugin(DownloadFilesPlugin.class);
        registerPlugin(DownloadSchedulerPlugin.class);
        registerPlugin(GoogleDriveAuthPlugin.class);
        super.onCreate(savedInstanceState);
        UiModeManager manager = (UiModeManager) getSystemService(UI_MODE_SERVICE);
        tvMode = manager != null && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        if (tvMode && getBridge() != null) {
            WebView web = getBridge().getWebView();
            web.getSettings().setUserAgentString(web.getSettings().getUserAgentString() + " XIPTV-TV");
            web.requestFocus();
            web.addJavascriptInterface(new Object() {
                @JavascriptInterface public void show() {
                    runOnUiThread(() -> {
                        if (isFinishing()) return;
                        web.evaluateJavascript("(function(){var e=document.activeElement;return !!(e && (e.tagName==='INPUT'||e.tagName==='TEXTAREA') && !e.readOnly && !e.disabled && e.getAttribute('inputmode')!=='none');})()", result -> {
                            if (!"true".equals(result)) return;
                            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (imm != null) {
                                web.requestFocus();
                                imm.restartInput(web);
                                web.postDelayed(() -> { if (!isFinishing() && web.hasFocus()) { imm.restartInput(web); imm.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT); } }, 120);
                            }
                        });
                    });
                }
            }, "XiptvKeyboard");
        }
    }
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (tvMode && getBridge() != null && (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER || event.getKeyCode() == KeyEvent.KEYCODE_ENTER || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                getBridge().getWebView().evaluateJavascript("window.dispatchEvent(new Event('xiptv-native-confirm-down'))", null);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                getBridge().getWebView().evaluateJavascript(event.isCanceled() ? "window.dispatchEvent(new Event('xiptv-native-confirm-cancel'))" : "window.dispatchEvent(new Event('xiptv-native-confirm'))", null);
            }
        }
        if (!tvMode || event.getKeyCode() != KeyEvent.KEYCODE_BACK || getBridge() == null) {
            return super.dispatchKeyEvent(event);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
            if (insets != null && insets.isVisible(WindowInsets.Type.ime())) return super.dispatchKeyEvent(event);
        }
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            if (event.getEventTime() - event.getDownTime() >= 2000) {
                moveTaskToBack(true);
            } else {
                getBridge().getWebView().evaluateJavascript("window.dispatchEvent(new Event(document.querySelector('[data-tv-keyboard]')?'xiptv-tv-keyboard-dismiss':'xiptv-tv-back'))", null);
            }
        }
        return true;
    }
}
