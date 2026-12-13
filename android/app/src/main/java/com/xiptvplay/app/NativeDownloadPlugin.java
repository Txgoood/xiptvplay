package com.xiptvplay.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

@CapacitorPlugin(name = "NativeDownload")
public class NativeDownloadPlugin extends Plugin {
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private static final ConcurrentHashMap<String, AtomicBoolean> cancellations = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, ParallelDownload> parallelTransfers = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, HttpURLConnection> connections = new ConcurrentHashMap<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ConcurrentHashMap<String, PauseGate> pauseGates = new ConcurrentHashMap<>();

    private static final class PauseGate {
        volatile boolean paused;
        synchronized void pause() { paused = true; }
        synchronized void resume() { paused = false; notifyAll(); }
        synchronized void awaitResume(AtomicBoolean cancelled) throws InterruptedException {
            while (paused && !cancelled.get()) wait(250L);
        }
    }

    private boolean hasActiveTransport(int transport) {
        ConnectivityManager manager = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        Network network = manager == null ? null : manager.getActiveNetwork();
        NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasTransport(transport);
    }

    @PluginMethod
    public void downloadFile(PluginCall call) {
        final String id = call.getString("id");
        final String url = call.getString("url");
        final String relativePath = call.getString("path");
        final String downloadTitle = call.getString("title", "İndiriliyor");
        if (id == null || id.isEmpty() || url == null || url.isEmpty() || relativePath == null || relativePath.isEmpty()) {
            call.reject("İndirme bilgileri eksik.");
            return;
        }
        final boolean wifiOnly = call.getBoolean("wifiOnly", true);
        // Sınırlı sayıda eşzamanlı istekle sağlayıcının bağlantı kotasını koru.
        final int mobileConnections = Math.max(2, Math.min(4, call.getInt("mobileConnections", 4)));
        final String wifiRequired = "Bu indirme için Wi-Fi bağlantısı gerekli. Mobil veri için Ayarlar’dan Sadece Wi-Fi seçeneğini kapatın.";
        if (wifiOnly && !hasActiveTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            call.reject(wifiRequired);
            return;
        }
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        cancellations.put(id, cancelled);
        final PauseGate pauseGate = new PauseGate();
        pauseGates.put(id, pauseGate);
        executor.execute(() -> {
            OutputStream output = null;
            InputStream input = null;
            File target = null;
            try {
                File base = DownloadStorage.base(getContext());
                if (!base.exists() && !base.mkdirs()) throw new Exception("İndirme klasörü oluşturulamadı.");
                String safeName = new File(relativePath).getName();
                target = DownloadTarget.reserve(base, safeName);
                // Bağlantı kesilirse aynı dosyayı Range ile sürdür; hiçbir zaman kısmi dosyayı tamamlanmış sayma.
                long received = 0L;
                long total = -1L;
                long lastEmit = 0L;
                Exception lastError = null;
                String responseContentType = null;
                boolean parallelCompleted = false;
                if (!wifiOnly && hasActiveTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    ParallelDownload transfer = new ParallelDownload();
                    parallelTransfers.put(id, transfer);
                    try {
                        parallelCompleted = transfer.download(new URL(url), target, mobileConnections, () -> {
                            pauseGate.awaitResume(cancelled);
                            if (cancelled.get()) throw new InterruptedException();
                        }, (bytes, length) -> publishProgress(id, downloadTitle, cancelled, bytes, length));
                    } finally {
                        parallelTransfers.remove(id, transfer);
                    }
                    if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                    if (!parallelCompleted) {
                        DownloadForegroundService.clearDownloadProgress(id);
                        publishProgress(id, downloadTitle, cancelled, 0L, -1L);
                    }
                }
                for (int attempt = 0; attempt < 5; attempt++) {
                    if (parallelCompleted) break;
                    if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                    if (wifiOnly && !hasActiveTransport(NetworkCapabilities.TRANSPORT_WIFI)) throw new Exception(wifiRequired);
                    HttpURLConnection connection = null;
                    try {
                        connection = DownloadRedirects.open(new URL(url),
                            received > 0 ? "bytes=" + received + "-" : null,
                            null, 30000, 30000, active -> connections.put(id, active));
                        int code = connection.getResponseCode();
                        responseContentType = connection.getContentType();
                        if (code != 200 && code != 206) throw new java.io.IOException("Sunucu HTTP " + code + " yanıtı verdi.");
                        boolean append = received > 0 && code == 206;
                        if (code == 206) {
                            String range = connection.getHeaderField("Content-Range");
                            if (range == null || !range.startsWith("bytes " + received + "-"))
                                throw new java.io.IOException("Sunucu beklenen Range konumunu döndürmedi.");
                            int slash = range.indexOf('/');
                            if (slash > 0 && !range.substring(slash + 1).equals("*"))
                                total = Long.parseLong(range.substring(slash + 1).trim());
                        } else {
                            // Sunucu Range desteklemiyorsa eskisini ekleme: dosyayı sıfırdan indir.
                            if (received > 0) {
                                DownloadForegroundService.clearDownloadProgress(id);
                            }
                            received = 0L;
                            total = connection.getContentLengthLong();
                        }
                        if (total <= 0 && connection.getContentLengthLong() > 0)
                            total = received + connection.getContentLengthLong();
                        input = new BufferedInputStream(connection.getInputStream(), 256 * 1024);
                        // Some Xtream .mp4/.mkv endpoints actually serve HLS manifests.
                        // Detect the body, not only the extension, and save complete TS segments.
                        BufferedInputStream detectedInput = (BufferedInputStream) input;
                        detectedInput.mark(4096);
                        byte[] sniffBytes = new byte[1024];
                        int sniffCount = detectedInput.read(sniffBytes);
                        detectedInput.reset();
                        String sniff = sniffCount > 0
                            ? new String(sniffBytes, 0, sniffCount, java.nio.charset.StandardCharsets.UTF_8).trim()
                            : "";
                        String mime = responseContentType == null ? "" : responseContentType.toLowerCase(java.util.Locale.ROOT);
                        boolean isHls = sniff.startsWith("#EXTM3U")
                            || mime.contains("mpegurl");
                        if (isHls) {
                            input.close();
                            input = null;
                            URL manifestUrl = connection.getURL();
                            connection.disconnect();
                            int extensionIndex = safeName.lastIndexOf('.');
                            String tsName = (extensionIndex > 0 ? safeName.substring(0, extensionIndex) : safeName) + ".ts";
                            // A different extension prevents an MPEG-TS file being mislabeled as MP4.
                            if (!target.getName().endsWith(".ts")) {
                                File reserved = DownloadTarget.reserve(base, tsName);
                                target.delete();
                                target = reserved;
                            }
                            long hlsBytes = HlsSegmentDownload.download(manifestUrl, target,
                                active -> connections.put(id, active),
                                () -> {
                                    pauseGate.awaitResume(cancelled);
                                    if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                                    if (wifiOnly && !hasActiveTransport(NetworkCapabilities.TRANSPORT_WIFI))
                                        throw new java.io.IOException(wifiRequired);
                                },
                                (bytes, percent, estimatedTotal) -> publishProgress(id, downloadTitle, cancelled, bytes, estimatedTotal, percent, percent < 100));
                            received = hlsBytes;
                            total = hlsBytes;
                            responseContentType = "video/mp2t";
                            lastError = null;
                            break;
                        }
                        output = new BufferedOutputStream(new FileOutputStream(target, append), 256 * 1024);
                        byte[] buffer = new byte[256 * 1024];
                        int count;
                        long nextWifiCheck = 0L;
                        while (true) {
                            pauseGate.awaitResume(cancelled);
                            if (wifiOnly && android.os.SystemClock.elapsedRealtime() >= nextWifiCheck) {
                                if (!hasActiveTransport(NetworkCapabilities.TRANSPORT_WIFI)) throw new Exception(wifiRequired);
                                nextWifiCheck = android.os.SystemClock.elapsedRealtime() + 1000L;
                            }
                            if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                            count = input.read(buffer);
                            if (count == -1) break;
                            output.write(buffer, 0, count);
                            received += count;
                            long now = android.os.SystemClock.elapsedRealtime();
                            if (now - lastEmit >= 1000L) {
                                publishProgress(id, downloadTitle, cancelled, received, total);
                                lastEmit = now;
                            }
                        }
                        output.flush();
                        output.close(); output = null;
                        input.close(); input = null;
                        if (total > 0 && received != total)
                            throw new java.io.EOFException("Akış erken bitti: " + received + "/" + total);
                        lastError = null;
                        break;
                    } catch (java.io.IOException networkError) {
                        lastError = networkError;
                        if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                        // 401/403/404 gibi kalıcı HTTP yanıtlarında gereksiz yeniden deneme yapma.
                        if (networkError.getMessage() != null &&
                            networkError.getMessage().matches(".*HTTP (400|401|403|404|410|416).*")) throw networkError;
                        if (attempt == 4) throw networkError;
                    } finally {
                        try { if (output != null) { output.flush(); output.close(); } } catch (Exception ignored) {}
                        try { if (input != null) input.close(); } catch (Exception ignored) {}
                        output = null; input = null;
                        if (connection != null) connection.disconnect();
                        connections.remove(id, connection);
                    }
                    // Exponential backoff, iptal edilebilir.
                    long delay = Math.min(12000L, 1000L << attempt);
                    for (long waited = 0; waited < delay; waited += 250L) {
                        if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                        Thread.sleep(Math.min(250L, delay - waited));
                    }
                }
                if (lastError != null) throw lastError;
                if (cancelled.get()) throw new InterruptedException("İndirme iptal edildi.");
                if (target.length() <= 0) throw new Exception("İndirilen dosya boş.");
                if (total > 0 && target.length() != total) throw new Exception("İndirilen dosyanın boyutu uyuşmuyor.");
                MediaDownloadValidation.verify(target, responseContentType);
                DownloadForegroundService.updateDownloadProgress(getContext(), id, downloadTitle, target.length(), total > 0 ? total : target.length(), true);
                JSObject finalEvent = new JSObject();
                finalEvent.put("id", id);
                finalEvent.put("bytes", target.length());
                finalEvent.put("sampledAtMs", android.os.SystemClock.elapsedRealtime());
                finalEvent.put("contentLength", total > 0 ? total : target.length());
                mainHandler.post(() -> notifyListeners("downloadProgress", finalEvent));
                JSObject result = new JSObject();
                result.put("path", DownloadStorage.path(getContext(),target));
                result.put("fileUri", android.net.Uri.fromFile(target).toString());
                result.put("bytes", target.length());
                call.resolve(result);
            } catch (Exception error) {
                if (target != null && target.exists()) target.delete();
                if (cancelled.get()) call.reject("İndirme iptal edildi.");
                else call.reject("İndirme başarısız: " + (error.getMessage() == null ? error.toString() : error.getMessage()));
            } finally {
                try { if (output != null) output.close(); } catch (Exception ignored) {}
                try { if (input != null) input.close(); } catch (Exception ignored) {}
                HttpURLConnection connection = connections.remove(id);
                if (connection != null) connection.disconnect();
                cancellations.remove(id);
                pauseGates.remove(id);
                DownloadForegroundService.clearDownloadProgress(id);
            }
        });
    }

