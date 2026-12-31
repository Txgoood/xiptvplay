package com.xiptvplay.app;

import android.app.Activity;
import android.content.Intent;
import androidx.activity.result.ActivityResult;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "NativeMediaPlayer")
public class NativeMediaPlayerPlugin extends Plugin {
    @PluginMethod
    public void lastTracks(PluginCall call) {
        String key = TrackPolicy.progressKey(call.getString("profileId","parent"),call.getString("url",""));
        com.getcapacitor.JSObject result = new com.getcapacitor.JSObject();
        result.put("info",getContext().getSharedPreferences("media_info94",0).getString(key,""));
        call.resolve(result);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        NativePlayerActivity.closeActivePlayer();
        call.resolve();
    }

    @PluginMethod
    public void play(PluginCall call) {
        String url = call.getString("url");
        if (url == null || url.trim().isEmpty()) {
            call.reject("Video adresi boş.");
            return;
        }

        Intent intent = new Intent(getContext(), NativePlayerActivity.class);
        intent.putExtra("url", url);
        intent.putExtra("profileId", call.getString("profileId","parent"));
        intent.putExtra("startMs", call.getInt("startMs",0));
        intent.putExtra("isLive", call.getBoolean("isLive", false));
        intent.putExtra("liveIndex", call.getInt("liveIndex", 0));
        if (call.getArray("liveQueue") != null) intent.putExtra("liveQueue", call.getArray("liveQueue").toString());
        intent.putExtra("isLocalFile", call.getBoolean("isLocalFile", false));
        intent.putExtra("title", call.getString("title", "XIPTV Play"));
        intent.putExtra("bufferSeconds", Math.max(3, Math.min(45, call.getInt("bufferSeconds", 15))));
        intent.putExtra("nextUrl", call.getString("nextUrl"));
        intent.putExtra("nextTitle", call.getString("nextTitle"));
        intent.putExtra("nextNextUrl", call.getString("nextNextUrl"));
        intent.putExtra("nextNextTitle", call.getString("nextNextTitle"));
        if (call.getArray("offlineEpisodeQueue") != null) {
            intent.putExtra("offlineEpisodeQueue", call.getArray("offlineEpisodeQueue").toString());
        }
        try {
            startActivityForResult(call, intent, "handlePlayerResult");
        } catch (Exception error) {
            call.reject("Yerel oynatıcı başlatılamadı.");
        }
    }

    @com.getcapacitor.annotation.ActivityCallback
    private void handlePlayerResult(PluginCall call, ActivityResult activityResult) {
        if (call == null) {
            return;
        }

        JSObject result = new JSObject();
        Intent data = activityResult == null ? null : activityResult.getData();
        boolean returnedToInline = activityResult != null
                && activityResult.getResultCode() == Activity.RESULT_OK
                && data != null
                && data.getBooleanExtra("returnedToInline", false);

        result.put("started", true);
        result.put("returnedToInline", returnedToInline);
        result.put("positionMs", data != null ? data.getLongExtra("positionMs", 0L) : 0L);
        result.put("durationMs", data != null ? data.getLongExtra("durationMs", 0L) : 0L);
        result.put("sameMedia", data != null && data.getBooleanExtra("sameMedia", false));
        if (data != null && data.hasExtra("history")) {
            try {
                result.put("history", new org.json.JSONArray(data.getStringExtra("history")));
            } catch (org.json.JSONException ignored) {
                // Eski oynatıcı sonuçları tek konum bilgisi taşır.
            }
        }
        call.resolve(result);
    }
}
