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
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val discovery = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var scanRunning = false
    private var lastScan = -LocalNetworkPolicy.SCAN_INTERVAL_MS
    private fun scanIdentity(ip: String): LgDiscovery.Result {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        val lock = try { wifi?.createMulticastLock("lg-standby-discovery") } catch (_: Exception) { null }
        return try {
            try { lock?.acquire() } catch (_: Exception) {}
            LgDiscovery.scanDetailed(ip)
        } catch (_: Exception) { LgDiscovery.Result(emptyList(),emptyMap()) }
        finally { if (lock?.isHeld == true) lock.release() }
    }
    private fun learnIdentity(ip: String,token: Int) {
        if (prefs.contains("tv_identity_$ip") || scanRunning) return
        scanRunning = true
        discovery.execute {
            val result = scanIdentity(ip)
            handler.post {
                scanRunning = false
                if (!enabled || token != generation || !controlReady || prefs.getString("host","") != ip) return@post
                val id = result.identities[ip] ?: return@post
                if (result.identities.values.count { it == id } == 1) {
                    prefs.edit().putString("tv_identity_$ip",id).apply()
                    val editor = prefs.edit()
                    TrustedSettings.snapshot(prefs.all,ip).forEach { (k,v) -> if (v is String) editor.putString(k,v) }
                    editor.apply()
                }
            }
        }
    }
    private fun recoverAddress() {
        val old = prefs.getString("host","") ?: ""
        val id = prefs.getString("tv_identity_$old",null) ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (scanRunning || !LocalNetworkPolicy.shouldScan(attempt,now,lastScan)) return
        scanRunning = true; lastScan = now
        discovery.execute {
            val result = scanIdentity(old)
            handler.post {
                scanRunning = false
                if (!enabled || controlReady || prefs.getString("host","") != old ||
                    prefs.getString("tv_identity_$old",null) != id) return@post
                val next = TvIdentity.uniqueMatch(id,old,result.identities) ?: return@post
                val key = prefs.getString("key_$old",null) ?: return@post
                if (key.isBlank()) return@post
                // Existing destination credential may belong to another TV; do not overwrite it.
                if (prefs.contains("key_$next") && prefs.getString("tv_identity_$next",null) != id) return@post
                handler.removeCallbacks(retry)
                generation++; socket?.cancel(); socket = null
                revoke()
                connect(next,old)
            }
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).connectTimeout(4, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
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
    private var idleHome: IdleHomeRequest? = null
    fun cancelIdleHome() { idleHome = null }
    fun requestIdleHome() {
        cancelIdleHome()
        val ip = prefs.getString("host","") ?: ""
        val target = prefs.getString("box_app_$ip","") ?: ""
        if (!enabled || !controlReady || !prefs.getBoolean("auto_route_$ip",false) ||
            !BackgroundRouteSafety.validBox(target)) {
            recordEvent("HOME: arka plan bağlantısı veya HDMI tercihi hazır değil")
            return
        }
        val id = "idle-home-" + java.util.UUID.randomUUID()
        idleHome = IdleHomeRequest(id, generation, ip, target, android.os.SystemClock.elapsedRealtime() + 5000L)
        if (!send("com.webos.applicationManager/getForegroundAppInfo",id)) cancelIdleHome()
    }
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
        cancelIdleHome()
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
        lastScan = -LocalNetworkPolicy.SCAN_INTERVAL_MS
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
        discovery.shutdownNow()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
    private fun connect(candidate: String? = null,old: String? = null) {
        if (!enabled) return
        val ip = candidate ?: (prefs.getString("host", "") ?: "")
        val key = prefs.getString("key_${old ?: ip}", "") ?: ""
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
                        if (registered) return@post
                        registered = true
                        if (old != null) {
                            val id = prefs.getString("tv_identity_$old",null)
                            val newKey = msg.optJSONObject("payload")?.optString("client-key")?.takeIf { it.isNotBlank() } ?: key
                            val editor = prefs.edit().putString("host",ip).putString("key_$ip",newKey)
                            if (id != null) editor.putString("tv_identity_$ip",id)
                            val values = prefs.all
                            AddressMigration.copies(values,old,ip).forEach { (k,v) -> editor.putString(k,v) }
                            TrustedSettings.copies(values,old,ip).forEach { (k,v) ->
                                when(v) { is String -> editor.putString(k,v); is Boolean -> editor.putBoolean(k,v) }
                            }
                            editor.apply()
                            box = prefs.getString("box_app_$ip","") ?: ""
                            recordEvent("Arka planda kayıtlı izinle IP geçişi: $old → $ip")
                        }
                        val values = prefs.all
                        val editor = prefs.edit()
                        TrustedSettings.restore(values,ip,values["tv_identity_$ip"] as? String).forEach { (k,v) ->
                            when(v) { is String -> editor.putString(k,v); is Boolean -> editor.putBoolean(k,v) }
                        }
                        editor.apply()
                        box = prefs.getString("box_app_$ip","") ?: ""
                        val profileEditor = prefs.edit()
                        TrustedSettings.snapshot(prefs.all,ip).forEach { (k,v) -> if (v is String) profileEditor.putString(k,v) }
                        profileEditor.apply()
                        controlReady = true
                        status = "LG eşleştirmesi hazır"
                        attempt = 0
                        learnIdentity(ip,token)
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
                        if (idleHome?.id == id) {
                            val pending = idleHome
                            cancelIdleHome()
                            if (pending != null && controlReady && pending.allows(id,generation,ip,
                                prefs.getString("box_app_$ip","") ?: "",prefs.getBoolean("auto_route_$ip",false),
                                payload.optString("appId"),android.os.SystemClock.elapsedRealtime())) {
                                val sent = send("system.launcher/launch","idle-home-return-" + java.util.UUID.randomUUID(),JSONObject().put("id",pending.box))
                                recordEvent("HOME: canlı TV'den HDMI dönüş komutu gönderildi=$sent")
                            }
                        } else if (pollId != null && id == pollId) {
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
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) { handler.post { if (enabled && token == generation) { recordEvent("Arka plan kontrol soketi: ${t.javaClass.simpleName}; HTTP=${response?.code ?: "-"}"); failed(token) } } }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) { handler.post { if (enabled && token == generation) { recordEvent("Arka plan kontrol soketi kapandı: $code"); failed(token) } } }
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
        recoverAddress()
    }
}