    private void publishProgress(String id, String title, AtomicBoolean cancelled, long bytes, long total) {
        publishProgress(id, title, cancelled, bytes, total, -1, false);
    }

    private void publishProgress(String id, String title, AtomicBoolean cancelled, long bytes, long total, int percent, boolean estimated) {
        JSObject event = new JSObject();
        if (percent >= 0) event.put("percent", percent);
        if (percent >= 0) event.put("estimatedTotal", estimated);
        event.put("id", id);
        event.put("bytes", bytes);
        event.put("contentLength", total);
        event.put("sampledAtMs", android.os.SystemClock.elapsedRealtime());
        mainHandler.post(() -> {
            if (cancelled.get() || cancellations.get(id) != cancelled) return;
            notifyListeners("downloadProgress", event);
            DownloadForegroundService.updateDownloadProgress(getContext(), id, title, bytes, total, false);
        });
    }

    public static void cancelDownloadById(String id) {
        if (id == null) return;
        AtomicBoolean flag = cancellations.get(id);
        if (flag != null) flag.set(true);
        PauseGate gate = pauseGates.get(id);
        if (gate != null) gate.resume();
        ParallelDownload transfer = parallelTransfers.get(id);
        if (transfer != null) transfer.cancel();
        HttpURLConnection connection = connections.get(id);
        if (connection != null) connection.disconnect();
    }

    @PluginMethod
    public void pauseDownload(PluginCall call) {
        String id = call.getString("id");
        PauseGate gate = id == null ? null : pauseGates.get(id);
        if (gate == null) { call.reject("Aktif indirme bulunamadı."); return; }
        gate.pause();
        call.resolve();
    }

    @PluginMethod
    public void resumeDownload(PluginCall call) {
        String id = call.getString("id");
        PauseGate gate = id == null ? null : pauseGates.get(id);
        if (gate == null) { call.reject("Devam ettirilecek indirme bulunamadı."); return; }
        gate.resume();
        call.resolve();
    }

    @PluginMethod
    public void cancelDownload(PluginCall call) {
        String id = call.getString("id");
        cancelDownloadById(id);
        call.resolve();
    }
}
