package com.xiptvplay.universalremote

import android.content.Context
import android.os.Handler
import android.os.Looper
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** Optional idle connection only. Never captures keys or launches TV content. */
internal class StandbyConnection(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var enabled = false
    private var generation = 0
    private var attempt = 0
    private val retry = Runnable { connect() }
    fun start() {
        if (enabled) return
        enabled = true
        attempt = 0
        connect()
    }
    fun stop() {
        enabled = false
        generation++
        handler.removeCallbacksAndMessages(null)
        socket?.cancel()
        socket = null
    }
    fun dispose() {
        stop()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
    private fun connect() {
        if (!enabled) return
        val ip = prefs.getString("host", "") ?: ""
        val key = prefs.getString("key_$ip", "") ?: ""
        val p = ip.split(".").map { it.toIntOrNull() ?: -1 }
        if (key.isBlank() || p.size != 4 || p.any { it !in 0..255 } ||
            !(p[0] == 10 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31)) return
        val token = ++generation
        socket = client.newWebSocket(Request.Builder().url("ws://$ip:3000").build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                handler.post {
                    if (!enabled || token != generation) { ws.cancel(); return@post }
                    val permissions = JSONArray(listOf("LAUNCH","LAUNCH_WEBAPP","CONTROL_INPUT_TEXT","CONTROL_MOUSE_AND_KEYBOARD","CONTROL_INPUT_TV","CONTROL_INPUT_JOYSTICK","READ_INSTALLED_APPS","READ_INPUT_DEVICE_LIST","READ_CURRENT_CHANNEL","CONTROL_TV_SCREEN","CONTROL_AUDIO","READ_RUNNING_APPS","CONTROL_POWER"))
                    val manifest = JSONObject().put("manifestVersion",1).put("appVersion",BuildConfig.VERSION_NAME).put("permissions",permissions)
                    ws.send(JSONObject().put("type","register").put("id","standby-register").put("payload",JSONObject().put("client-key",key).put("manifest",manifest)).toString())
                    handler.postDelayed({ if (enabled && token == generation && !registered) failed(token) }, 10000)
                }
            }
            private var registered = false
            override fun onMessage(ws: WebSocket, text: String) {
                handler.post {
                    if (!enabled || token != generation) return@post
                    val msg = try { JSONObject(text) } catch (_: Exception) { return@post }
                    if (msg.optString("type") == "registered") {
                        registered = true
                        attempt = 0
                    } else if (msg.optString("type") == "error" || msg.optJSONObject("payload")?.optString("pairingType") == "PROMPT") {
                        stop()
                    }
                }
            }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) { handler.post { failed(token) } }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) { handler.post { failed(token) } }
            override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code,null) }
        })
    }
    private fun failed(token: Int) {
        if (!enabled || token != generation) return
        generation++
        socket?.cancel(); socket = null
        attempt = (attempt + 1).coerceAtMost(6)
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, ReconnectPolicy.standbyDelaySeconds(attempt) * 1000L)
    }
}
