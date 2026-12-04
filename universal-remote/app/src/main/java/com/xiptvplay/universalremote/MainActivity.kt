package com.xiptvplay.universalremote

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import android.net.wifi.WifiManager
import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).connectTimeout(5, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    @Volatile private var control: WebSocket? = null
    @Volatile private var pointer: WebSocket? = null
    @Volatile private var generation = 0
    @Volatile private var pointerReady = false
    private val handler = Handler(Looper.getMainLooper())
    private var retryCount = 0
    private var lastRecoveryScan = -LocalNetworkPolicy.SCAN_INTERVAL_MS
    private var recoveryScanRunning = false
    private var recoveryCandidates = emptyList<String>()
    private fun scanAfterFailure() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (recoveryScanRunning || !LocalNetworkPolicy.shouldScan(retryCount, now, lastRecoveryScan)) return
        lastRecoveryScan = now
        recoveryScanRunning = true
        val previousIp = activeIp
        discoveryExecutor.execute {
            val result = scanLocalIdentity(previousIp)
            runOnUiThread {
                recoveryScanRunning = false
                if (isDestroyed || isFinishing || stopped || paired || activeIp != previousIp) return@runOnUiThread
                recoveryCandidates = result.addresses.filter { it != previousIp }
                val next = TvIdentity.uniqueMatch(preferences.getString("tv_identity_$previousIp",null),previousIp,result.identities)
                if (next != null && startTrustedMove(previousIp,next)) return@runOnUiThread
                if (recoveryCandidates.isNotEmpty()) report("LG adresi değişmiş olabilir. Bağlantı ayarlarından LG televizyonları otomatik bul seçeneğiyle doğrulayın.")
                refreshDiagnostics()
            }
        }
    }
    private fun scanLocalTvs(): List<String> = scanLocalIdentity().addresses
    private fun scanLocalIdentity(probeIp: String? = null): LgDiscovery.Result {
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = try { wifi?.createMulticastLock("lg-discovery") } catch (_: Exception) { null }
        return try {
            // Ethernet discovery should still run if a Wi-Fi multicast lock is unavailable.
            try { lock?.acquire() } catch (_: Exception) { }
            LgDiscovery.scanDetailed(probeIp)
        } catch (_: Exception) { LgDiscovery.Result(emptyList(),emptyMap()) }
        finally { if (lock?.isHeld == true) lock.release() }
    }
    private var retryTask: Runnable? = null
    private var connectionTimeout: Runnable? = null
    private var activeIp = ""
    private var stopped = false
    private lateinit var physicalMode: ToggleButton
    private var routeKeys = false
    private var foregroundApp = ""
    private var sourceRequestId: String? = null
    private var idleHome: IdleHomeRequest? = null
    private fun requestIdleHome() {
        idleHome = null
        if (!paired || !autoPreference() || !BackgroundRouteSafety.validBox(boxApp)) {
            connectionEvent("HOME: uygulama bağlantısı veya HDMI tercihi hazır değil")
            return
        }
        val id = "source-idle-home-" + java.util.UUID.randomUUID()
        idleHome = IdleHomeRequest(id,generation,activeIp,boxApp,android.os.SystemClock.elapsedRealtime()+5000L)
        sourceRequestId = id
        sourceRequestedAt = android.os.SystemClock.elapsedRealtime()
        request("com.webos.applicationManager/getForegroundAppInfo",id=id)
    }
    private fun completeIdleHome(id: String, app: String) {
        val pending = idleHome ?: return
        if (pending.id != id) return
        idleHome = null
        if (paired && pending.allows(id,generation,activeIp,boxApp,autoPreference(),app,android.os.SystemClock.elapsedRealtime())) {
            request("system.launcher/launch",JSONObject().put("id",pending.box),id="idle-home-return-"+java.util.UUID.randomUUID())
            connectionEvent("HOME: canlı TV'den HDMI dönüş komutu istendi")
        }
    }
    private var sourceRequestedAt = 0L
    private lateinit var audioLabel: TextView
    private var tvVolume: Int? = null
    private var tvMuted: Boolean? = null
    private lateinit var favoritesPanel: LinearLayout
    private var channelKeys = false
    private lateinit var channelList: LinearLayout
    private lateinit var channelLabel: TextView
    private lateinit var numberLabel: TextView
    private var numberDraft = ""
    private var numberJob = 0
    private var pendingNumber: String? = null
    private var pendingNumberUntil = 0L
    private var lastNumberSequence = "yok"
    private var lastNumberRequested: String? = null
    private var previousNumberRequested: String? = null
    private fun cancelNumber() {
        numberJob++
        pendingNumber = null
        pendingNumberUntil = 0L
    }
    private fun showNumberDraft() {
        if (::numberLabel.isInitialized) numberLabel.text = "Kanal numarası: " + numberDraft.ifBlank { "—" }
    }
    private fun sendNumber(number: String) {
        val keys = ChannelNumber.keys(number)
        if (keys.isEmpty() || !paired || !pointerReady ||
            foregroundApp != "com.webos.app.livetv" ||
            !RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)) {
            report("Kanal numarası için güncel canlı TV bağlantısı gerekli."); return
        }
        pendingNumber = null; pendingNumberUntil = 0L
        val job = ++numberJob
        val token = generation
        lastNumberSequence = "Kanal $number hazırlanıyor"
        fun sendAt(index: Int) {
            if (job != numberJob || token != generation || !paired || !pointerReady ||
                foregroundApp != "com.webos.app.livetv" ||
                !RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(),lastForegroundAt)) return
            lastNumberSequence = "Kanal $number: ${index+1}/${keys.size} (${keys[index]})"
            if (!pointerPacket(RemotePacket.button(keys[index]))) {
                cancelNumber(); report("Kanal komutu gönderilemedi."); return
            }
            if (index + 1 < keys.size) handler.postDelayed({ sendAt(index + 1) }, ChannelNumber.delayAfter(keys[index], keys[index+1]))
            else {
                if (lastNumberRequested != number) { previousNumberRequested = lastNumberRequested; lastNumberRequested = number }
                rememberTarget("channelNumber",number,"Kanal $number")
                report("Kanal $number tuşları gönderildi. TV ekranından doğrulayın.")
            }
        }
        // Foreground app identity can arrive before the tuner accepts digits.
        handler.postDelayed({ sendAt(0) }, ChannelNumber.SETTLE_MS)
    }
    private fun openNumber(number: String) {
        if (ChannelNumber.keys(number).isEmpty()) { report("1–4 haneli kanal numarası girin."); return }
        if (!paired || !pointerReady) { report("Önce LG bağlantısını kurun."); return }
        cancelNumber()
        if (foregroundApp == "com.webos.app.livetv" && RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)) sendNumber(number)
        else {
            openLiveTv()
            pendingNumber = number
            pendingNumberUntil = android.os.SystemClock.elapsedRealtime() + 12000L
        }
    }
    private fun saveNumberFavorite() {
        if (ChannelNumber.keys(numberDraft).isEmpty() || !paired) { report("Önce kanal numarası girin ve LG'ye bağlanın."); return }
        val number = numberDraft
        val token = generation
        if (isFavorite("channelNumber",number)) { report("Bu kanal numarası zaten favorilerde."); return }
        val field = EditText(this).apply { setSingleLine(); setText("Kanal $number") }
        android.app.AlertDialog.Builder(this).setTitle("Favori kanal adı").setView(field)
            .setPositiveButton("Kaydet") { _, _ ->
                if (token == generation && paired && !isFavorite("channelNumber",number))
                    toggleFavorite("channelNumber",number,field.text.toString().trim().take(60).ifBlank { "Kanal $number" })
            }.setNegativeButton("İptal",null).show()
    }
    private var livePendingUntil = 0L
    private lateinit var appList: LinearLayout
    private lateinit var inputList: LinearLayout
    private var inputEntries = linkedMapOf<String, String>()
    private var hdmiTarget: String? = null
    private var hdmiDeadline = 0L
    private var hdmiReturnReady = false
    private fun clearHdmiReturn() {
        hdmiTarget = null; hdmiDeadline = 0L; hdmiReturnReady = false
        KeyProbeService.onHdmiHome = null
    }
    private fun inputTitle(id: String, fallback: String): String =
        preferences.getString("input_label_${activeIp}_$id", null)?.takeIf { it.isNotBlank() } ?: fallback
    private fun renderInputs() {
        if (!::inputList.isInitialized) return
        inputList.removeAllViews()
        inputList.addView(TextView(this).apply {
            text = if (inputEntries.isEmpty()) "TV giriş listesi bekleniyor. LG izin vermezse HDMI kısayollarını kullanabilirsiniz." else "LG tarafından bildirilen girişler: ${inputEntries.size}"
        })
        for ((id, title) in inputEntries) {
            inputList.addView(Button(this).apply {
                text = inputTitle(id, title); cardStyle(this)
                setOnClickListener { inputActions("input", id, title) }
            })
        }
    }
    private fun inputActions(kind: String, id: String, fallback: String) {
        if (!paired) { report("Önce LG bağlantısını kurun."); return }
        val token = generation
        val title = inputTitle(id, fallback)
        val exists = isFavorite(kind,id)
        android.app.AlertDialog.Builder(this).setTitle(title)
            .setItems(arrayOf("Girişe geç", if (exists) "Favoriden çıkar" else "Favoriye ekle", "Özel isim ver")) { _, index ->
                if (token == generation && paired) when (index) {
                    0 -> openFavorite(kind,id)
                    1 -> toggleFavorite(kind,id,title)
                    2 -> {
                        val field = EditText(this).apply { setSingleLine(); setText(title) }
                        android.app.AlertDialog.Builder(this).setTitle("HDMI giriş adı").setView(field)
                            .setPositiveButton("Kaydet") { _, _ ->
                                if (token == generation && paired) {
                                    val name = field.text.toString().trim().take(40)
                                    if (name.isBlank()) preferences.edit().remove("input_label_${activeIp}_$id").apply()
                                    else preferences.edit().putString("input_label_${activeIp}_$id",name).apply()
                                    renderInputs(); renderFavorites()
                                }
                            }.setNegativeButton("İptal",null).show()
                    }
                }
            }.setNegativeButton("İptal",null).show()
    }
    private fun openHdmi(kind: String, id: String) {
        if (!paired) { report("Önce LG bağlantısını kurun."); return }
        val target = if (kind == "hdmi") id.takeIf { HdmiRouteSafety.validHdmi(it) } else HdmiRouteSafety.appForInput(id)
        if (kind == "hdmi" && target == null) return
        if (kind == "hdmi") launchTarget("system.launcher/launch", JSONObject().put("id",id))
        else launchTarget("tv/switchInput", JSONObject().put("inputId",id))
        if (target != null && target != boxApp && HdmiRouteSafety.validHdmi(boxApp) && KeyProbeService.connected) {
            hdmiTarget = target
            hdmiDeadline = android.os.SystemClock.elapsedRealtime() + 12000L
        }
    }
    private var pendingLaunch: String? = null
    private var launchDeadline = 0L
    private var pendingRequestId: String? = null
    private var appListRequestId: String? = null
    private var fallbackListRequestId: String? = null
    private var boxApp = ""
    private var autoArmed = false
    private var autoPreferenceSync = false
    private fun saveIdentitySettings() {
        if (!paired || !pointerReady || activeIp.isBlank()) return
        val editor = preferences.edit()
        TrustedSettings.snapshot(preferences.all,activeIp).forEach { (k,v) -> if (v is String) editor.putString(k,v) }
        editor.apply()
    }
    private fun restoreIdentitySettings() {
        val values = preferences.all
        val settings = TrustedSettings.restore(values,activeIp,values["tv_identity_$activeIp"] as? String)
        val editor = preferences.edit()
        settings.forEach { (k,v) -> when(v) { is String -> editor.putString(k,v); is Boolean -> editor.putBoolean(k,v) } }
        editor.apply()
        boxApp = preferences.getString("box_app_$activeIp","") ?: ""
        syncAutoPreference()
        saveIdentitySettings()
    }
    private fun autoPreference() = activeIp.isNotBlank() && preferences.getBoolean("auto_route_$activeIp", false)
    private fun syncAutoPreference() {
        if (!::autoMode.isInitialized) return
        autoPreferenceSync = true
        autoMode.isChecked = autoPreference()
        autoPreferenceSync = false
    }
    private fun armForExplicitLaunch() {
        autoArmed = autoPreference() && paired && pointerReady && KeyProbeService.connected && BackgroundRouteSafety.validBox(boxApp) && RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)
        connectionEvent("Kumanda hazırlığı: etkin=$autoArmed; tercih=${autoPreference()}; kaynak=${foregroundApp}; HDMI=$boxApp")
    }
    private val requestUris = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val deniedUris = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private var lastRouteExit = "yok"
    private var lastCommandError = "yok"
    private var homeTransitionUntil = 0L
    private var settingsRouteUntil = 0L
    private var settingsRouteSource = ""
    private fun settingsRouteValid(now: Long = android.os.SystemClock.elapsedRealtime()): Boolean =
        SettingsRouteSafety.valid(now, settingsRouteUntil, lastForegroundAt, foregroundApp, settingsRouteSource)
    private fun clearSettingsRoute() { settingsRouteUntil = 0L; settingsRouteSource = "" }
    private lateinit var setupLabel: TextView
    private var lastForegroundAt = 0L
    private lateinit var sourceLabel: TextView
    private lateinit var autoMode: CheckBox
    private val maxRetries = ReconnectPolicy.FAST_ATTEMPTS
    private val discoveryExecutor = Executors.newSingleThreadExecutor()
    private lateinit var discoverButton: Button
    private lateinit var versionLabel: TextView
    private lateinit var status: TextView
    private lateinit var diagnosticLabel: TextView
    private var lastKeyTest = "henüz algılanmadı"
    private var lastDiagnosticStatus = "Bağlantı bekleniyor"
    private lateinit var host: EditText
    private lateinit var content: LinearLayout
    private lateinit var dashboard: LinearLayout
    private lateinit var pageHost: android.widget.FrameLayout
    private lateinit var dashboardScroll: ScrollView
    private val pages = linkedMapOf<String, ScrollView>()
    private var currentPage = ""
    private var lastCard: Button? = null
    @Volatile private var paired = false
    private val preferences by lazy { getSharedPreferences("tv", MODE_PRIVATE) }
    private fun report(s: String) = runOnUiThread {
        if (!isDestroyed && ::status.isInitialized) { status.text = s; lastDiagnosticStatus = s; refreshDiagnostics() }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeyProbeService.suspendStandby()
        KeyProbeService.onIdleHome = { requestIdleHome() }
        KeyProbeService.onCancelIdleHome = { idleHome = null }
        window.setFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN, android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101827.toInt())
            setPadding(dp(28), dp(14), dp(28), dp(14))
        }
        setContentView(root)
        versionLabel = TextView(this).apply { text = "XIPTV Universal Remote v${BuildConfig.VERSION_NAME} / Build ${BuildConfig.VERSION_CODE} – Kararlı Sürüm"; textSize = 22f }
        root.addView(versionLabel)
        status = TextView(this).apply { text = "LG TV bağlantısı bekleniyor"; textSize = 18f }
        root.addView(status)
        pageHost = FrameLayout(this)
        root.addView(pageHost, LinearLayout.LayoutParams(-1, 0, 1f))
        dashboard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dashboardScroll = ScrollView(this).apply { isFillViewport = true; addView(dashboard) }
        pageHost.addView(dashboardScroll)
        createPage("Bağlantı ve ayarlar")
        button("Gelişmiş bağlantı tanılama") { showPage("Bağlantı tanılama") }
        host = EditText(this).apply { hint = "LG TV yerel IPv4 adresi"; setSingleLine(); setText(preferences.getString("host","")) }
        content.addView(host)
        discoverButton = Button(this).apply { text = "LG televizyonları otomatik bul"; setOnClickListener { discover() } }
        content.addView(discoverButton)
        val standby = CheckBox(this).apply {
            text = "Arka planda LG bağlantısı ve etkin kumanda oturumu"
            isChecked = preferences.getBoolean("standby_enabled", false)
            setOnCheckedChangeListener { _, enabled ->
                preferences.edit().putBoolean("standby_enabled", enabled).apply()
                KeyProbeService.refreshStandby()
            }
        }
        content.addView(standby)
        button("Bağlan / Eşleştir") { connect() }
        button("Yeni IP adresine geç / eski kayıtları taşı") { addressMigrationDialog() }
        button("Bağlantıyı kes") { disconnect() }
        button("LG eşleştirmesini yenile") { resetPairing() }
        button("Otomatik kumanda kurulumunu başlat") { guideAutoSetup() }
        button("Erişilebilirlik ayarları (kumanda izni)") {
            startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val testLabel = TextView(this).apply { text = "Tuş testi: bekleniyor"; textSize = 18f }
        content.addView(testLabel)
        KeyProbeService.observer = { event -> runOnUiThread {
            if (!isDestroyed) { testLabel.text = event; lastKeyTest = event; refreshDiagnostics() }
        } }
        physicalMode = ToggleButton(this).apply {
            textOn = "LG tuş modu AÇIK (Geri uzun bas: çık)"
            textOff = "LG tuş modu KAPALI"
            isChecked = false
            setOnCheckedChangeListener { _, enabled ->
                routeKeys = enabled && paired && pointerReady && KeyProbeService.connected
                if (enabled && !routeKeys) {
                    isChecked = false
                    report("Önce LG bağlantısını kurun ve erişilebilirlik servisini açın.")
                } else if (routeKeys) {
                    KeyProbeService.router = { name ->
                        if (name == "BACK" || name == "UP" || name == "DOWN" || name == "LEFT" || name == "RIGHT" || name == "ENTER") cancelNumber()
                        val mapped = if (settingsRouteUntil == 0L && channelKeys && foregroundApp == "com.webos.app.livetv") when (name) {
                            "UP" -> "CHANNELUP"
                            "DOWN" -> "CHANNELDOWN"
                            else -> name
                        } else name
                        if (settingsRouteUntil > 0 && !settingsRouteValid()) false
                        else if (autoArmed && !RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)) false
                        else pointerPacket("type:button\nname:$mapped\n\n")
                    }
                    KeyProbeService.onExit = { reason -> runOnUiThread {
                        lastRouteExit = reason
                        connectionEvent("Kumanda yönlendirme çıkışı: $reason")
                        stopAuto(); routeKeys = false; physicalMode.isChecked = false
                        if (reason == "HOME" || reason == "Uzun Geri basışı") returnToBox()
                        else report("Google TV tuş modu geri yüklendi: $reason")
                    } }
                } else {
                    clearSettingsRoute()
                    KeyProbeService.clearRoute()
                }
            }
        }
        content.addView(physicalMode)
        sourceLabel = TextView(this).apply { text = "LG aktif kaynak: bilinmiyor"; textSize = 18f }
        content.addView(sourceLabel)
        button("TV Box HDMI girişini öğren") {
            if (!paired || foregroundApp.isBlank() || android.os.SystemClock.elapsedRealtime() - lastForegroundAt > 6000 || !foregroundApp.contains("hdmi", ignoreCase = true)) {
                report("TV Box görüntüsü açıkken LG aktif HDMI bilgisi gelmesini bekleyin.")
            } else {
                boxApp = foregroundApp
                preferences.edit().putString("box_app_$activeIp", boxApp).apply()
                saveIdentitySettings()
                report("TV Box girişi kaydedildi: $boxApp")
            }
        }
        autoMode = CheckBox(this).apply {
            text = "Otomatik LG modu (tercihi hatırla)"
            setOnCheckedChangeListener { _, enabled ->
                if (!autoPreferenceSync) {
                    if (enabled && (!paired || !pointerReady || !KeyProbeService.connected || boxApp.isBlank())) {
                        syncAutoPreference()
                        report("Önce bağlantı, erişilebilirlik ve TV Box HDMI öğrenme gerekli.")
                    } else {
                        if (activeIp.isNotBlank()) preferences.edit().putBoolean("auto_route_$activeIp", enabled).apply()
                        saveIdentitySettings()
                        if (!enabled) { stopAuto(); physicalMode.isChecked = false }
                        refreshDiagnostics()
                    }
                }
            }
        }
        content.addView(autoMode)
        setupLabel = TextView(this).apply { textSize = 18f }
        content.addView(setupLabel)
        val channelKeyOption = CheckBox(this).apply {
            text = "Canlı TV'de yukarı/aşağı: kanal değiştir"
            isChecked = preferences.getBoolean("channel_keys", false)
            channelKeys = isChecked
            setOnCheckedChangeListener { _, enabled ->
                channelKeys = enabled
                preferences.edit().putBoolean("channel_keys", enabled).apply()
            }
        }
        content.addView(channelKeyOption)
        createPage("Bağlantı tanılama")
        button("Arka plan kumanda devri testi") { startHandoffTest() }
        button("IP kayıt taşıma simülasyonu (ayarları değiştirmez)") { testAddressMigration() }
        diagnosticLabel = TextView(this).apply { textSize = 19f; setTextColor(0xFFF3F7FF.toInt()) }
        content.addView(diagnosticLabel)
        button("Durumu yenile") { refreshDiagnostics() }
        button("LG aktif kaynak ve ses bilgisi iste") {
            if (paired) {
                pollForeground()
                refreshAudio()
            } else report("Önce LG TV ile eşleştirin.")
        }
        button("Erişilebilirlik ayarlarını aç") {
            startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("LG tuş yönlendirmesini durdur") { if (activeIp.isNotBlank()) preferences.edit().putBoolean("auto_route_$activeIp", false).apply(); saveIdentitySettings(); stopAuto(); physicalMode.isChecked = false; KeyProbeService.clearRoute(); refreshDiagnostics() }
        createPage("Favoriler")
        favoritesPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(favoritesPanel)
        createPage("LG kumanda")
        button("LG ana menüsü") { openLgHome() }
        button("Yukarı") { key("UP") }
        val row = LinearLayout(this)
        for ((label,cmd) in listOf("Sol" to "LEFT","OK" to "ENTER","Sağ" to "RIGHT")) {
            row.addView(Button(this).apply { text = label; setOnClickListener { key(cmd) } }, LinearLayout.LayoutParams(0,-2,1f))
        }
        content.addView(row)
        button("Aşağı") { key("DOWN") }
        button("Geri") { key("BACK") }
        createPage("LG TV ayarları")
        audioLabel = TextView(this).apply { text = "LG ses durumu: bilinmiyor"; textSize = 21f }
        content.addView(audioLabel)
        button("Ses durumunu yenile") { refreshAudio() }
        button("Ses +") { audioCommand("audio/volumeUp") }
        button("Ses -") { audioCommand("audio/volumeDown") }
        button("Sessize al") { audioCommand("audio/setMute", JSONObject().put("mute", true)) }
        button("Sesi aç") { audioCommand("audio/setMute", JSONObject().put("mute", false)) }
        button("Ses seviyesini seç") {
            if (!paired) report("Önce LG TV ile eşleştirin.")
            else {
                val token = generation
                val slider = SeekBar(this).apply { max = 100; progress = tvVolume ?: 0 }
                val label = TextView(this).apply { text = "Ses: " + slider.progress }
                val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(12),dp(20),dp(12)); addView(label); addView(slider) }
                slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { label.text = "Ses: $progress" }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
                android.app.AlertDialog.Builder(this).setTitle("LG ses seviyesi").setView(panel)
                    .setPositiveButton("Uygula") { _, _ -> if (paired && generation == token) audioCommand("audio/setVolume", JSONObject().put("volume", slider.progress)) }
                    .setNegativeButton("İptal", null).show()
            }
        }
        button("LG hızlı ayarlar") { openTvSettings() }
        content.addView(TextView(this).apply { text = "Görüntü ve ses profillerini LG'nin kendi ayar menüsünden düzenleyin. Menü desteği TV modeline bağlıdır."; textSize = 17f })
        button("LG ayarlar uygulamasını aç") { launchTarget("system.launcher/launch", JSONObject().put("id", "com.webos.app.settings")) }
        button("Wake-on-LAN ayarları") { configureWake() }
        button("LG TV'yi ağdan aç (deneysel)") { wakeTv() }
        button("LG TV'yi kapat") {
            if (!paired) report("Önce LG TV ile eşleştirin.")
            else {
                val token = generation
                android.app.AlertDialog.Builder(this).setTitle("LG televizyon kapatılsın mı?")
                    .setMessage("Bu işlem televizyonu kapatır. Ağdan yeniden açma yalnızca uyumlu televizyonlarda çalışabilir.")
                    .setPositiveButton("Kapat") { _, _ -> if (paired && token == generation) request("system/turnOff", id = "power-" + java.util.UUID.randomUUID()) }
                    .setNegativeButton("İptal", null).show()
            }
        }
        createPage("Magic Remote ve klavye")
        content.addView(TextView(this).apply {
            text = "Yön tuşlarıyla imleci hareket ettirmek için imleç alanını seçin. OK: tıkla. Geri: normal menüye dön."
            textSize = 17f
        })
        val mousePad = Button(this).apply {
            text = "İMLEÇ ALANI\n▲  ◀  OK  ▶  ▼"
            cardStyle(this)
            setOnClickListener { pointerPacket("type:click\n\n") }
            setOnKeyListener { _, code, event ->
                val step = if (event.repeatCount > 3) 45 else 18
                val delta = when (code) {
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> 0 to -step
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 0 to step
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -step to 0
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> step to 0
                    else -> null
                }
                if (delta == null || !paired || !pointerReady) false
                else {
                    if (event.action == android.view.KeyEvent.ACTION_DOWN) movePointer(delta.first, delta.second)
                    true
                }
            }
        }
        content.addView(mousePad, LinearLayout.LayoutParams(-1, dp(120)))
        button("İmleç tıkla") { pointerPacket("type:click\n\n") }
        button("Yukarı kaydır") { pointerPacket("type:scroll\ndx:0\ndy:-80\n\n") }
        button("Aşağı kaydır") { pointerPacket("type:scroll\ndx:0\ndy:80\n\n") }
        button("LG geri") { key("BACK") }
        content.addView(TextView(this).apply {
            text = "LG üzerinde yazı alanı açıkken metni girin ve gönderin. Metin saklanmaz."
            textSize = 17f
        })
        val remoteText = EditText(this).apply {
            hint = "LG televizyona gönderilecek metin"
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            filters = arrayOf(android.text.InputFilter.LengthFilter(1000))
        }
        content.addView(remoteText)
        button("Metni LG'ye gönder") {
            val value = remoteText.text.toString()
            if (value.isNotEmpty() && paired) {
                request("com.webos.service.ime/insertText", JSONObject().put("text", value).put("replace", 0), "ime-" + java.util.UUID.randomUUID())
            } else report("Bağlantıyı ve yazılacak metni kontrol edin.")
        }
        button("LG metninden bir karakter sil") {
            request("com.webos.service.ime/deleteCharacters", JSONObject().put("count", 1), "ime-" + java.util.UUID.randomUUID())
        }
        button("LG klavye Enter") {
            request("com.webos.service.ime/sendEnterKey", id = "ime-" + java.util.UUID.randomUUID())
        }
        button("Yerel metni temizle") { remoteText.text.clear() }
        createPage("Uydu ve kanallar")
        button("Canlı TV / Uydu") { openLiveTv() }
        channelLabel = TextView(this).apply { text = "Aktif kanal: bilinmiyor"; textSize = 18f }
        content.addView(channelLabel)
        button("Kanal +") { changeChannel("tv/channelUp") }
        button("Kanal -") { changeChannel("tv/channelDown") }
        button("Uydu kanallarını listele") {
            if (deniedUris.contains("tv/getChannelList")) report("LG kanal listesine izin vermiyor. Sayısal kumandayı kullanın.")
            else request("tv/getChannelList", id = "channels-" + java.util.UUID.randomUUID())
        }
        button("Sayısal kumandayı aç") { showPage("Sayısal kumanda") }
        channelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(channelList)
        createPage("Sayısal kumanda")
        numberLabel = TextView(this).apply { textSize = 24f }
        content.addView(numberLabel)
        showNumberDraft()
        for (group in listOf(listOf("1","2","3"),listOf("4","5","6"),listOf("7","8","9"),listOf("Sil","0","Temizle"))) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (digit in group) row.addView(Button(this).apply {
                text = digit; cardStyle(this)
                minimumHeight = dp(42); setPadding(dp(8),0,dp(8),0)
                setOnClickListener {
                    numberDraft = when (digit) {
                        "Sil" -> numberDraft.dropLast(1)
                        "Temizle" -> ""
                        else -> (numberDraft + digit).take(4)
                    }
                    showNumberDraft()
                }
            }, LinearLayout.LayoutParams(0,-2,1f))
            content.addView(row)
        }
        button("Numaraya git") { openNumber(numberDraft) }
        button("Numarayı favoriye ekle") { saveNumberFavorite() }
        button("Önceki seçilen numaraya dön") {
            previousNumberRequested?.let { openNumber(it) } ?: report("Henüz iki farklı kanal numarası seçilmedi.")
        }
        createPage("TV girişleri")
        button("Girişleri yenile") { request("tv/getExternalInputList") }
        button("TV Box HDMI girişine dön") { returnToBox() }
        button("HDMI kısayolu seç / isim ver") {
            val ports = (1..4).map { "com.webos.app.hdmi$it" }
            val labels = ports.mapIndexed { i, id -> inputTitle(id, "HDMI ${i+1}") + if (id == boxApp) " (TV Box)" else "" }
            android.app.AlertDialog.Builder(this).setTitle("HDMI kısayolları (TV modeline bağlı)")
                .setItems(labels.toTypedArray()) { _, i -> inputActions("hdmi",ports[i],"HDMI ${i+1}") }
                .setNegativeButton("İptal",null).show()
        }
        inputList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(inputList)
        renderInputs()
        createPage("LG uygulamaları")
        button("LG uygulamalarını yenile") { loadApps() }
        appList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(appList)
        buildDashboard()
        showDashboard()
        handler.post(sourcePoll)
        if (host.text.isNotBlank() && !preferences.getString("key_${host.text}", "").isNullOrBlank()) connect()
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun cardStyle(button: Button) {
        val states = android.graphics.drawable.StateListDrawable()
        fun shape(color: Int, border: Int): android.graphics.drawable.GradientDrawable =
            android.graphics.drawable.GradientDrawable().apply {
                setColor(color); cornerRadius = dp(12).toFloat(); setStroke(dp(2), border)
            }
        states.addState(intArrayOf(android.R.attr.state_focused), shape(0xFF245A74.toInt(), 0xFF83E8FF.toInt()))
        states.addState(intArrayOf(), shape(0xFF24344A.toInt(), 0xFF40536D.toInt()))
        button.background = states
        button.setTextColor(0xFFF3F7FF.toInt())
        button.textSize = 19f
        button.isAllCaps = false
        button.minimumHeight = dp(56)
        button.setPadding(dp(16), dp(8), dp(16), dp(8))
    }
    private fun createPage(name: String) {
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(8), dp(4), dp(8)) }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content); visibility = android.view.View.GONE }
        pages[name] = scroll
        pageHost.addView(scroll)
        button("← Kontrol merkezi") { showDashboard() }
        content.addView(TextView(this).apply { text = name; textSize = 24f; setTextColor(0xFF83E8FF.toInt()) })
    }
    private lateinit var quickFavorites: LinearLayout
    private fun recentTargets(): List<RecentTarget> {
        if (activeIp.isBlank()) return emptyList()
        return try {
            val items = JSONArray(preferences.getString("recent_targets_$activeIp","[]") ?: "[]")
            (0 until items.length()).mapNotNull { i ->
                val item = items.optJSONObject(i) ?: return@mapNotNull null
                RecentTarget(item.optString("kind"),item.optString("id"),item.optString("title"))
                    .takeIf { RecentTargets.valid(it) }
            }.take(10)
        } catch (_: Exception) { emptyList() }
    }
    private fun rememberTarget(kind: String, id: String, title: String) {
        if (!paired || activeIp.isBlank()) return
        val updated = RecentTargets.add(recentTargets(),RecentTarget(kind,id,title))
        val items = JSONArray()
        updated.forEach { items.put(JSONObject().put("kind",it.kind).put("id",it.id).put("title",it.title)) }
        preferences.edit().putString("recent_targets_$activeIp",items.toString()).apply()
    }
    private fun renderRecentTargets() {
        if (!paired || activeIp.isBlank()) return
        val entries = recentTargets()
        if (entries.isEmpty()) return
        quickFavorites.addView(TextView(this).apply {
            text = "Son seçilenler (kanal komutu / doğrulanan HDMI)"; textSize = 20f; setTextColor(0xFF83E8FF.toInt())
        })
        val token = generation
        val ip = activeIp
        for (group in entries.chunked(3)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (item in group) row.addView(Button(this).apply {
                text = if (item.kind == "hdmi") inputTitle(item.id,item.title) else item.title
                cardStyle(this)
                setOnClickListener { if (paired && token == generation && activeIp == ip) openFavorite(item.kind,item.id) }
            },LinearLayout.LayoutParams(0,dp(64),1f).apply { setMargins(dp(4),dp(4),dp(4),dp(4)) })
            quickFavorites.addView(row)
        }
    }
    private fun refreshQuickFavorites() {
        if (!::quickFavorites.isInitialized) return
        quickFavorites.removeAllViews()
        if (!paired || activeIp.isBlank()) return
        val items = favorites()
        val entries = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filter { it.optString("kind") in setOf("channelNumber","channel","hdmi","input") }.take(6)
        if (entries.isEmpty()) { renderRecentTargets(); return }
        quickFavorites.addView(TextView(this).apply {
            text = "Hızlı favoriler"; textSize = 20f; setTextColor(0xFF83E8FF.toInt())
        })
        val token = generation
        val ip = activeIp
        for (group in entries.chunked(3)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (item in group) {
                val kind = item.optString("kind")
                val id = item.optString("id")
                val label = item.optString("title")
                row.addView(Button(this).apply {
                    text = if (kind == "hdmi" || kind == "input") inputTitle(id,label) else label
                    cardStyle(this)
                    setOnClickListener { if (paired && token == generation && ip == activeIp) openFavorite(kind,id) }
                }, LinearLayout.LayoutParams(0,dp(64),1f).apply { setMargins(dp(4),dp(4),dp(4),dp(4)) })
            }
            quickFavorites.addView(row)
        }
        renderRecentTargets()
    }
    private fun showDashboard() {
        refreshQuickFavorites()
        currentPage = ""
        pages.values.forEach { it.visibility = android.view.View.GONE }
        dashboardScroll.visibility = android.view.View.VISIBLE
        (lastCard ?: (dashboard.getChildAt(1) as? LinearLayout)?.getChildAt(0))?.requestFocus()
    }
    private fun showPage(name: String) {
        val page = pages[name] ?: return
        currentPage = name
        if (name == "Bağlantı tanılama") refreshDiagnostics()
        if (name == "Favoriler") renderFavorites()
        if (name == "Sayısal kumanda") showNumberDraft()
        if (name == "TV girişleri") renderInputs()
        if (name == "LG TV ayarları" && paired) refreshAudio()
        if (name == "Magic Remote ve klavye") { stopAuto(); physicalMode.isChecked = false }
        dashboardScroll.visibility = android.view.View.GONE
        pages.values.forEach { it.visibility = if (it === page) android.view.View.VISIBLE else android.view.View.GONE }
        page.scrollTo(0,0)
        (page.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.requestFocus()
    }
    private fun buildDashboard() {
        dashboard.addView(TextView(this).apply { text = "TV KONTROL MERKEZİ"; textSize = 26f; setTextColor(0xFF83E8FF.toInt()); setPadding(dp(8),dp(12),0,dp(12)) })
        val cards = listOf(
            "Canlı TV / Uydu" to { openLiveTv() },
            "LG ana ekranı" to { openLgHome() },
            "Favoriler" to { showPage("Favoriler") },
            "LG uygulamaları" to { showPage("LG uygulamaları") },
            "TV girişleri" to { showPage("TV girişleri") },
            "Uydu ve kanallar" to { showPage("Uydu ve kanallar") },
            "LG kumanda" to { showPage("LG kumanda") },
            "LG TV ayarları" to { showPage("LG TV ayarları") },
            "Magic Remote ve klavye" to { showPage("Magic Remote ve klavye") },
            "Bağlantı ve ayarlar" to { showPage("Bağlantı ve ayarlar") },
            "Sayısal kumanda" to { showPage("Sayısal kumanda") },
            "Google TV ana ekranı" to {
                stopAuto(); physicalMode.isChecked = false
                returnToBox()
                startActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME))
            }
        )
        for (group in cards.chunked(3)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            dashboard.addView(row)
            for ((label, action) in group) {
                val card = Button(this).apply {
                    text = label
                    cardStyle(this)
                    setOnClickListener { lastCard = this; action() }
                }
                row.addView(card, LinearLayout.LayoutParams(0,dp(96),1f).apply { setMargins(dp(6),dp(6),dp(6),dp(6)) })
            }
        }
        quickFavorites = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dashboard.addView(quickFavorites)
        refreshQuickFavorites()
    }
    private fun returnToBox() {
        if (!paired || !boxApp.matches(Regex("com\\.webos\\.app\\.hdmi[1-9][0-9]*"))) {
            report("TV Box HDMI dönüşü için LG bağlantısı ve HDMI kaydı gerekli.")
            return
        }
        launchTarget("system.launcher/launch", JSONObject().put("id", boxApp))
        stopAuto()
    }
    private fun openLgHome() {
        cancelNumber()
        clearHdmiReturn()
        armForExplicitLaunch()
        physicalMode.isChecked = false
        homeTransitionUntil = 0L
        if (pointerPacket("type:button\nname:HOME\n\n") && autoArmed) {
            homeTransitionUntil = android.os.SystemClock.elapsedRealtime() + 12000L
            sourceRequestId = null
            pollForeground()
        }
    }
    private var handoffTestUntil = 0L
    private fun startHandoffTest() {
        if (!paired || !pointerReady || !KeyProbeService.connected || !autoPreference() ||
            !BackgroundRouteSafety.validBox(boxApp) || !preferences.getBoolean("standby_enabled",false)) {
            report("Önce otomatik kumanda kurulumu ve arka plan bağlantısı etkin olmalı."); return
        }
        android.app.AlertDialog.Builder(this).setTitle("Arka plan kumanda testi")
            .setMessage("Canlı TV açılacak. Kaynak ve kumanda doğrulanınca uygulama ekranı kapatılacak ve kumanda servisi bağlantıyı devralacak. HOME ile Google TV'ye dönebilirsiniz. İlk birkaç saniye tuşlara basmayın.")
            .setPositiveButton("Testi başlat") { _, _ ->
                openLiveTv()
                handoffTestUntil = android.os.SystemClock.elapsedRealtime() + 12000L
            }.setNegativeButton("İptal",null).show()
    }
    private fun openLiveTv() {
        launchTarget("system.launcher/launch", JSONObject().put("id", "com.webos.app.livetv"))
        if (paired) livePendingUntil = android.os.SystemClock.elapsedRealtime() + 12000
    }
    private fun button(label: String, action: () -> Unit) {
        content.addView(Button(this).apply { text = label; cardStyle(this); setOnClickListener { action() } },
            LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(6) })
    }
    @Deprecated("Legacy back handling for Android TV")
    override fun onBackPressed() {
        if (currentPage == "Sayısal kumanda") showPage("Uydu ve kanallar")
        else if (currentPage.isNotBlank()) showDashboard() else super.onBackPressed()
    }
    private fun testAddressMigration() {
        val old = "192.168.250.12"
        val dest = "192.168.250.15"
        val sample = mapOf("favorites_$old" to "[{\"kind\":\"channelNumber\",\"id\":\"66\",\"title\":\"Kanal 66\"}]", "favorites_$dest" to "[]", "recent_targets_$old" to "sample-history",
            "recent_targets_$dest" to "existing-history", "input_label_${old}_HDMI_1" to "PS5",
            "key_$old" to "synthetic-key", "auto_route_$old" to true, "box_app_$old" to "synthetic-hdmi")
        val plan = AddressMigration.plan(sample,old,dest)
        val expected = mapOf("favorites_$dest" to sample.getValue("favorites_$old").toString(), "input_label_${dest}_HDMI_1" to "PS5")
        val simulated = sample + plan.copies
        val checks = listOf(
            "Eski adres bulundu" to (AddressMigration.sources(sample.keys,dest) == listOf(old)),
            "Favoriler ve HDMI isimleri kopyalandı" to (plan.copies == expected),
            "Yeni adres geçmişi korundu" to (plan.preserved == 2 && simulated["recent_targets_$dest"] == "existing-history"),
            "Eski kayıtlar korundu" to sample.filterKeys { it != "favorites_$dest" }.all { (key,value) -> simulated[key] == value },
            "Güvenlik kayıtları taşınmadı" to listOf("key_","auto_route_","box_app_").none { simulated.containsKey(it + dest) },
            "Tekrar taşıma mevcut kayıtları değiştirmedi" to AddressMigration.plan(simulated,old,dest).copies.isEmpty(),
            "Geçersiz adresler reddedildi" to (AddressMigration.plan(sample,old,"8.8.8.8").copies.isEmpty() && AddressMigration.plan(sample,old,old).copies.isEmpty())
        )
        val passed = checks.count { it.second }
        android.app.AlertDialog.Builder(this).setTitle("IP taşıma simülasyonu: $passed/${checks.size}")
            .setMessage(checks.joinToString("\n") { (name,ok) -> (if(ok) "✓ " else "✗ ") + name } + "\n\nYalnızca örnek veriler kullanıldı. Ağ ve kullanıcı kayıtları değiştirilmedi.")
            .setPositiveButton("Kapat",null).show()
    }
    private var migrationPromptGeneration = -1
    private fun suggestAddressMigration() {
        if (!paired || !pointerReady || isFinishing || isDestroyed || migrationPromptGeneration == generation) return
        val destination = activeIp
        val token = generation
        val oldIps = AddressMigration.sources(preferences.all.keys,destination)
            .filter { AddressMigration.plan(preferences.all,it,destination).copies.isNotEmpty() }
        if (oldIps.isEmpty()) return
        // Never infer TV identity from IP alone. Ask before moving any data.
        val marker = "migration_prompt_$destination"
        if (preferences.getBoolean(marker,false)) return
        migrationPromptGeneration = token
        android.app.AlertDialog.Builder(this).setTitle("LG adresi değişti mi?")
            .setMessage("Bu adres: $destination\nEski kayıt bulunan adresler: " + oldIps.joinToString(", ") +
                "\nAynı televizyon ise favorileri, geçmişi ve HDMI isimlerini taşıyabilirsiniz. Eşleştirme anahtarları ve kumanda yetkileri taşınmaz.")
            .setPositiveButton("Aynı TV, kayıtları taşı") { _, _ ->
                if (paired && pointerReady && token == generation && activeIp == destination) {
                    preferences.edit().putBoolean(marker,true).apply()
                    addressMigrationDialog()
                }
            }.setNegativeButton("Farklı TV / taşıma yapma") { _, _ ->
                if (token == generation && activeIp == destination) preferences.edit().putBoolean(marker,true).apply()
            }.show()
    }
    private fun addressMigrationDialog() {
        if (!paired || !pointerReady || activeIp.isBlank()) {
            android.app.AlertDialog.Builder(this).setTitle("LG adresi değişti")
                .setMessage("Önce yeni adresi ağda bulun veya elle girin. LG ekranındaki eşleştirmeyi onaylayın. Ardından bu menüden eski favorileri ve geçmişi taşıyın. Eski eşleştirme anahtarı yeni adrese gönderilmez.")
                .setPositiveButton("Ağda bul") { _, _ -> discover() }
                .setNegativeButton("Elle adres gir",null).show()
            return
        }
        val destination = activeIp
        val token = generation
        val snapshot = preferences.all
        val oldIps = AddressMigration.sources(snapshot.keys,destination)
        if (oldIps.isEmpty()) { report("Taşınabilecek eski adres kaydı bulunamadı."); return }
        android.app.AlertDialog.Builder(this).setTitle("Eski LG adresini seç")
            .setItems(oldIps.toTypedArray()) { _, index ->
                val old = oldIps[index]
                if (!paired || !pointerReady || token != generation || activeIp != destination) return@setItems
                val preview = AddressMigration.plan(preferences.all,old,destination)
                android.app.AlertDialog.Builder(this).setTitle("Kayıtları taşı")
                    .setMessage("$old → $destination\nBu iki adresin aynı televizyona ait olduğunu doğrulayın. Yalnızca favoriler, geçmiş ve HDMI özel isimleri kopyalanır. Mevcut favoriler ve geçmiş öncelikli birleştirilir (100 favori / 10 geçmiş sınırı); mevcut HDMI isimleri ve eski kayıtlar korunur. Otomatik kumanda ve HDMI dönüşü yeniden doğrulanmalıdır.\n\nKopyalanacak kayıt grubu: ${preview.copies.size}\nKorunacak mevcut kayıt grubu: ${preview.preserved}")
                    .setPositiveButton("Aynı TV, kayıtları kopyala") { _, _ ->
                        if (paired && pointerReady && token == generation && activeIp == destination) {
                            val values = preferences.all
                            val plan = AddressMigration.plan(values,old,destination)
                            if (plan != preview) {
                                report("Kayıtlar değişti. Taşıma önizlemesini yeniden açın.")
                            } else {
                                val editor = preferences.edit()
                                plan.copies.forEach { (key,value) -> editor.putString(key,value) }
                                editor.apply()
                                renderFavorites(); refreshQuickFavorites(); renderInputs()
                                report("${plan.copies.size} kayıt grubu kopyalandı; ${plan.preserved} mevcut grup korundu. Eski kayıtlar silinmedi.")
                            }
                        }
                    }.setNegativeButton("İptal",null).show()
            }.setNegativeButton("İptal",null).show()
    }
    private fun discover() {
        discoverButton.isEnabled = false
        report("Yerel ağda LG televizyonları aranıyor...")
        discoveryExecutor.execute {
            val result = scanLocalTvs()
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
        if (!validLocalIp(ip)) { report("Geçerli özel yerel IPv4 adresi girin."); return }
        KeyProbeService.suspendStandby()
        clearCatalog()
        stopAuto()
        routeKeys = false; physicalMode.isChecked = false; KeyProbeService.clearRoute()
        cancelConnectionTimeout()
        retryTask?.let { handler.removeCallbacks(it) }; retryTask = null
        retryCount = 0
        trustedMoveTried = false
        recoveryCandidates = emptyList()
        lastRecoveryScan = -LocalNetworkPolicy.SCAN_INTERVAL_MS
        stopped = false
        openConnection(ip)
    }
    private fun disconnect() {
        if (activeIp.isNotBlank()) preferences.edit().putBoolean("auto_route_$activeIp", false).apply(); saveIdentitySettings()
        preferences.edit().putBoolean("standby_enabled", false).apply()
        KeyProbeService.refreshStandby()
        clearCatalog()
        stopAuto()
        routeKeys = false; physicalMode.isChecked = false; KeyProbeService.clearRoute()
        stopped = true; generation++
        retryTask?.let { handler.removeCallbacks(it) }; retryTask = null
        paired = false; pointerReady = false
        pointer?.cancel(); pointer = null; control?.cancel(); control = null
        report("LG bağlantısı kesildi.")
    }
    private fun connectionEvent(message: String) {
        preferences.edit().putString("last_connection_event", message + " / " + java.util.Date()).apply()
        android.util.Log.i("XIPTVRemote",message)
    }
    private fun recover(token: Int, reason: String) = runOnUiThread {
        if (isDestroyed || isFinishing || stopped || token != generation || retryTask != null) return@runOnUiThread
        connectionEvent("Ön plan bağlantı kaybı: $activeIp; $reason; deneme=$retryCount")
        cancelConnectionTimeout()
        clearCatalog()
        stopAuto()
        routeKeys = false; physicalMode.isChecked = false; KeyProbeService.clearRoute()
        paired = false; pointerReady = false
        generation++
        pointer?.cancel(); pointer = null; control?.cancel(); control = null
        if (preferences.getString("key_$activeIp", "").isNullOrBlank()) {
            report("$reason — yeniden Bağlan düğmesine basın."); return@runOnUiThread
        }
        val seconds = ReconnectPolicy.delaySeconds(retryCount)
        retryCount = (retryCount + 1).coerceAtMost(maxRetries + 1)
        report("$reason — $seconds sn sonra yeniden bağlantı" + if (retryCount > maxRetries) " (bekleme modu)" else " ($retryCount/$maxRetries)")
        val ip = activeIp
        val task = Runnable { retryTask = null; if (!stopped && !isDestroyed) openConnection(ip) }
        retryTask = task; handler.postDelayed(task, seconds * 1000L)
        scanAfterFailure()
    }
    private fun validLocalIp(ip: String): Boolean {
        return LocalNetworkPolicy.privateIpv4(ip)
    }
    private fun learnIdentity(ip: String, token: Int) {
        if (preferences.getString("key_$ip",null).isNullOrBlank() || preferences.contains("tv_identity_$ip")) return
        discoveryExecutor.execute {
            val result = scanLocalIdentity(ip)
            runOnUiThread {
                if (isDestroyed || isFinishing || token != generation || !paired || !pointerReady || activeIp != ip) return@runOnUiThread
                val identity = result.identities[ip] ?: return@runOnUiThread
                if (result.identities.values.count { it == identity } != 1) return@runOnUiThread
                preferences.edit().putString("tv_identity_$ip",identity).apply()
                restoreIdentitySettings()
                refreshDiagnostics()
            }
        }
    }
    private var trustedMoveTried = false
    private fun startTrustedMove(old: String, next: String): Boolean {
        if (trustedMoveTried || old == next || paired || stopped || activeIp != old) return false
        if (preferences.getString("key_$old",null).isNullOrBlank()) return false
        if (preferences.contains("key_$next") && preferences.getString("tv_identity_$next",null) != preferences.getString("tv_identity_$old",null)) return false
        trustedMoveTried = true
        retryTask?.let { handler.removeCallbacks(it) }; retryTask = null
        host.setText(next)
        openConnection(next,old)
        return true
    }
    private fun openConnection(ip: String, trustedOld: String? = null) {
        if (!validLocalIp(ip)) {
            report("Özel yerel IPv4 adresi girin."); return
        }
        val reusedKey = trustedOld?.let { preferences.getString("key_$it",null) }
        if (trustedOld != null && reusedKey.isNullOrBlank()) return
        clearCatalog()
        activeIp = ip
        boxApp = preferences.getString("box_app_$ip", "") ?: ""
        syncAutoPreference()
        foregroundApp = ""
        lastForegroundAt = 0L
        val token = ++generation
        paired = false; pointerReady = false; pointer?.cancel(); pointer = null; control?.cancel()
        renderFavorites()
        report("LG bağlantısı kuruluyor...")
        scheduleConnectionTimeout(token, 60000L)
        control = client.newWebSocket(Request.Builder().url("ws://$ip:3000").build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (token != generation) { ws.cancel(); return }
                val permissions = JSONArray(listOf("LAUNCH","LAUNCH_WEBAPP","CONTROL_INPUT_TEXT","CONTROL_MOUSE_AND_KEYBOARD","CONTROL_INPUT_TV","CONTROL_INPUT_JOYSTICK","READ_INSTALLED_APPS","READ_INPUT_DEVICE_LIST","READ_CURRENT_CHANNEL","CONTROL_TV_SCREEN","CONTROL_AUDIO","READ_RUNNING_APPS","CONTROL_POWER"))
                val payload = JSONObject().put("pairingType","PROMPT").put("manifest",JSONObject().put("manifestVersion",1).put("appVersion",BuildConfig.VERSION_NAME).put("permissions",permissions))
                (reusedKey ?: preferences.getString("key_$ip",null))?.let { payload.put("client-key",it) }
                ws.send(JSONObject().put("type","register").put("id","register").put("payload",payload).toString())
                report(if (trustedOld != null) "Kayıtlı LG izni deneniyor..." else "LG bağlantısı doğrulanıyor; gerekirse TV ekranındaki isteği onaylayın.")
            }
            override fun onMessage(ws: WebSocket, text: String) {
                if (token != generation) return
                try {
                    val msg = JSONObject(text)
                    val payload = msg.optJSONObject("payload") ?: JSONObject()
                    if (msg.optString("type") == "response" && (!payload.has("returnValue") || payload.optBoolean("returnValue"))) requestUris.remove(msg.optString("id"))
                    if (trustedOld != null && !paired && (payload.optString("pairingType") == "PROMPT" || msg.optString("type") == "error" || (payload.has("returnValue") && !payload.optBoolean("returnValue")))) {
                        runOnUiThread {
                            if (token == generation) {
                                cancelConnectionTimeout()
                                generation++; stopped = true; control?.cancel(); control = null
                                report("LG mevcut izni kabul etmedi. Yeni eşleştirme için Bağlan seçeneğini kullanın.")
                            }
                        }
                        return
                    }
                    if (msg.optString("type") == "registered") {
                        if (paired) return
                        paired = true
                        val saved = payload.optString("client-key")
                        preferences.edit().putString("host",ip).apply {
                            if(saved.isNotBlank()) putString("key_$ip",saved)
                            else if (reusedKey != null) putString("key_$ip",reusedKey)
                        }.apply()
                        if (trustedOld != null) {
                            val identity = preferences.getString("tv_identity_$trustedOld",null)
                            runOnUiThread {
                                if (token == generation && activeIp == ip) {
                                    val editor = preferences.edit()
                                    if (identity != null) editor.putString("tv_identity_$ip",identity)
                                    val values = preferences.all
                                    AddressMigration.copies(values,trustedOld,ip).forEach { (key,value) -> editor.putString(key,value) }
                                    TrustedSettings.copies(values,trustedOld,ip).forEach { (k,v) ->
                                        when(v) { is String -> editor.putString(k,v); is Boolean -> editor.putBoolean(k,v) }
                                    }
                                    editor.apply()
                                    boxApp = preferences.getString("box_app_$ip","") ?: ""
                                    syncAutoPreference()
                                    renderFavorites(); refreshQuickFavorites()
                                }
                            }
                        }
                        report("LG eşleştirildi; kumanda bağlantısı kuruluyor.")
                        runOnUiThread { if (token == generation) scheduleConnectionTimeout(token, 15000L) }
                        request("com.webos.service.networkinput/getPointerInputSocket")
                        runOnUiThread { if (token == generation) { pollForeground(); loadApps(); request("tv/getExternalInputList") } }
                    } else if (msg.optString("type") == "error" || (payload.has("returnValue") && !payload.optBoolean("returnValue"))) {
                        val id = msg.optString("id")
                        runOnUiThread { if (token == generation) handleRequestError(id, msg.optString("error", payload.optString("errorText", "Komut desteklenmiyor"))) }
                    } else if (msg.optString("id").startsWith("audio-state-")) {
                        runOnUiThread { if (token == generation) updateAudio(payload) }
                    } else if (msg.optString("id").startsWith("audio-command-") && payload.optBoolean("returnValue", false)) {
                        runOnUiThread { if (token == generation) refreshAudio() }
                    } else if (msg.optString("id").startsWith("channels-") && payload.has("channelList")) {
                        val items = payload.optJSONArray("channelList") ?: JSONArray()
                        runOnUiThread { if (token == generation) renderChannels(items) }
                    } else if (msg.optString("id").startsWith("current-channel-")) {
                        val number = payload.optString("channelNumber")
                        val name = payload.optString("channelName")
                        runOnUiThread { if (token == generation) channelLabel.text = "Aktif kanal: " + listOf(number, name).filter { it.isNotBlank() }.joinToString(" – ").ifBlank { "bilinmiyor" } }
                    } else if (payload.has("appId") && msg.optString("id").startsWith("source-")) {
                        val app = payload.optString("appId")
                        runOnUiThread {
                            if (token == generation && msg.optString("id") == sourceRequestId) {
                                sourceRequestId = null
                                if (app.isNotBlank()) { updateForeground(app); completeIdleHome(msg.optString("id"),app) }
                            }
                        }
                    } else if (payload.has("socketPath")) {
                        val url = payload.getString("socketPath")
                        val parsed = url.toHttpUrlOrNullCompat()
                        if (parsed == null || parsed.host != ip || parsed.port !in listOf(3000,3001)) { recover(token, "Beklenmeyen kumanda adresi"); return }
                        if (pointer != null) return
                        pointer = client.newWebSocket(Request.Builder().url(url).build(),object: WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket,response: Response) { if(token == generation) { pointerReady = true; runOnUiThread { if(token == generation) { cancelConnectionTimeout(); retryCount = 0; recoveryCandidates = emptyList(); report(if (trustedOld != null) "Kayıtlı LG izniyle yeni IP bağlantısı hazır" else "LG kumanda bağlantısı hazır"); restoreIdentitySettings(); learnIdentity(ip,token); trustedMoveTried = false; suggestAddressMigration() } } } else webSocket.cancel() }
                            override fun onFailure(webSocket: WebSocket,t: Throwable,response: Response?) { recover(token, "Kumanda soketi: ${t.javaClass.simpleName}; HTTP=${response?.code ?: "-"}") }
                            override fun onClosed(webSocket: WebSocket,code: Int,reason: String) { recover(token, "Kumanda soketi kapandı: $code") }
                            override fun onClosing(webSocket: WebSocket,code: Int,reason: String) { webSocket.close(code, null) }
                        })
                    } else if (payload.has("devices") || payload.has("launchPoints") || payload.has("apps")) {
                        val isInput = payload.has("devices")
                        val field = if (isInput) "devices" else if (payload.has("launchPoints")) "launchPoints" else "apps"
                        val items = payload.optJSONArray(field) ?: JSONArray()
                        runOnUiThread { if (token == generation) renderCatalog(items, isInput) }
                    } else if (msg.optString("id").startsWith("ime-") && payload.optBoolean("returnValue", false)) {
                        report("LG klavye komutu onaylandı.")
                    } else if (msg.optString("id") == pendingRequestId) {
                        runOnUiThread { if (token == generation && msg.optString("id") == pendingRequestId) {
                            if (pendingLaunch == null && payload.optBoolean("returnValue", false)) { pendingRequestId = null; report("LG giriş komutunu onayladı.") }
                            else report("LG açılış komutunu aldı; aktif kaynak doğrulanıyor.")
                        } }
                    }
                } catch(e: Exception) { report("Yanıt hatası: ${e.message}") }
            }
            override fun onFailure(ws: WebSocket,t: Throwable,response: Response?) { recover(token, "LG kontrol soketi: ${t.javaClass.simpleName}; HTTP=${response?.code ?: "-"}") }
            override fun onClosed(ws: WebSocket,code: Int,reason: String) { recover(token, "LG kontrol soketi kapandı: $code") }
            override fun onClosing(ws: WebSocket,code: Int,reason: String) { ws.close(code, null) }
        })
    }
    private fun cancelConnectionTimeout() {
        connectionTimeout?.let { handler.removeCallbacks(it) }
        connectionTimeout = null
    }
    private fun scheduleConnectionTimeout(token: Int, delay: Long) {
        cancelConnectionTimeout()
        val task = Runnable {
            connectionTimeout = null
            if (token == generation && !pointerReady && !stopped) recover(token, "LG eşleştirme veya kumanda bağlantısı zaman aşımı")
        }
        connectionTimeout = task
        handler.postDelayed(task, delay)
    }
    private fun stopAuto() {
        idleHome = null
        handoffTestUntil = 0L
        autoArmed = false
        homeTransitionUntil = 0L
        clearSettingsRoute()
        syncAutoPreference()
    }
    private fun guideAutoSetup() {
        if (!KeyProbeService.connected) {
            android.app.AlertDialog.Builder(this).setTitle("Xiaomi kumandası kurulumu")
                .setMessage("Android erişilebilirlik ayarlarında XIPTV Kumanda Tuş Testi servisini etkinleştirin. Sonra bu düğmeye tekrar basın. HOME ve güç tuşları Android'e bırakılır.")
                .setPositiveButton("Ayarları aç") { _, _ -> startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .setNegativeButton("İptal", null).show()
            return
        }
        if (!paired || !pointerReady) { report("Önce LG TV bağlantısını kurun."); return }
        if (boxApp.isBlank()) {
            if (foregroundApp.contains("hdmi", true) && RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)) {
                val candidate = foregroundApp
                val token = generation
                android.app.AlertDialog.Builder(this).setTitle("TV Box HDMI girişini doğrula")
                    .setMessage("Şu an XIPTV ekranını LG televizyonunda görüyorsanız bu HDMI girişini kaydedin: $candidate")
                    .setPositiveButton("Doğrula") { _, _ ->
                        if (token == generation && paired && pointerReady && KeyProbeService.connected && foregroundApp == candidate && RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)) {
                            boxApp = candidate
                            preferences.edit().putString("box_app_$activeIp", candidate).apply()
                            autoMode.isChecked = true
                            saveIdentitySettings()
                            refreshDiagnostics()
                        }
                    }.setNegativeButton("İptal", null).show()
            } else { pollForeground(); report("TV Box HDMI görüntüsünü açın ve kaynak bilgisi geldikten sonra tekrar deneyin.") }
            return
        }
        autoMode.isChecked = true
        report("Otomatik LG modu hazır. Canlı TV veya bir LG uygulaması seçin.")
    }
    override fun onResume() {
        super.onResume()
        // Refresh state after returning from Android settings or a suspended activity.
        if (paired) pollForeground()
        refreshDiagnostics()
    }
    private fun refreshDiagnostics() {
        if (::setupLabel.isInitialized) setupLabel.text = "Kurulum: " +
            (if (KeyProbeService.connected) "Erişilebilirlik hazır" else "Erişilebilirlik gerekli") + " | " +
            (if (boxApp.isNotBlank()) "HDMI kayıtlı" else "HDMI doğrulaması gerekli") + " | " +
            (if (autoArmed) "Otomatik mod açık" else "Otomatik mod kapalı")
        if (!::diagnosticLabel.isInitialized) return
        val age = if (lastForegroundAt == 0L) -1L else (android.os.SystemClock.elapsedRealtime() - lastForegroundAt) / 1000
        diagnosticLabel.text = listOf(
            "Sürüm: ${BuildConfig.VERSION_NAME} / Build ${BuildConfig.VERSION_CODE}",
            "Android API: ${android.os.Build.VERSION.SDK_INT}",
            "LG eşleştirme: " + if (paired) "hazır" else "bağlı değil",
            "Kumanda soketi: " + if (pointerReady) "hazır" else "bağlı değil",
            "Açılışta arka plan hazırlığı: " + if (preferences.getBoolean("standby_enabled", false)) "açık" else "kapalı",
            "Arka plan bağlantısı: " + KeyProbeService.standbyStatus(),
            "Kalıcı LG ağ kimliği: " + if (preferences.contains("tv_identity_$activeIp")) "öğrenildi" else "henüz öğrenilmedi",
            "Son arka plan kaydı: " + preferences.getString("standby_last_event","yok"),
            "Son bağlantı olayı: " + preferences.getString("last_connection_event","yok"),
            "Erişilebilirlik: " + if (KeyProbeService.connected) "etkin" else "etkin değil",
            "LG tuş modu: " + if (KeyProbeService.router != null) "etkin" else "kapalı",
            "Hızlı ayar kumandası: " + if (settingsRouteValid()) "geçici etkin" else "kapalı",
            "Otomatik tercih: " + if (autoPreference()) "kayıtlı" else "kapalı",
            "Otomatik mod: " + if (autoArmed) "etkin" else "kapalı",
            "HDMI öğrenildi: " + if (boxApp.isNotBlank()) "evet" else "hayır",
            "HDMI HOME dönüşü: " + if (hdmiReturnReady) "hazır" else "kapalı",
            "Aktif kaynak: ${foregroundApp.ifBlank { "bilinmiyor" }}",
            "Kaynak bilgisi yaşı: " + if (age < 0) "bilinmiyor" else "$age sn",
            "Yeniden bağlantı: " + if (retryCount > maxRetries) "seyrek otomatik deneme" else "$retryCount / $maxRetries",
            "Son algılanan tuş: $lastKeyTest",
            "Son kumanda çıkışı: $lastRouteExit",
            "Son LG komut hatası: $lastCommandError",
            "Yetki reddedilen komutlar: " + deniedUris.sorted().joinToString().ifBlank { "yok" },
            "Bağlantı türü: doğrudan yerel ağ (internet gerektirmez)",
            "Alternatif LG adresleri: " + recoveryCandidates.joinToString().ifBlank { "yok" },
            "Son sayısal komut: $lastNumberSequence",
            "Son durum: $lastDiagnosticStatus"
        ).joinToString("\n")
    }
    private fun pollForeground() {
        if (!paired) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (sourceRequestId != null && now - sourceRequestedAt < 6000L) return
        val id = "source-" + java.util.UUID.randomUUID()
        sourceRequestId = id
        sourceRequestedAt = now
        request("com.webos.applicationManager/getForegroundAppInfo", id = id)
    }
    private fun resetPairing() {
        val ip = host.text.toString().trim()
        if (!validLocalIp(ip)) { report("Geçerli özel yerel IPv4 adresi girin."); return }
        android.app.AlertDialog.Builder(this).setTitle("LG eşleştirmesi yenilensin mi?")
            .setMessage("Yalnızca seçili televizyonun kayıtlı eşleştirme anahtarı silinir. Favoriler ve diğer ayarlar korunur.")
            .setPositiveButton("Yenile") { _, _ ->
                preferences.edit().remove("key_$ip").remove("tv_identity_$ip").apply()
                host.setText(ip)
                connect()
            }.setNegativeButton("İptal", null).show()
    }
    private fun updateForeground(app: String) {
        foregroundApp = app
        lastForegroundAt = android.os.SystemClock.elapsedRealtime()
        sourceLabel.text = "LG aktif kaynak: $app"
        val now = android.os.SystemClock.elapsedRealtime()
        val target = hdmiTarget
        if (target != null) {
            if (HdmiRouteSafety.canReturn(app,target,boxApp,now,lastForegroundAt) && (hdmiReturnReady || now <= hdmiDeadline)) {
                if (!hdmiReturnReady) rememberTarget("hdmi",target,inputTitle(target,target.substringAfterLast('.').uppercase(java.util.Locale.ROOT)))
                hdmiReturnReady = true
                KeyProbeService.onHdmiHome = {
                    if (hdmiReturnReady && paired && HdmiRouteSafety.canReturn(foregroundApp,target,boxApp,android.os.SystemClock.elapsedRealtime(),lastForegroundAt)) {
                        clearHdmiReturn(); returnToBox()
                    }
                }
                if (pendingRequestId != null) {
                    pendingRequestId = null; pendingLaunch = null
                    report("HDMI girişi doğrulandı. HOME ile TV Box'a dönün.")
                }
            } else if (hdmiReturnReady || now > hdmiDeadline) clearHdmiReturn()
        }
        if (settingsRouteUntil > 0 && !settingsRouteValid()) {
            lastRouteExit = "LG ayar oturumu kaynağı değişti"
            stopAuto(); physicalMode.isChecked = false
        }
        if (app == boxApp && boxApp.isNotBlank() && !settingsRouteValid()) {
            if (physicalMode.isChecked) lastRouteExit = "TV Box HDMI kaynağına dönüş"
            physicalMode.isChecked = false
        }
        if (homeTransitionUntil > 0 && android.os.SystemClock.elapsedRealtime() <= homeTransitionUntil &&
            autoArmed && paired && pointerReady && KeyProbeService.connected && boxApp.isNotBlank() &&
            app != boxApp && !app.contains("hdmi", true)) {
            homeTransitionUntil = 0L
            physicalMode.isChecked = true
            report("LG kumanda modu etkin.")
        }
        if (app == "com.webos.app.livetv" && pendingNumber != null &&
            now <= pendingNumberUntil && pointerReady) {
            val number = pendingNumber!!
            pendingNumber = null
            sendNumber(number)
        }
        if (livePendingUntil > 0 && app == "com.webos.app.livetv") {
            livePendingUntil = 0L
            refreshChannel()
            request("tv/getChannelList", id = "channels-" + java.util.UUID.randomUUID())
        }
        if (pendingLaunch == app && android.os.SystemClock.elapsedRealtime() <= launchDeadline) {
            pendingLaunch = null
            pendingRequestId = null
            if (autoArmed && paired && pointerReady && KeyProbeService.connected && !app.contains("hdmi", true) && app != boxApp) physicalMode.isChecked = true
            report(if (physicalMode.isChecked) "LG uygulaması açıldı; kumanda modu etkin." else "LG uygulaması açıldı.")
        }
    }
    private val sourcePoll = object : Runnable {
        override fun run() {
            if (paired) {
                pollForeground()
                if (foregroundApp == "com.webos.app.livetv") refreshChannel()
            }
            if (pendingNumber != null && android.os.SystemClock.elapsedRealtime() > pendingNumberUntil) {
                cancelNumber(); report("Canlı TV doğrulanamadı; numara gönderilmedi.")
            }
            if (livePendingUntil > 0 && android.os.SystemClock.elapsedRealtime() > livePendingUntil) livePendingUntil = 0L
            if (pendingRequestId != null && android.os.SystemClock.elapsedRealtime() > launchDeadline) {
                pendingLaunch = null; pendingRequestId = null; physicalMode.isChecked = false
                report("LG geçiş komutu zaman aşımına uğradı. Tekrar deneyin.")
            }
            if (hdmiTarget != null && (!KeyProbeService.connected || !paired ||
                (hdmiReturnReady && !RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(),lastForegroundAt)) ||
                (!hdmiReturnReady && android.os.SystemClock.elapsedRealtime() > hdmiDeadline))) clearHdmiReturn()
            if (settingsRouteUntil > 0 && (!settingsRouteValid() || !KeyProbeService.connected || !paired || !pointerReady)) {
                lastRouteExit = "LG ayar oturumu sona erdi"
                stopAuto(); physicalMode.isChecked = false
                report("LG ayar kumandası kapandı.")
            }
            if (autoArmed && !RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt)) {
                lastRouteExit = "LG kaynak bilgisi zaman aşımı"
                connectionEvent(lastRouteExit)
                stopAuto()
                physicalMode.isChecked = false
            }
            if (homeTransitionUntil > 0 && android.os.SystemClock.elapsedRealtime() > homeTransitionUntil) homeTransitionUntil = 0L
            if (autoArmed && !KeyProbeService.connected) { lastRouteExit = "Erişilebilirlik bağlantısı kesildi"; stopAuto(); physicalMode.isChecked = false }
            if (handoffTestUntil > 0L) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now > handoffTestUntil) {
                    handoffTestUntil = 0L
                    report("Arka plan testi iptal: canlı TV kumandası doğrulanamadı.")
                } else if (autoArmed && routeKeys && KeyProbeService.router != null && paired && pointerReady &&
                    BackgroundRouteSafety.valid(foregroundApp,boxApp,now,lastForegroundAt) &&
                    foregroundApp == "com.webos.app.livetv" && pendingLaunch == null) {
                    handoffTestUntil = 0L
                    finish()
                    return
                }
            }
            if (currentPage == "Bağlantı tanılama" || currentPage == "Bağlantı ve ayarlar") refreshDiagnostics()
            handler.postDelayed(this, 3000)
        }
    }
    private fun clearCatalog() {
        cancelNumber()
        lastNumberRequested = null; previousNumberRequested = null
        numberDraft = ""; showNumberDraft()
        requestUris.clear(); deniedUris.clear(); lastChannelReadAt = -30000L
        tvVolume = null; tvMuted = null
        if (::audioLabel.isInitialized) audioLabel.text = "LG ses durumu: bilinmiyor"
        if (::channelList.isInitialized) channelList.removeAllViews()
        if (::channelLabel.isInitialized) channelLabel.text = "Aktif kanal: bilinmiyor"
        livePendingUntil = 0L
        if (::sourceLabel.isInitialized) sourceLabel.text = "LG aktif kaynak: bilinmiyor"
        foregroundApp = ""; lastForegroundAt = 0L
        sourceRequestId = null; sourceRequestedAt = 0L
        if (::appList.isInitialized) appList.removeAllViews()
        inputEntries.clear(); clearHdmiReturn(); renderInputs()
        pendingLaunch = null; pendingRequestId = null
        appListRequestId = null; fallbackListRequestId = null
    }
    private fun configureWake() {
        val ip = activeIp.ifBlank { preferences.getString("host", "") ?: "" }
        if (ip.isBlank()) { report("Önce LG televizyonu eşleştirin."); return }
        val field = EditText(this).apply {
            hint = "AA:BB:CC:DD:EE:FF"
            setSingleLine()
            setText(preferences.getString("wol_mac_$ip", ""))
        }
        android.app.AlertDialog.Builder(this).setTitle("LG TV MAC adresi")
            .setMessage("LG'nin ağ ayarlarından kullanılan Ethernet veya Wi-Fi bağlantısının MAC adresini girin. TV kapalıyken ağdan açılmayı desteklemelidir.")
            .setView(field)
            .setPositiveButton("Kaydet") { _, _ ->
                val mac = WakePacket.normalize(field.text.toString())
                if (mac == null) report("Geçerli bir MAC adresi girin.")
                else {
                    preferences.edit().putString("wol_mac_$ip", mac).apply()
                    report("Wake-on-LAN adresi kaydedildi.")
                }
            }.setNegativeButton("İptal", null).show()
    }
    private fun wakeTv() {
        val ip = activeIp.ifBlank { preferences.getString("host", "") ?: "" }
        val mac = WakePacket.normalize(preferences.getString("wol_mac_$ip", "") ?: "")
        if (mac == null) { configureWake(); return }
        if (paired) { report("LG zaten bağlı."); return }
        discoveryExecutor.execute {
            val result = runCatching { WakePacket.send(mac) }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                report(if (result.isSuccess) "Açma paketi gönderildi. TV'nin açıldığını kontrol edin ve Bağlan'a basın." else "Açma paketi gönderilemedi: " + (result.exceptionOrNull()?.message ?: "ağ hatası"))
            }
        }
    }
    private fun refreshAudio() {
        request("audio/getVolume", id = "audio-state-" + java.util.UUID.randomUUID())
    }
    private fun updateAudio(payload: JSONObject) {
        val state = payload.optJSONObject("volumeStatus") ?: payload
        val volume = state.optInt("volume", -1)
        tvVolume = volume.takeIf { it in 0..100 }
        tvMuted = when {
            state.has("mute") -> state.optBoolean("mute")
            state.has("muted") -> state.optBoolean("muted")
            else -> null
        }
        val muteText = when (tvMuted) { true -> "sessiz"; false -> "açık"; null -> "bilinmiyor" }
        audioLabel.text = "LG ses: ${tvVolume?.toString() ?: "bilinmiyor"} / 100 · $muteText"
    }
    private fun audioCommand(uri: String, payload: JSONObject = JSONObject()) {
        request(uri, payload, "audio-command-" + java.util.UUID.randomUUID())
    }
    private fun openTvSettings() {
        cancelNumber()
        clearHdmiReturn()
        if (!paired || !pointerReady) { report("Önce LG kumanda bağlantısını kurun."); return }
        // Quick settings may be an overlay and keep the HDMI source unchanged.
        // Explicit consent, fresh source and a short lease are required before routing.
        if (!KeyProbeService.connected || !BackgroundRouteSafety.validBox(boxApp) ||
            !RouteSafety.freshSource(android.os.SystemClock.elapsedRealtime(), lastForegroundAt) || foregroundApp.isBlank()) {
            key("MENU")
            report("LG ayar komutu gönderildi. Kumanda devri için erişilebilirlik ve güncel HDMI kaydı gerekli.")
            return
        }
        val token = generation
        android.app.AlertDialog.Builder(this).setTitle("LG hızlı ayar kumandası")
            .setMessage("LG menüsü açılınca yön tuşları ve OK, 2 dakika boyunca LG'ye gider. Menü açılmazsa veya kapanırsa HOME ya da uzun Geri ile Google TV kontrolüne dönün.")
            .setPositiveButton("Aç ve kontrol et") { _, _ ->
                val now = android.os.SystemClock.elapsedRealtime()
                if (token != generation || !paired || !pointerReady || !KeyProbeService.connected ||
                    !RouteSafety.freshSource(now, lastForegroundAt) || foregroundApp.isBlank()) {
                    report("LG bağlantısı veya kaynak bilgisi değişti. Tekrar deneyin.")
                    return@setPositiveButton
                }
                stopAuto()
                physicalMode.isChecked = false
                if (pointerPacket("type:button\nname:MENU\n\n")) {
                    settingsRouteSource = foregroundApp
                    settingsRouteUntil = now + SettingsRouteSafety.LEASE_MS
                    physicalMode.isChecked = true
                    report("LG hızlı ayar kumandası etkin (2 dakika).")
                }
            }.setNegativeButton("İptal", null).show()
    }
    private var lastChannelReadAt = -30000L
    private fun refreshChannel() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastChannelReadAt < 30000L) return
        lastChannelReadAt = now
        request("tv/getCurrentChannel", id = "current-channel-" + java.util.UUID.randomUUID())
    }
    private fun changeChannel(uri: String, payload: JSONObject = JSONObject()) {
        cancelNumber()
        if (!paired) { report("Önce LG TV ile eşleştirin."); return }
        request(uri, payload)
        val token = generation
        handler.postDelayed({ if (paired && token == generation) refreshChannel() }, 900)
    }
    private fun renderChannels(items: JSONArray) {
        channelList.removeAllViews()
        val entries = linkedMapOf<String, String>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.optString("channelId")
            if (id.isBlank() || entries.containsKey(id)) continue
            val label = listOf(item.optString("channelNumber"), item.optString("channelName")).filter { it.isNotBlank() }.joinToString(" – ")
            entries[id] = label.ifBlank { id }
        }
        channelList.addView(TextView(this).apply { text = "TV kanalları: ${entries.size}" })
        if (entries.isEmpty()) return
        val labels = entries.values.toList()
        val ids = entries.keys.toList()
        channelList.addView(Button(this).apply {
            text = "Kanal seç (${entries.size})"
            setOnClickListener {
                val token = generation
                android.app.AlertDialog.Builder(this@MainActivity).setTitle("TV kanalları")
                    .setItems(labels.toTypedArray()) { _, index ->
                        if (paired && token == generation) favoriteActions("channel", ids[index], labels[index])
                    }.setNegativeButton("İptal", null).show()
            }
        })
    }
    private fun loadApps() {
        if (!paired) { report("Önce LG TV ile eşleştirin."); return }
        appListRequestId = "apps-" + java.util.UUID.randomUUID()
        fallbackListRequestId = null
        request("com.webos.applicationManager/listLaunchPoints", id = appListRequestId!!)
    }
    private fun handleRequestError(id: String, error: String) {
        val uri = requestUris.remove(id) ?: id
        lastCommandError = "$uri: $error"
        val denied = error.contains("401") || error.contains("insufficient permissions", true)
        if (denied && uri in setOf("tv/getCurrentChannel", "tv/getChannelList", "tv/getExternalInputList", "com.webos.applicationManager/listApps", "com.webos.applicationManager/listLaunchPoints")) deniedUris.add(uri)
        refreshDiagnostics()
        if (id == "register") {
            // Rejected credentials must not trigger unattended pairing loops.
            disconnect()
            report("LG eşleştirme reddedildi. Bağlantı ayarlarından LG eşleştirmesini yenileyin.")
            return
        }
        if (uri == "tv/getChannelList" && denied) {
            if (::channelList.isInitialized) {
                channelList.removeAllViews()
                channelList.addView(TextView(this).apply { text = "LG kanal listesine izin vermiyor (401). Sayısal kumanda ve numara favorileri kullanılabilir." })
            }
            return
        }
        if (id.startsWith("source-")) {
            if (id == sourceRequestId) sourceRequestId = null
            return
        }
        when (id) {
            appListRequestId -> {
                appListRequestId = null
                fallbackListRequestId = "apps-fallback-" + java.util.UUID.randomUUID()
                request("com.webos.applicationManager/listApps", id = fallbackListRequestId!!)
            }
            pendingRequestId -> {
                clearHdmiReturn()
                pendingLaunch = null; pendingRequestId = null
                physicalMode.isChecked = false
                report("LG açılış hatası: $error")
            }
            else -> if (!id.startsWith("source-") && !id.startsWith("current-channel-") && !deniedUris.contains(uri)) report("LG hatası: $uri: $error")
        }
    }
    private fun renderCatalog(items: JSONArray, isInput: Boolean) {
        val panel = if (isInput) inputList else appList
        panel.removeAllViews()
        val entries = linkedMapOf<String, String>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            if (id.isBlank()) continue
            if (!isInput && item.has("visible") && !item.optBoolean("visible", true)) continue
            val title = item.optString(if (isInput) "label" else "title", id).ifBlank { id }
            entries[id] = title
        }
        if (isInput) { inputEntries = entries; renderInputs(); return }
        panel.addView(TextView(this).apply { text = "LG uygulamaları: ${entries.size}" })
        for ((id, title) in entries.entries.sortedBy { it.value.lowercase(java.util.Locale.ROOT) }) {
            panel.addView(Button(this).apply {
                text = title
                cardStyle(this)
                setOnClickListener {
                    favoriteActions(if (isInput) "input" else "app", id, title)
                }
            })
        }
    }
    private fun favoriteKey(): String = "favorites_$activeIp"
    private fun favorites(): JSONArray = try {
        JSONArray(preferences.getString(favoriteKey(), "[]") ?: "[]")
    } catch (_: Exception) { JSONArray() }
    private fun isFavorite(kind: String, id: String): Boolean {
        val items = favorites()
        return (0 until items.length()).any { i ->
            val item = items.optJSONObject(i)
            item?.optString("kind") == kind && item.optString("id") == id
        }
    }
    private fun toggleFavorite(kind: String, id: String, title: String) {
        if (!paired || activeIp.isBlank()) return
        val items = favorites()
        val exists = isFavorite(kind, id)
        val updated = JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("kind") != kind || item.optString("id") != id) updated.put(item)
        }
        if (!exists) {
            if (updated.length() >= 100) { report("En fazla 100 favori kaydedilebilir."); return }
            updated.put(JSONObject().put("kind", kind).put("id", id).put("title", title))
        }
        preferences.edit().putString(favoriteKey(), updated.toString()).apply()
        renderFavorites()
        refreshQuickFavorites()
        report(if (exists) "Favoriden çıkarıldı." else "Favoriye eklendi.")
    }
    private fun openFavorite(kind: String, id: String) {
        if (!paired) { report("Önce LG TV ile eşleştirin."); return }
        when (kind) {
            "input", "hdmi" -> openHdmi(kind,id)
            "app" -> launchTarget("system.launcher/launch", JSONObject().put("id", id))
            "channel" -> changeChannel("tv/openChannel", JSONObject().put("channelId", id))
            "channelNumber" -> openNumber(id)
        }
    }
    private fun favoriteActions(kind: String, id: String, title: String) {
        if (!paired) { report("Önce LG TV ile eşleştirin."); return }
        val token = generation
        val exists = isFavorite(kind, id)
        android.app.AlertDialog.Builder(this).setTitle(title)
            .setItems(arrayOf("Aç / İzle", if (exists) "Favoriden çıkar" else "Favoriye ekle")) { _, index ->
                if (paired && generation == token) {
                    if (index == 0) openFavorite(kind, id) else toggleFavorite(kind, id, title)
                }
            }.setNegativeButton("İptal", null).show()
    }
    private fun renderFavorites() {
        if (!::favoritesPanel.isInitialized) return
        favoritesPanel.removeAllViews()
        if (activeIp.isBlank()) {
            favoritesPanel.addView(TextView(this).apply { text = "Önce televizyon seçin." })
            return
        }
        val items = favorites()
        favoritesPanel.addView(TextView(this).apply { text = "Favoriler: " + items.length() })
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val kind = item.optString("kind")
            val id = item.optString("id")
            val title = item.optString("title")
            val token = generation
            val ip = activeIp
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Button(this).apply {
                text = if (kind == "input" || kind == "hdmi") inputTitle(id,title) else title; cardStyle(this)
                setOnClickListener { if (token == generation && ip == activeIp) openFavorite(kind,id) }
            }, LinearLayout.LayoutParams(0,-2,1f))
            row.addView(Button(this).apply {
                text = "Kaldır"; cardStyle(this)
                setOnClickListener { if (token == generation && ip == activeIp) toggleFavorite(kind,id,title) }
            })
            favoritesPanel.addView(row)
        }
    }
    private fun launchTarget(uri: String, payload: JSONObject) {
        handoffTestUntil = 0L
        if (!paired || !pointerReady) { report("LG kontrol ve kumanda bağlantısı hazırlanıyor. Bağlantı hazır olduğunda tekrar deneyin."); return }
        cancelNumber()
        clearHdmiReturn()
        armForExplicitLaunch()
        physicalMode.isChecked = false
        homeTransitionUntil = 0L
        sourceRequestId = null
        pendingLaunch = if (uri == "system.launcher/launch") payload.optString("id").takeIf { it.isNotBlank() } else null
        launchDeadline = android.os.SystemClock.elapsedRealtime() + 12000
        pendingRequestId = "launch-" + java.util.UUID.randomUUID()
        request(uri, payload, pendingRequestId!!)
        pollForeground()
        report("LG açılış komutu gönderildi.")
    }
    private fun String.toHttpUrlOrNullCompat(): HttpUrl? = try { Request.Builder().url(this).build().url } catch(e: Exception) { null }
    private fun request(uri: String,payload: JSONObject = JSONObject(), id: String = (if (uri.endsWith("getForegroundAppInfo")) "source-" else "req-") + java.util.UUID.randomUUID()) {
        if(!paired) { report("Önce LG TV ile eşleştirin."); return }
        if (deniedUris.contains(uri)) return
        if (requestUris.size >= 256) requestUris.clear()
        requestUris[id] = uri
        if(control?.send(JSONObject().put("type","request").put("id",id).put("uri","ssap://$uri").put("payload",payload).toString()) != true) report("LG bağlantısı yok")
    }
    private fun pointerPacket(packet: String): Boolean {
        val socket = pointer
        if (!paired || !pointerReady || socket == null) {
            report("Kumanda bağlantısı hazır değil")
            return false
        }
        // Do not accumulate stale mouse actions on a congested connection.
        if (socket.queueSize() > 8192L) return false
        return socket.send(packet)
    }
    private fun movePointer(dx: Int, dy: Int) {
        pointerPacket("type:move\ndx:${dx.coerceIn(-100,100)}\ndy:${dy.coerceIn(-100,100)}\ndown:0\n\n")
    }
    private fun key(name: String) {
        pointerPacket(RemotePacket.button(name))
    }
    override fun onDestroy() {
        idleHome = null
        KeyProbeService.onIdleHome = null; KeyProbeService.onCancelIdleHome = null
        clearHdmiReturn()
        val handoff = if (!isChangingConfigurations && settingsRouteUntil == 0L && autoArmed && routeKeys && KeyProbeService.router != null &&
            paired && pointerReady && preferences.getBoolean("standby_enabled", false) &&
            BackgroundRouteSafety.valid(foregroundApp, boxApp, android.os.SystemClock.elapsedRealtime(), lastForegroundAt))
            foregroundApp else null
        if (handoff != null) preferences.edit().putString("standby_last_event","Devir istendi: $handoff / " + java.util.Date().toString()).apply()
        KeyProbeService.clearRoute(); KeyProbeService.observer = null; stopped = true; handler.removeCallbacksAndMessages(null); generation++; paired = false; pointerReady = false; pointer?.cancel(); control?.cancel(); discoveryExecutor.shutdownNow(); client.dispatcher.executorService.shutdown(); KeyProbeService.resumeStandby(handoff); super.onDestroy() }
}
