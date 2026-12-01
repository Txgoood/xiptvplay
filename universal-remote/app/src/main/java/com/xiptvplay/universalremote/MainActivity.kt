package com.xiptvplay.universalremote

import android.app.Activity
import android.os.Bundle
import android.widget.*
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import android.net.wifi.WifiManager
import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var control: WebSocket? = null
    private var pointer: WebSocket? = null
    @Volatile private var generation = 0
    private val discoveryExecutor = Executors.newSingleThreadExecutor()
    private lateinit var discoverButton: Button
    private lateinit var versionLabel: TextView
    private lateinit var status: TextView
    private lateinit var host: EditText
    private lateinit var content: LinearLayout
    @Volatile private var paired = false
    private val preferences by lazy { getSharedPreferences("tv", MODE_PRIVATE) }
    private fun report(s: String) = runOnUiThread { status.text = s }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40,24,40,24) }
        setContentView(ScrollView(this).apply { addView(content) })
        versionLabel = TextView(this).apply { text = "XIPTV Universal Remote v${BuildConfig.VERSION_NAME} / Build ${BuildConfig.VERSION_CODE} – Otomatik LG Keşfi"; textSize = 22f }
        content.addView(versionLabel)
        status = TextView(this).apply { text = "LG TV bağlantısı bekleniyor"; textSize = 18f }
        content.addView(status)
        host = EditText(this).apply { hint = "LG TV yerel IPv4 adresi"; setSingleLine(); setText(preferences.getString("host","")) }
        content.addView(host)
        discoverButton = Button(this).apply { text = "LG televizyonları otomatik bul"; setOnClickListener { discover() } }
        content.addView(discoverButton)
        button("Bağlan / Eşleştir") { connect() }
        button("LG ana menüsü") { key("HOME") }
        button("Yukarı") { key("UP") }
        val row = LinearLayout(this)
        for ((label,cmd) in listOf("Sol" to "LEFT","OK" to "ENTER","Sağ" to "RIGHT")) {
            row.addView(Button(this).apply { text = label; setOnClickListener { key(cmd) } }, LinearLayout.LayoutParams(0,-2,1f))
        }
        content.addView(row)
        button("Aşağı") { key("DOWN") }
        button("Geri") { key("BACK") }
        button("Kanal +") { request("tv/channelUp") }
        button("Kanal -") { request("tv/channelDown") }
        button("Girişleri listele") { request("tv/getExternalInputList") }
        button("LG uygulamalarını listele") { request("com.webos.applicationManager/listLaunchPoints") }
    }
    private fun button(label: String, action: () -> Unit) {
        content.addView(Button(this).apply { text = label; setOnClickListener { action() } })
    }
    private fun discover() {
        discoverButton.isEnabled = false
        report("Yerel ağda LG televizyonları aranıyor...")
        discoveryExecutor.execute {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("lg-discovery")
            val result = try {
                lock?.acquire()
                LgDiscovery.scan()
            } catch (e: Exception) {
                emptyList()
            } finally {
                if (lock?.isHeld == true) lock.release()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                discoverButton.isEnabled = true
                if (result.isEmpty()) {
                    report("LG TV bulunamadı. TV açık ve aynı ağda olmalı. IP adresini elle girebilirsiniz.")
                } else {
                    report("${result.size} LG TV bulundu. Televizyonu seçin.")
                    android.app.AlertDialog.Builder(this)
                        .setTitle("LG televizyon seçin")
                        .setItems(result.toTypedArray()) { _, index ->
                            host.setText(result[index])
                            connect()
                        }.setNegativeButton("İptal", null).show()
                }
            }
        }
    }
    private fun connect() {
        val ip = host.text.toString().trim()
        val parts = ip.split(".").map { it.toIntOrNull() ?: -1 }
        if (parts.size != 4 || parts.any { it !in 0..255 } ||
            !(parts[0] == 10 || parts[0] == 192 && parts[1] == 168 || parts[0] == 172 && parts[1] in 16..31)) {
            report("Özel yerel IPv4 adresi girin."); return
        }
        val token = ++generation
        paired = false; pointer?.cancel(); pointer = null; control?.cancel()
        report("LG bağlantısı kuruluyor...")
        control = client.newWebSocket(Request.Builder().url("ws://$ip:3000").build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (token != generation) { ws.cancel(); return }
                val permissions = JSONArray(listOf("LAUNCH","LAUNCH_WEBAPP","CONTROL_INPUT_TEXT","CONTROL_MOUSE_AND_KEYBOARD","CONTROL_INPUT_TV","CONTROL_INPUT_JOYSTICK","READ_INSTALLED_APPS","READ_INPUT_DEVICE_LIST","READ_CURRENT_CHANNEL","CONTROL_TV_SCREEN","CONTROL_AUDIO","READ_RUNNING_APPS"))
                val payload = JSONObject().put("pairingType","PROMPT").put("manifest",JSONObject().put("manifestVersion",1).put("appVersion",BuildConfig.VERSION_NAME).put("permissions",permissions))
                preferences.getString("key_$ip",null)?.let { payload.put("client-key",it) }
                ws.send(JSONObject().put("type","register").put("id","register").put("payload",payload).toString())
                report("TV ekranındaki eşleştirme isteğini onaylayın.")
            }
            override fun onMessage(ws: WebSocket, text: String) {
                if (token != generation) return
                try {
                    val msg = JSONObject(text)
                    val payload = msg.optJSONObject("payload") ?: JSONObject()
                    if (msg.optString("type") == "registered") {
                        paired = true
                        preferences.edit().putString("host",ip).putString("key_$ip",payload.optString("client-key")).apply()
                        report("LG eşleştirildi; kumanda bağlantısı kuruluyor.")
                        request("com.webos.service.networkinput/getPointerInputSocket")
                    } else if (payload.has("socketPath")) {
                        val url = payload.getString("socketPath")
                        val parsed = url.toHttpUrlOrNullCompat()
                        if (parsed == null || parsed.host != ip || parsed.port !in listOf(3000,3001)) { report("Beklenmeyen kumanda adresi"); return }
                        pointer = client.newWebSocket(Request.Builder().url(url).build(),object: WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket,response: Response) { if(token == generation) report("LG kumanda bağlantısı hazır") else webSocket.cancel() }
                            override fun onFailure(webSocket: WebSocket,t: Throwable,response: Response?) { if(token == generation) report("Kumanda bağlantısı hatası: ${t.message}") }
                        })
                    } else if (payload.has("devices") || payload.has("launchPoints")) {
                        val isInput = payload.has("devices")
                        val items = payload.optJSONArray(if(isInput) "devices" else "launchPoints") ?: JSONArray()
                        runOnUiThread {
                            for(i in 0 until items.length()) {
                                val item = items.optJSONObject(i) ?: continue
                                val id = item.optString("id")
                                if(id.isNotBlank()) button(item.optString(if(isInput) "label" else "title",id)) {
                                    if(isInput) request("tv/switchInput",JSONObject().put("inputId",id))
                                    else request("system.launcher/launch",JSONObject().put("id",id))
                                }
                            }
                        }
                    } else if(msg.optString("type") == "error") report("LG hatası: ${msg.optString("error")}")
                } catch(e: Exception) { report("Yanıt hatası: ${e.message}") }
            }
            override fun onFailure(ws: WebSocket,t: Throwable,response: Response?) { if(token == generation) { paired = false; report("Bağlantı hatası: ${t.message}") } }
            override fun onClosed(ws: WebSocket,code: Int,reason: String) { if(token == generation) { paired = false; report("LG bağlantısı kapandı") } }
        })
    }
    private fun String.toHttpUrlOrNullCompat(): HttpUrl? = try { Request.Builder().url(this).build().url } catch(e: Exception) { null }
    private fun request(uri: String,payload: JSONObject = JSONObject()) {
        if(!paired) { report("Önce LG TV ile eşleştirin."); return }
        if(control?.send(JSONObject().put("type","request").put("id",java.util.UUID.randomUUID().toString()).put("uri","ssap://$uri").put("payload",payload).toString()) != true) report("LG bağlantısı yok")
    }
    private fun key(name: String) {
        if(!paired || pointer?.send("type:button\nname:$name\n\n") != true) report("Kumanda bağlantısı hazır değil")
    }
    override fun onDestroy() { generation++; paired = false; pointer?.cancel(); control?.cancel(); discoveryExecutor.shutdownNow(); client.dispatcher.executorService.shutdown(); super.onDestroy() }
}
