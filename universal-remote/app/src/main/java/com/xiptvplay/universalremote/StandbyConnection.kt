package com.xiptvplay.universalremote

import android.content.Context
import android.os.Handler
import android.os.Looper
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** Optional idle connection; routing only after an explicit, fresh activity handoff. */
internal class StandbyConnection(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).pingInterval(25, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var enabled = false
    var status = "kapalı"
        private set
    private var pointer: WebSocket? = null
    private var pointerReady = false
    private var grant: String? = null
    private var grantUntil = 0L
    private var routed = false
    private var routedSource = ""
    private var source = ""
    private var sourceAt = 0L
    private var box = ""
    private var pollId: String? = null
    private var pollAt = 0L
    private var controlReady = false
    private fun recordEvent(message: String) {
        prefs.edit().putString("standby_last_event",message + " / " + java.util.Date().toString()).apply()
        android.util.Log.i("XIPTVRemote",message)
    }
    private val grantTimeout = Runnable {
        if (grant != null) { recordEvent("Kumanda devri zaman aşımı"); revoke() }
    }
    private val poll = object : Runnable {
        override fun run() {
            if (!enabled || !controlReady) return
            val now = android.os.SystemClock.elapsedRealtime()
            if (routed && !BackgroundRouteSafety.sameSource(source, routedSource, box, now, sourceAt)) {
                recordEvent("Kaynak doğrulaması eskidi; kumanda serbest bırakıldı"); revoke()
            }
            if (grant != null && !BackgroundRouteSafety.grantFresh(now, grantUntil)) { recordEvent("Kumanda devri zaman aşımı"); revoke() }
            if (routed || grant != null) {
                if (pollId == null || now - pollAt >= 6000L) {
                    val id = "standby-source-" + java.util.UUID.randomUUID()
                    pollId = id; pollAt = now
                    if (!send("com.webos.applicationManager/getForegroundAppInfo", id)) {
                        recordEvent("Kaynak sorgusu gönderilemedi"); revoke(); return
                    }
                }
                handler.postDelayed(this, 2000L)
            }
        }
    }
    private fun send(uri: String, id: String, payload: JSONObject = JSONObject()): Boolean =
        socket?.send(JSONObject().put("type","request").put("id",id).put("uri","ssap://$uri").put("payload",payload).toString()) == true
    private fun revoke() {
        if (routed) KeyProbeService.clearRoute()
        if (routed || grant != null) status = "LG hazır; kumanda devri kapalı"
        handler.removeCallbacks(grantTimeout)
        routed = false; routedSource = ""; grant = null; sourceAt = 0L; pollId = null
        pointerReady = false; pointer?.cancel(); pointer = null
        handler.removeCallbacks(poll)
    }
    private fun maybeRoute() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (routed || !pointerReady || grant != source || !BackgroundRouteSafety.grantFresh(now, grantUntil) ||
            !BackgroundRouteSafety.valid(source, box, now, sourceAt)) return
        grant = null; routed = true; routedSource = source
        status = "Arka plan kumandası etkin: $source"
        handler.removeCallbacks(grantTimeout)
        recordEvent("Arka plan kumandası etkin: $source")
        KeyProbeService.router = { name ->
            val mapped = if (prefs.getBoolean("channel_keys", false) && source == "com.webos.app.livetv") when(name) {
                "UP" -> "CHANNELUP"; "DOWN" -> "CHANNELDOWN"; else -> name
            } else name
            val ws = pointer
            routed && pointerReady && BackgroundRouteSafety.sameSource(source, routedSource, box, android.os.SystemClock.elapsedRealtime(), sourceAt) &&
                ws != null && ws.queueSize() <= 8192L && ws.send(RemotePacket.button(mapped))
        }
        KeyProbeService.onExit = { reason ->
            recordEvent("Arka plan çıkışı: $reason")
            revoke()
            if ((reason == "HOME" || reason == "Uzun Geri basışı") && BackgroundRouteSafety.validBox(box))
                send("system.launcher/launch", "standby-return", JSONObject().put("id", box))
        }
    }
    private var generation = 0
    private var attempt = 0
    private val retry = Runnable { connect() }
    fun start(source: String? = null) {
        if (enabled && source == null) return
        if (enabled) stop()
        grant = source
        grantUntil = android.os.SystemClock.elapsedRealtime() + 15000L
        if (source != null) { recordEvent("Arka plan bağlantısı hazırlanıyor"); handler.postDelayed(grantTimeout,15000L) }
        enabled = true
        status = "bağlantı hazırlanıyor"
        attempt = 0
        connect()
    }
    fun stop() {
        enabled = false
        status = "kapalı"
        revoke(); controlReady = false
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
        if (key.isBlank() || !LocalNetworkPolicy.privateIpv4(ip)) {
            enabled = false
            status = "kayıtlı eşleştirme gerekli"
            return
        }
        status = "LG bağlantısı kuruluyor"
        box = prefs.getString("box_app_$ip", "") ?: ""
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
                        controlReady = true
                        status = "LG eşleştirmesi hazır"
                        attempt = 0
                        if (grant != null) {
                            if (!BackgroundRouteSafety.validBox(box) || !BackgroundRouteSafety.grantFresh(android.os.SystemClock.elapsedRealtime(), grantUntil) ||
                                !send("com.webos.service.networkinput/getPointerInputSocket", "standby-pointer")) {
                                recordEvent("Kumanda devri hazırlığı başarısız"); revoke()
                            } else {
                                handler.removeCallbacks(poll); handler.post(poll)
                            }
                        }
                    } else if (msg.optString("type") == "error" || msg.optJSONObject("payload")?.optString("pairingType") == "PROMPT") {
                        if (!registered) { stop(); status = "eşleştirme onayı gerekli" } else revoke()
                    } else if (registered) {
                        val payload = msg.optJSONObject("payload") ?: JSONObject()
                        val id = msg.optString("id")
                        if (pollId != null && id == pollId) {
                            pollId = null
                            source = payload.optString("appId")
                            sourceAt = android.os.SystemClock.elapsedRealtime()
                            if (!BackgroundRouteSafety.valid(source, box, sourceAt, sourceAt) ||
                                (grant != null && grant != source) || (routed && source != routedSource)) {
                                recordEvent("LG kaynağı değişti veya doğrulanamadı; kumanda serbest bırakıldı"); revoke()
                            }
                            else maybeRoute()
                        } else if (id == "standby-pointer" && grant != null) {
                            val url = payload.optString("socketPath")
                            val req = try { Request.Builder().url(url).build() } catch (_: Exception) { null }
                            if (req == null || req.url.host != ip || req.url.port !in listOf(3000,3001)) { revoke(); return@post }
                            pointer = client.newWebSocket(req, object : WebSocketListener() {
                                override fun onOpen(webSocket: WebSocket, response: Response) {
                                    handler.post {
                                        if (!enabled || token != generation || pointer !== webSocket || grant == null) { webSocket.cancel(); return@post }
                                        pointerReady = true; maybeRoute()
                                    }
                                }
                                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { handler.post { if (token == generation && pointer === webSocket) { recordEvent("Kumanda soketi bağlantısı kesildi"); revoke() } } }
                                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { handler.post { if (token == generation && pointer === webSocket) revoke() } }
                                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
                            })
                        }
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
        if (grant != null || routed) recordEvent("Arka plan bağlantısı kesildi; kumanda serbest bırakıldı")
        revoke(); controlReady = false
        socket?.cancel(); socket = null
        attempt = (attempt + 1).coerceAtMost(6)
        handler.removeCallbacks(retry)
        val delay = ReconnectPolicy.standbyDelaySeconds(attempt)
        status = "LG bekleniyor ($delay sn)"
        handler.postDelayed(retry, delay * 1000L)
    }
}
