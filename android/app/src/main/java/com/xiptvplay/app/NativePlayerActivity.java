package com.xiptvplay.app;

import android.app.Activity;
import android.app.UiModeManager;
import android.view.KeyEvent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import java.util.Arrays;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.net.Uri;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.ui.DefaultTimeBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.ui.PlayerView;


import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class NativePlayerActivity extends Activity {
    private static volatile NativePlayerActivity activeInstance;

    public static void closeActivePlayer() {
        NativePlayerActivity activity = activeInstance;
        if (activity != null) {
            activity.runOnUiThread(activity::closePlayerAndFinish);
        }
    }

    private boolean isTvDevice() {
        UiModeManager manager = (UiModeManager) getSystemService(UI_MODE_SERVICE);
        return manager != null && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private void closePlayerAndFinish() {
        savePlaybackPosition();
        releasePlayer();
        if (!isFinishing()) {
            if (isTvDevice()) finish(); else finishAndRemoveTask();
        }
    }

    private ExoPlayer player;
    private PlayerView playerView;
    private float videoZoom = 1f;
    private float pinchStartDistance = 0f;
    private float pinchStartZoom = 1f;
    private boolean pinchActive = false;
    private boolean multiTouchGesture, verticalGesture, touchMoved, rightGesture, secondTap;
    private float touchX, touchY, firstTapX, firstTapY, gestureStartLevel;
    private long firstTapTime = -1L;
    private int touchSlop, doubleTapSlop;
    private AudioManager audioManager;
    private Button forwardButton;
    private TextView gestureFeedback;
    private FrameLayout root;
    private FrameLayout videoContainer;
    private LinearLayout topBar;
    private TextView currentEpisodeTitleView;
    private LinearLayout bottomBar;
    private LinearLayout actionButtons;
    private ImageButton fullscreenButton;
    private ImageButton closeButton;
    private String currentUrl;
    private int historyIndex;
    private final java.util.Map<Integer, JSONObject> history = new java.util.LinkedHashMap<>();
    private String progressPreferenceKey;
    private String profileId = "parent";
    private ImageButton playPauseButton;
    private boolean displayedPause = false;
    private boolean scrubbing = false;
    private boolean controlDialogOpen = false;
    private int controlDialogCount = 0;
    private boolean resumePlayWhenReady = true;
    private long resumePositionMs = 0L;
    private androidx.media3.common.TrackSelectionParameters resumeTracks;
    private float resumeSpeed = 1f, resumeVolume = 1f;
    private long lastCheckpointMs = 0L;
    private long lastPositionSecond = -1L, lastDurationSecond = -1L;
    private Button speedButton;
    private Button subtitleButton;
    private ImageButton audioButton;
    private ImageButton nextButton;
    private TextView positionText;
    private TextView durationText;
    private DefaultTimeBar timeBar;
    private final Runnable progressUpdater = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            if (controlsVisible && !isInPictureInPictureMode() && !scrubbing) updateProgressLabels();
            savePlaybackPosition(false);
            controlsHandler.postDelayed(this, PlayerUiPolicy.tickDelay(controlsVisible, player.getPlayWhenReady(), isInPictureInPictureMode()));
        }
    };
    private OrientationEventListener orientationListener;
    private boolean fullscreen = false;
    private boolean changingOrientation = false;
    private float lastVolume = 1f;
    private float lastBrightness = 0.7f;
    private String nextUrl;
    private String nextTitle;
    private String nextNextUrl;
    private String nextNextTitle;
    private static final String PIP_PAUSE_ACTION = "com.xiptvplay.app.PIP_TOGGLE_PAUSE";
    private static final String PIP_NEXT_ACTION = "com.xiptvplay.app.PIP_NEXT_EPISODE";
    private static final String PIP_CLOSE_ACTION = "com.xiptvplay.app.PIP_CLOSE_PLAYER";
    private BroadcastReceiver pipActionReceiver;
    private JSONArray offlineEpisodeQueue;
    private int offlineEpisodeIndex = 0;
    private final Handler controlsHandler = new Handler(Looper.getMainLooper());
    private boolean controlsVisible = true;
    private JSONArray liveQueue;
    private int liveIndex;
    private boolean isLive;
    private int consumedRemoteKey = -1;
    private final Runnable showControlsAfterTap = () -> {
        firstTapTime = -1L;
        if (root != null) root.performClick();
    };
    private final Runnable hideGestureFeedback = () -> {
        if (gestureFeedback != null) gestureFeedback.setVisibility(View.INVISIBLE);
    };
    private final Runnable hideControlsRunnable = () -> { if (!scrubbing && !controlDialogOpen) setControlsVisible(false); };
    private final Runnable orientationResetRunnable = () -> changingOrientation = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = this;
        pipActionReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                if (PIP_CLOSE_ACTION.equals(intent.getAction())) {
                    closePlayerAndFinish();
                    return;
                }
                if (player == null) return;
                if (PIP_PAUSE_ACTION.equals(intent.getAction())) {
                    togglePlayback();
                } else if (PIP_NEXT_ACTION.equals(intent.getAction())) {
                    playNextEpisode();
                    updatePipActions();
                }
            }
        };
        IntentFilter pipFilter = new IntentFilter();
        pipFilter.addAction(PIP_PAUSE_ACTION);
        pipFilter.addAction(PIP_NEXT_ACTION);
        pipFilter.addAction(PIP_CLOSE_ACTION);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pipActionReceiver, pipFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(pipActionReceiver, pipFilter);
        }
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        setRequestedOrientation(isTvDevice() ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setOnClickListener(v -> showControlsTemporarily());
        root.setOnTouchListener((view, event) -> handlePlayerTouch(event));
        ViewConfiguration touchConfig = ViewConfiguration.get(this);
        touchSlop = touchConfig.getScaledTouchSlop();
        doubleTapSlop = touchConfig.getScaledDoubleTapSlop();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        videoContainer = new FrameLayout(this);
        videoContainer.setClipChildren(true);
        FrameLayout.LayoutParams videoParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER
        );
        root.addView(videoContainer, videoParams);
        // İlk açılışta da dikey küçük oynatıcı boyutunu uygula; yön değişimini beklemesin.
        root.setFitsSystemWindows(true);

        playerView = new PlayerView(this);
        // Uygulamanin kendi oynatici kontrolleri kullaniliyor.
        // Media3/ExoPlayer varsayilan kontrol katmanini tamamen devre disi birak.
        playerView.setUseController(false);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        playerView.setKeepContentOnPlayerReset(true);
        videoContainer.addView(playerView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        // Dokunma alanı video yakınlaşsa da sabit kalır; düğmeler üst katmandadır.
        View gestureSurface = new View(this);
        gestureSurface.setTag("player-gesture-surface");
        gestureSurface.setOnTouchListener((view, event) -> handlePlayerTouch(event));
        videoContainer.addView(gestureSurface, new FrameLayout.LayoutParams(-1, -1));

        isLive = getIntent().getBooleanExtra("isLive", false);
        liveIndex = getIntent().getIntExtra("liveIndex", 0);
        try { liveQueue = new JSONArray(getIntent().getStringExtra("liveQueue")); } catch(Exception ignored) {}
        buildCustomControls();
        if (isTvDevice()) { root.setFocusableInTouchMode(true); playerView.setFocusable(false); videoContainer.setFocusable(false); root.requestFocus(); }
        gestureFeedback = new TextView(this);
        gestureFeedback.setTextColor(Color.WHITE);
        gestureFeedback.setTextSize(16);
        gestureFeedback.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable feedbackBackground = new GradientDrawable();
        feedbackBackground.setColor(0xDE202024);
        feedbackBackground.setCornerRadius(dp(18));
        gestureFeedback.setBackground(feedbackBackground);
        gestureFeedback.setVisibility(View.INVISIBLE);
        videoContainer.addView(gestureFeedback, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        setContentView(root);
        root.post(() -> {
            if (!fullscreen && root != null && videoContainer != null) {
                int initialWidth = root.getWidth();
                if (initialWidth <= 0) initialWidth = getResources().getDisplayMetrics().widthPixels;
                videoContainer.setLayoutParams(new FrameLayout.LayoutParams(
                    initialWidth, Math.round(initialWidth * 9f / 16f), Gravity.CENTER
                ));
            }
        });
        restartProgressUpdates();
        playerView.setOnClickListener(v -> {
            if (controlsVisible) setControlsVisible(false);
            else showControlsTemporarily();
        });
        // Görüntünün boş alanına dokunmak da kontrolleri tekrar açabilsin.
        videoContainer.setOnClickListener(v -> {
            if (!controlsVisible) showControlsTemporarily();
            else {
                controlsHandler.removeCallbacks(hideControlsRunnable);
                controlsHandler.postDelayed(hideControlsRunnable, isTvDevice()?5000:3500);
            }
        });
        videoContainer.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom) -> {
            if (right-left != oldRight-oldLeft) applyVideoBounds();
        });
        showControlsTemporarily();

        String url = getIntent().getStringExtra("url");
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(this, "Video adresi bulunamadı.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        boolean isLocalFile = getIntent().getBooleanExtra("isLocalFile", false);
        if (isLocalFile) {
            Uri localUri = Uri.parse(url);
            if (!"file".equalsIgnoreCase(localUri.getScheme()) || localUri.getPath() == null) {
                Toast.makeText(this, "Çevrimdışı dosya adresi geçersiz.", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            File localFile = new File(localUri.getPath());
            if (!localFile.isFile() || !localFile.canRead() || localFile.length() <= 0L) {
                Toast.makeText(this, "İndirilen video dosyası telefonda bulunamadı veya okunamıyor.", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            // Canonical file URI ensures Media3 receives a local file URI, never an HTTP stream.
            url = Uri.fromFile(localFile).toString();
        }
        currentUrl = url;
        profileId = getIntent().getStringExtra("profileId");
        if (profileId == null || profileId.isEmpty()) profileId = "parent";
        progressPreferenceKey = TrackPolicy.progressKey(profileId,url);
        nextUrl = getIntent().getStringExtra("nextUrl");
        nextTitle = getIntent().getStringExtra("nextTitle");
        nextNextUrl = getIntent().getStringExtra("nextNextUrl");
        nextNextTitle = getIntent().getStringExtra("nextNextTitle");
        String offlineQueueData = getIntent().getStringExtra("offlineEpisodeQueue");
        if (offlineQueueData != null) {
            try {
                offlineEpisodeQueue = new JSONArray(offlineQueueData);
                setOfflineNextFromQueue();
            } catch (Exception ignored) { offlineEpisodeQueue = null; }
        }
        updateNextButtonVisibility();

        var progress = getSharedPreferences("playback_progress", MODE_PRIVATE);
        long fallback = Math.max(0, getIntent().getIntExtra("startMs",0));
        if ("parent".equals(profileId) && fallback == 0) {
            fallback = progress.getLong("native_player_position_" + Integer.toHexString(url.hashCode()),0L);
        }
        resumePositionMs = isLive ? 0L : progress.getLong(progressPreferenceKey, fallback);
        initializePlayer();

        orientationListener = new OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int orientation) {
                if (orientation == ORIENTATION_UNKNOWN || changingOrientation) return;
                if ((orientation >= 60 && orientation <= 120) || (orientation >= 240 && orientation <= 300)) {
                    if (!fullscreen) setFullscreen(true);
                } else if ((orientation <= 25 || orientation >= 335) && fullscreen) {
                    setFullscreen(false);
                }
            }
        };
        if (orientationListener.canDetectOrientation()) orientationListener.enable();
    }

    private void initializePlayer() {
        if (player != null || currentUrl == null || isFinishing()) return;
        int bufferSeconds = Math.max(3, Math.min(45, getIntent().getIntExtra("bufferSeconds", 15)));
        int minBufferMs = bufferSeconds * 1000;
        int maxBufferMs = Math.min(90000, Math.max(minBufferMs * 2, 15000));
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
            .setBufferDurationsMs(minBufferMs, maxBufferMs, Math.min(1500, minBufferMs), Math.min(3000, minBufferMs))
            .build();
        // Match the User-Agent used for Xtream catalog requests. Some providers
        // reject Media3's default ExoPlayer user agent on movie/series endpoints.
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
            .setUserAgent("IPTVSmartersPro")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000);
        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(this, httpFactory);
        playbackFactory = dataSourceFactory;
        player = new ExoPlayer.Builder(this, new androidx.media3.exoplayer.DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl).build();
        if (resumeTracks == null) resetTracks();
        else player.setTrackSelectionParameters(resumeTracks);
        player.setPlaybackSpeed(resumeSpeed);player.setVolume(resumeVolume);
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                String message = "Oynatma hatası: " + error.getErrorCodeName();
                int status = 0;
                Throwable cause = error;
                while (cause != null) {
                    if (cause instanceof HttpDataSource.InvalidResponseCodeException) {
                        status = ((HttpDataSource.InvalidResponseCodeException) cause).responseCode;
                        message = "Oynatma hatası: HTTP " + status;
                        if (status == 401 || status == 403) message += " (erişim reddedildi)";
                        else if (status == 404) message += " (video adresi bulunamadı)";
                        else if (status == 429) message += " (istek sınırı)";
                        else if (status >= 500) message += " (sunucu hatası)";
                        break;
                    }
                    cause = cause.getCause();
                }
                if (status == 0 && (recoverSource(error) || recoverAudio(error))) return;
                boolean network = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                    || error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT;
                if (player != null && TrackPolicy.retry(status,network,retries)) {
                    controlsHandler.removeCallbacks(retryPlayback);
                    controlsHandler.postDelayed(retryPlayback,1500L << retries++);
                    return;
                }
                // Never print a credential-bearing stream URL in an error toast.
                Toast.makeText(NativePlayerActivity.this, message, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                String info = trackInfo(tracks);
                if (!info.isEmpty() && currentUrl!=null && !isLive) getSharedPreferences("media_info94",MODE_PRIVATE).edit().putString(TrackPolicy.progressKey(profileId,currentUrl),info).apply();
                updateSubtitleButton(tracks);
                updateAudioButton(tracks);
                refreshTracks();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                updatePipActions();
                updatePlayPauseButton();
            }

            @Override public void onPlayWhenReadyChanged(boolean ready, int reason) {
                updatePlayPauseButton();
                if (!ready) savePlaybackPosition();
                restartProgressUpdates();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (player == null) return;
                updatePlayPauseButton();
                if (playbackState == Player.STATE_READY) retries = 0;
                refreshTracks();
                if(controlsVisible && !scrubbing)updateProgressLabels();
                if (playbackState == Player.STATE_ENDED && nextUrl != null && !nextUrl.isEmpty()) {
                    playNextEpisode();
                }
            }
        });

        String title = currentEpisodeTitleView == null ? getIntent().getStringExtra("title") : currentEpisodeTitleView.getText().toString();
        MediaItem item = mediaItem(currentUrl,title);
        player.setMediaItem(item);
        if (resumePositionMs > 0L) player.seekTo(resumePositionMs);
        player.prepare();
        player.setPlayWhenReady(resumePlayWhenReady);
        lastPositionSecond = -1; lastDurationSecond = -1;
        updatePlayPauseButton();
        restartProgressUpdates();

    }

    private void buildCustomControls() {
        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setPadding(dp(12), dp(6), dp(12), dp(6));
        topBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xD9000000,0x00000000}));
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP
        );
        videoContainer.addView(topBar, topParams);

        currentEpisodeTitleView = new TextView(this);
        TextView title = currentEpisodeTitleView;
        title.setText(getIntent().getStringExtra("title") == null ? "XIPTV Play" : getIntent().getStringExtra("title"));
        title.setTextColor(Color.WHITE);
        title.setTextSize(13);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(0, 0, dp(8), 0);
        topBar.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));

        closeButton = makeIconButton("close", "Videoyu kapat", false);
        closeButton.setContentDescription("Videoyu kapat");
        closeButton.setMinimumWidth(dp(44));
        closeButton.setPadding(0, 0, 0, 0);
        closeButton.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        closeButton.setElevation(0);
        closeButton.setOnClickListener(v -> closePlayerAndFinish());
        topBar.addView(closeButton);

        bottomBar = new LinearLayout(this);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(dp(8), dp(6), dp(8), dp(8));
        bottomBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xEC000000,0x00000000}));
        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        );
        videoContainer.addView(bottomBar, bottomParams);

        fullscreenButton = makeIconButton("fullscreen", "Tam ekran / küçük ekran", false);
        fullscreenButton.setContentDescription("Tam ekran / küçük ekran");
        fullscreenButton.setOnClickListener(v -> setFullscreen(!fullscreen));

        LinearLayout timelineRow = new LinearLayout(this);
        timelineRow.setGravity(Gravity.CENTER_VERTICAL);
        timelineRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.addView(timelineRow, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ));
        positionText = new TextView(this);
        positionText.setText("00:00");
        positionText.setTextColor(Color.WHITE);
        positionText.setTextSize(11);
        timelineRow.addView(positionText, new LinearLayout.LayoutParams(dp(48), -2));

        timeBar = new DefaultTimeBar(this, null);
        timeBar.setFocusable(true);
        timeBar.setContentDescription("Oynatma konumu");
        timeBar.setPlayedColor(0xFF00DCEA);timeBar.setScrubberColor(Color.WHITE);
        timeBar.setBufferedColor(0x99FFFFFF);timeBar.setUnplayedColor(0x55FFFFFF);
        timelineRow.addView(timeBar, new LinearLayout.LayoutParams(0, dp(28), 1));

        durationText = new TextView(this);
        durationText.setText("--:--");
        durationText.setTextColor(Color.WHITE);
        durationText.setTextSize(11);
        durationText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        timelineRow.addView(durationText, new LinearLayout.LayoutParams(dp(48), -2));
        forwardButton = makeButton("+10 sn");
        forwardButton.setContentDescription("10 saniye ileri sar");
        forwardButton.setEnabled(false);
        forwardButton.setOnClickListener(v -> seekByTenSeconds(true));
        timelineRow.addView(forwardButton);

        timeBar.addListener(new androidx.media3.ui.TimeBar.OnScrubListener() {
            @Override public void onScrubStart(androidx.media3.ui.TimeBar bar, long position) { scrubbing=true; controlsHandler.removeCallbacks(hideControlsRunnable); }
            @Override public void onScrubMove(androidx.media3.ui.TimeBar bar, long position) {
                positionText.setText(formatTime(position));
            }
            @Override public void onScrubStop(androidx.media3.ui.TimeBar bar, long position, boolean canceled) {
                scrubbing=false;lastPositionSecond=-1;
                if (player != null && !canceled) { player.seekTo(position); savePlaybackPosition(); }
                updateProgressLabels();
                showControlsTemporarily();
            }
        });

        actionButtons = new LinearLayout(this);
        actionButtons.setGravity(Gravity.CENTER);
        actionButtons.setOrientation(LinearLayout.HORIZONTAL);
        HorizontalScrollView actionsScroll = new HorizontalScrollView(this);
        actionsScroll.setHorizontalScrollBarEnabled(false);actionsScroll.setFillViewport(true);
        actionButtons.setMinimumWidth(dp(8 * 52));
        actionsScroll.addView(actionButtons,new FrameLayout.LayoutParams(-1,dp(48)));
        bottomBar.addView(actionsScroll,new LinearLayout.LayoutParams(-1,dp(48)));

        audioButton = makeIconButton("audio", "Ses parçası", false);
        audioButton.setOnLongClickListener(v -> { if(player!=null) showControlDialog(new AlertDialog.Builder(this).setTitle("Teknik medya bilgileri").setMessage(trackInfo(player.getCurrentTracks())+"\nSes düzeyi %"+Math.round(player.getVolume()*100)).setNegativeButton("Kapat",null).create()); return true; });
        audioButton.setContentDescription("Ses parçası");
        audioButton.setOnClickListener(v -> showTracks(C.TRACK_TYPE_AUDIO));
        addCompactButton(actionButtons, audioButton);

        subtitleButton = makeButton("CC");
        subtitleButton.setContentDescription("Altyazı");
        subtitleButton.setOnClickListener(v -> showTracks(C.TRACK_TYPE_TEXT));
        addCompactButton(actionButtons, subtitleButton);

        ImageButton volumeButton = makeIconButton("volume", "Ses seviyesi", false);
        volumeButton.setContentDescription("Ses seviyesi");
        volumeButton.setOnClickListener(v -> showVolumeDialog());
        if (!isTvDevice()) addCompactButton(actionButtons, volumeButton);

        ImageButton brightnessButton = makeIconButton("brightness", "Parlaklık", false);
        brightnessButton.setContentDescription("Parlaklık");
        brightnessButton.setOnClickListener(v -> showBrightnessDialog());
        if (!isTvDevice()) addCompactButton(actionButtons, brightnessButton);

        playPauseButton = makeIconButton("play", "Oynat", true);
        playPauseButton.setOnClickListener(v -> togglePlayback());
        addCompactButton(actionButtons, playPauseButton);

        speedButton = makeButton("1×");
        speedButton.setContentDescription("Oynatma hızı");
        speedButton.setOnClickListener(v -> showSpeedDialog());
        addCompactButton(actionButtons, speedButton);

        nextButton = makeIconButton("next", "Sonraki bölüm", false);
        nextButton.setContentDescription("Sonraki bölüm");
        nextButton.setOnClickListener(v -> playNextEpisode());
        addCompactButton(actionButtons, nextButton);
        if (!isTvDevice()) addCompactButton(actionButtons, fullscreenButton);
    }

    private Button makeButton(String label) {return styleButton(new Button(this), label);}
    private Button styleButton(Button button,String label) {
        button.setText(label);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setMinWidth(dp(48));
        button.setMinimumWidth(dp(48));
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setTextColor(Color.WHITE);
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        GradientDrawable background=new GradientDrawable();background.setColor(0xCC202024);background.setCornerRadius(dp(24));
        background.setStroke(dp(1),0x26FFFFFF);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),background,null));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)
        );
        params.setMargins(dp(2), 0, dp(2), 0);
        button.setLayoutParams(params);
        return button;
    }

    private ImageButton makeIconButton(String icon,String description,boolean primary) {
        ImageButton button=new ImageButton(this);button.setContentDescription(description);
        button.setMinimumWidth(dp(48));button.setMinimumHeight(dp(48));
        button.setPadding(dp(12),dp(12),dp(12),dp(12));button.setScaleType(ImageView.ScaleType.CENTER);
        button.setBackgroundTintList(null);button.setStateListAnimator(null);
        int resource;
        switch(icon){
            case "close":resource=R.drawable.player_close;break;
            case "audio":resource=R.drawable.player_audio;break;
            case "volume":resource=R.drawable.player_volume;break;
            case "brightness":resource=R.drawable.player_brightness;break;
            case "next":resource=R.drawable.player_next;break;
            case "fullscreen":resource=R.drawable.player_fullscreen;break;
            default:resource=R.drawable.player_play;
        }
        button.setImageResource(resource);
        button.setImageTintList(ColorStateList.valueOf(primary?0xFF002E34:Color.WHITE));
        GradientDrawable shape=new GradientDrawable();shape.setColor(primary?0xFF00DCEA:0xCC202024);shape.setCornerRadius(dp(24));
        if(!primary)shape.setStroke(dp(1),0x26FFFFFF);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary?0x55000000:0x33FFFFFF),shape,null));
        return button;
    }

    private void updatePlayPauseButton() {
        if(playPauseButton==null||player==null)return;
        boolean pause=player.getPlayWhenReady()&&player.getPlaybackState()!=Player.STATE_ENDED;
        if(pause!=displayedPause || !playPauseButton.getContentDescription().equals(pause?"Duraklat":"Oynat")) {
            displayedPause=pause;playPauseButton.setImageResource(pause?R.drawable.player_pause:R.drawable.player_play);
            playPauseButton.setContentDescription(pause?"Duraklat":"Oynat");
        }
    }

    private void togglePlayback() {
        if(player==null)return;
        if(player.getPlayWhenReady())player.pause();else{if(player.getPlaybackState()==Player.STATE_ENDED)player.seekTo(0);player.play();}
        updatePlayPauseButton();updateProgressLabels();updatePipActions();showControlsTemporarily();
    }

    private void restartProgressUpdates() {
        controlsHandler.removeCallbacks(progressUpdater);
        if(player!=null)controlsHandler.post(progressUpdater);
    }

    private void addCompactButton(LinearLayout row, View button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1f);
        params.setMargins(dp(2), 0, dp(2), 0);
        row.addView(button, params);
        if(isTvDevice()){button.setFocusable(true);button.setOnFocusChangeListener((v,focused)->{v.setScaleX(focused?1.08f:1f);v.setScaleY(focused?1.08f:1f);v.setAlpha(focused?1f:0.8f);});}
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void savePlaybackPosition() {savePlaybackPosition(true);}
    private void savePlaybackPosition(boolean force) {
        if (player == null || progressPreferenceKey == null) return;
        long now=SystemClock.elapsedRealtime();
        if(!PlayerUiPolicy.shouldCheckpoint(now,lastCheckpointMs,force))return;
        lastCheckpointMs=now;
        long position = Math.max(0L, player.getCurrentPosition());
        long duration = Math.max(0L, player.getDuration());
        if (!isLive && player.getPlaybackState() != Player.STATE_IDLE) {
            long resume = player.getPlaybackState() == Player.STATE_ENDED ? 0L : position;
            getSharedPreferences("playback_progress", MODE_PRIVATE).edit()
                .putLong(progressPreferenceKey, resume).apply();
        }
        if (player.getPlaybackState() != Player.STATE_IDLE && (isLive || position > 0 || duration > 0)) {
            JSONObject entry = new JSONObject();
            try {
                entry.put("index", isLive ? liveIndex : historyIndex);
                entry.put("positionMs", position);
                entry.put("durationMs", duration);
                entry.put("completed", player.getPlaybackState() == Player.STATE_ENDED);
                history.put(isLive ? liveIndex : historyIndex, entry);
            } catch (org.json.JSONException ignored) {
                // Oynatma konumu cihazda ayrıca saklanır.
            }
        }
        Intent historyData = new Intent();
        historyData.putExtra("history", new JSONArray(history.values()).toString());
        historyData.putExtra("positionMs", position);
        historyData.putExtra("durationMs", duration);
        historyData.putExtra("sameMedia", historyIndex == 0);
        setResult(Activity.RESULT_OK, historyData);
    }

    @Override
    protected void onPause() {
        savePlaybackPosition();
        super.onPause();
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                && player != null && player.isPlaying()) {
            try {
                PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(16, 9))
                    .setActions(buildPipActions())
                    .build();
                enterPictureInPictureMode(params);
            } catch (Exception ignored) {
                // PiP cihaz tarafından desteklenmiyorsa normal arka plan davranışı sürer.
            }
        }
    }

    private java.util.List<RemoteAction> buildPipActions() {
        if (android.os.Build.VERSION.SDK_INT < 26 || player == null) return java.util.Collections.emptyList();
        boolean playing = player.getPlayWhenReady();
        Intent toggle = new Intent(PIP_PAUSE_ACTION).setPackage(getPackageName());
        PendingIntent togglePending = PendingIntent.getBroadcast(this, 451, toggle,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        RemoteAction playPause = new RemoteAction(
            Icon.createWithResource(this, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play),
            playing ? "Duraklat" : "Oynat",
            playing ? "Videoyu duraklat" : "Videoyu oynat",
            togglePending);
        // Samsung / Android PiP kontrolleri sistem tarafindan cizilir.
        // Bu X eylemi sistem kontrol paneli acildiginda gorunur ve gercek
        // oynatici oturumunu durdurur (yalniz pencereyi gizlemez).
        Intent close = new Intent(PIP_CLOSE_ACTION).setPackage(getPackageName());
        PendingIntent closePending = PendingIntent.getBroadcast(this, 453, close,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        RemoteAction closeAction = new RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Kapat", "Videoyu ve sesi tamamen kapat", closePending);
        if (nextUrl == null || nextUrl.isEmpty()) {
            return Arrays.asList(playPause, closeAction);
        }
        Intent next = new Intent(PIP_NEXT_ACTION).setPackage(getPackageName());
        PendingIntent nextPending = PendingIntent.getBroadcast(this, 452, next,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        RemoteAction nextAction = new RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "Sonraki bölüm", "Sıradaki dizi bölümünü oynat", nextPending);
        return Arrays.asList(playPause, nextAction, closeAction);
    }

    private void updatePipActions() {
        if (android.os.Build.VERSION.SDK_INT < 26 || player == null) return;
        if (!isInPictureInPictureMode()) return;
        try {
            setPictureInPictureParams(new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(16, 9))
                .setActions(buildPipActions())
                .build());
        } catch (Exception ignored) {}
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            setControlsVisible(false);
        } else {
            showControlsTemporarily();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!isTvDevice()) return super.dispatchKeyEvent(event);
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                if (event.getEventTime() - event.getDownTime() >= 2000) {
                    savePlaybackPosition(); releasePlayer(); moveTaskToBack(true); finish();
                } else if (controlsVisible) setControlsVisible(false);
                else closePlayerAndFinish();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP && key == consumedRemoteKey) { consumedRemoteKey = -1; return true; }
        if (controlDialogOpen) return super.dispatchKeyEvent(event);
        if (!controlsVisible && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                consumedRemoteKey = key;
                if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) { showControlsTemporarily(); if(playPauseButton!=null)playPauseButton.requestFocus(); }
                else if(isLive && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) { if(event.getRepeatCount()==0) changeLiveChannel(key == KeyEvent.KEYCODE_DPAD_UP ? 1 : -1); }
                else if(isLive && key == KeyEvent.KEYCODE_DPAD_LEFT) showLiveChannels();
                else if(isLive && key == KeyEvent.KEYCODE_DPAD_RIGHT) showGestureFeedback(currentEpisodeTitleView.getText().toString());
                else if(key == KeyEvent.KEYCODE_DPAD_UP) showControlsTemporarily();
                else if(key == KeyEvent.KEYCODE_DPAD_DOWN) showGestureFeedback(currentEpisodeTitleView.getText().toString());
                else seekByTenSeconds(key == KeyEvent.KEYCODE_DPAD_RIGHT);
            }
            return true;
        }
        if (controlsVisible && event.getAction()==KeyEvent.ACTION_DOWN && (key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER)) {
            showControlsTemporarily();
            View current=getCurrentFocus();
            if(current==null||current==root){playPauseButton.requestFocus();consumedRemoteKey=key;return true;}
            if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(current==timeBar&&(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT))return super.dispatchKeyEvent(event);
                int direction=key==KeyEvent.KEYCODE_DPAD_UP?View.FOCUS_UP:key==KeyEvent.KEYCODE_DPAD_DOWN?View.FOCUS_DOWN:key==KeyEvent.KEYCODE_DPAD_LEFT?View.FOCUS_LEFT:View.FOCUS_RIGHT;
                View next=current.focusSearch(direction);
                if(next!=null&&next!=root&&next!=playerView&&next!=videoContainer)next.requestFocus();
                consumedRemoteKey=key;return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void changeLiveChannel(int delta) {
        if(liveQueue==null||liveQueue.length()<2){showGestureFeedback("Kanal listesi bulunamadı");return;}
        switchLiveChannel((liveIndex+delta+liveQueue.length())%liveQueue.length());
    }
    private void switchLiveChannel(int index) {
        if(player==null||liveQueue==null||index==liveIndex)return;
        JSONObject entry=liveQueue.optJSONObject(index);
        if(entry==null)return;
        String url=entry.optString("streamUrl"), title=entry.optString("title","Canlı TV");
        if(url.isEmpty())return;
        savePlaybackPosition();
        liveIndex=index;currentUrl=url;
        progressPreferenceKey = TrackPolicy.progressKey(profileId,url);
        resetTracks();
        player.setMediaItem(mediaItem(url,title));
        player.prepare();player.play();
        if(currentEpisodeTitleView!=null)currentEpisodeTitleView.setText(title);
        setControlsVisible(false);showGestureFeedback(title);
    }
    private void showLiveChannels() {
        if(liveQueue==null||liveQueue.length()==0){showGestureFeedback("Kanal listesi bulunamadı");return;}
        String[] titles=new String[liveQueue.length()];
        for(int i=0;i<titles.length;i++){JSONObject item=liveQueue.optJSONObject(i);titles[i]=item==null?"":item.optString("title");}
        new AlertDialog.Builder(this).setTitle("Kanal listesi").setSingleChoiceItems(titles,liveIndex,(d,i)->{d.dismiss();switchLiveChannel(i);}).setNegativeButton("Kapat",null).show();
    }

    @Override
    public void onBackPressed() {
        if (isTvDevice()) { if (controlsVisible) setControlsVisible(false); else closePlayerAndFinish(); return; }
        if (fullscreen) {
            setFullscreen(false);
        } else {
            super.onBackPressed();
        }
    }

    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        changingOrientation = true;
        setRequestedOrientation(enabled
            ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);

        fullscreenButton.setContentDescription(enabled ? "Küçük ekrana dön" : "Tam ekran");
        // Tam ekranda video tüm ekranı kaplar; çıkışta aynı ExoPlayer dikey ekranda 16:9 kart olur.
        int flags = enabled
            ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            : View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        applyVideoBounds();
        controlsHandler.removeCallbacks(orientationResetRunnable);
        controlsHandler.postDelayed(orientationResetRunnable,700);
        showControlsTemporarily();
    }

    private boolean handlePlayerTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchX = event.getRawX();
                touchY = event.getRawY();
                int[] rootLocation = new int[2];
                root.getLocationOnScreen(rootLocation);
                float center = rootLocation[0] + root.getWidth() / 2f;
                rightGesture = touchX >= center;
                secondTap = firstTapTime >= 0L
                    && event.getEventTime() - firstTapTime <= ViewConfiguration.getDoubleTapTimeout()
                    && (firstTapX >= center) == rightGesture
                    && Math.hypot(touchX - firstTapX, touchY - firstTapY) <= doubleTapSlop;
                if (firstTapTime >= 0L) {
                    controlsHandler.removeCallbacks(showControlsAfterTap);
                    firstTapTime = -1L;
                }
                multiTouchGesture = verticalGesture = touchMoved = pinchActive = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                multiTouchGesture = true;
                pinchStartDistance = pinchDistance(event);
                pinchStartZoom = videoZoom;
                pinchActive = pinchStartDistance > 12f;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (multiTouchGesture) {
                    if (pinchActive && event.getPointerCount() >= 2) {
                        float distance = pinchDistance(event);
                        if (distance > 12f) {
                            videoZoom = Math.max(1f, Math.min(3f, pinchStartZoom * distance / pinchStartDistance));
                            applyPinchZoom();
                        }
                    }
                    return true;
                }
                float dx = event.getRawX() - touchX;
                float dy = touchY - event.getRawY();
                if (!touchMoved && Math.max(Math.abs(dx), Math.abs(dy)) > touchSlop) {
                    touchMoved = true;
                    verticalGesture = Math.abs(dy) > Math.abs(dx);
                    if (verticalGesture) gestureStartLevel = rightGesture ? mediaVolumeFraction() : lastBrightness;
                }
                if (verticalGesture) adjustGestureLevel(dy);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                pinchActive = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                pinchActive = false;
                return true;
            case MotionEvent.ACTION_UP:
                pinchActive = false;
                if (!multiTouchGesture && !touchMoved && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
                    if (secondTap) seekByTenSeconds(rightGesture);
                    else {
                        firstTapX = touchX;
                        firstTapY = touchY;
                        firstTapTime = event.getEventTime();
                        controlsHandler.postDelayed(showControlsAfterTap, ViewConfiguration.getDoubleTapTimeout());
                    }
                }
                return true;
            default:
                return true;
        }
    }

    private boolean canSeek() {
        return player != null && player.isCurrentMediaItemSeekable() && player.getDuration() > 0;
    }

    private void seekByTenSeconds(boolean forward) {
        if (!canSeek()) {
            showGestureFeedback("Bu yayında sarma yok");
            return;
        }
        long position = player.getCurrentPosition() + (forward ? 10_000L : -10_000L);
        player.seekTo(Math.max(0L, Math.min(player.getDuration() - 1L, position)));
        savePlaybackPosition();
        updateProgressLabels();
        showGestureFeedback(forward ? "+10 sn" : "−10 sn");
        if (controlsVisible) showControlsTemporarily();
    }

    private float mediaVolumeFraction() {
        if (audioManager == null) return 0f;
        return (float) audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            / Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    }

    private void adjustGestureLevel(float distanceUp) {
        float level = Math.max(0f, Math.min(1f, gestureStartLevel + distanceUp / Math.max(1f, root.getHeight() * 0.5f)));
        if (rightGesture) {
            if (audioManager == null || audioManager.isVolumeFixed()) return;
            int maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int volume = Math.round(level * maxVolume);
            if (volume != audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0);
                } catch (SecurityException ignored) {
                    return;
                }
            }
            showGestureFeedback("Ses %" + Math.round(mediaVolumeFraction() * 100f));
        } else {
            setScreenBrightness(level);
            showGestureFeedback("Parlaklık %" + Math.round(lastBrightness * 100f));
        }
    }

    private void setScreenBrightness(float level) {
        lastBrightness = Math.max(0.05f, Math.min(1f, level));
        WindowManager.LayoutParams params = getWindow().getAttributes();
        if (params.screenBrightness == lastBrightness) return;
        params.screenBrightness = lastBrightness;
        getWindow().setAttributes(params);
    }

    private void showGestureFeedback(String label) {
        if (gestureFeedback == null || isInPictureInPictureMode()) return;
        if (!label.contentEquals(gestureFeedback.getText())) gestureFeedback.setText(label);
        gestureFeedback.setVisibility(View.VISIBLE);
        controlsHandler.removeCallbacks(hideGestureFeedback);
        controlsHandler.postDelayed(hideGestureFeedback, 850);
    }

    private float pinchDistance(MotionEvent event) {
        if (event.getPointerCount() < 2) return 0f;
        float dx = event.getX(0) - event.getX(1);
        float dy = event.getY(0) - event.getY(1);
        return (float) Math.hypot(dx, dy);
    }

    private void applyPinchZoom() {
        if (playerView == null) return;
        playerView.setPivotX(playerView.getWidth() / 2f);
        playerView.setPivotY(playerView.getHeight() / 2f);
        playerView.setScaleX(videoZoom);
        playerView.setScaleY(videoZoom);
    }

    private void applyVideoBounds() {
        if(root==null || videoContainer==null)return;
        int width=fullscreen?-1:root.getWidth();if(width==0)width=getResources().getDisplayMetrics().widthPixels;
        int height=fullscreen?-1:Math.round(width*9f/16f);
        android.view.ViewGroup.LayoutParams old=videoContainer.getLayoutParams();
        if(old.width!=width||old.height!=height)videoContainer.setLayoutParams(new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
    }

    private void showControlsTemporarily() {
        setControlsVisible(true);
        controlsHandler.removeCallbacks(hideControlsRunnable);
        if(!controlDialogOpen && !scrubbing)controlsHandler.postDelayed(hideControlsRunnable, 3500);
    }

    private void setControlsVisible(boolean visible) {
        if(isInPictureInPictureMode())visible=false;
        controlsVisible=visible;
        for(View bar:new View[]{topBar,bottomBar}) {
            if(bar==null)continue;
            bar.animate().cancel();bar.setAlpha(visible?1f:0f);
            // INVISIBLE ölçüyü korur; gizlenirken video SurfaceView yeniden boyutlanmaz.
            bar.setVisibility(visible?View.VISIBLE:View.INVISIBLE);
        }
        if(isTvDevice()&&!visible&&root!=null)root.requestFocus();
        if(visible&&!scrubbing)updateProgressLabels();
        restartProgressUpdates();
    }

    private String formatTime(long timeMs) {
        if (timeMs < 0 || timeMs == C.TIME_UNSET) return "--:--";
        long totalSeconds = timeMs / 1000;
        long seconds = totalSeconds % 60;
        long minutes = (totalSeconds / 60) % 60;
        long hours = totalSeconds / 3600;
        return hours > 0
            ? String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
            : String.format(Locale.getDefault(), "%02d:%02d", totalSeconds / 60, seconds);
    }

    private void updateProgressLabels() {
        if (player == null || timeBar == null) return;
        if (forwardButton != null) forwardButton.setEnabled(canSeek());
        long duration = player.getDuration();
        if (duration == C.TIME_UNSET || duration < 0) duration = 0;
        long position = Math.max(0, player.getCurrentPosition());
        long buffered = Math.max(position, player.getBufferedPosition());
        timeBar.setDuration(duration);
        timeBar.setPosition(position);
        timeBar.setBufferedPosition(Math.min(buffered, duration));
        if(lastPositionSecond!=position/1000){positionText.setText(formatTime(position));lastPositionSecond=position/1000;}
        if(lastDurationSecond!=duration/1000){durationText.setText(duration>0?formatTime(duration):"--:--");lastDurationSecond=duration/1000;}
    }

    private void showControlDialog(android.app.Dialog dialog) {
        controlDialogCount++;controlDialogOpen=true;controlsHandler.removeCallbacks(hideControlsRunnable);
        dialog.setOnDismissListener(ignored->{controlDialogCount=Math.max(0,controlDialogCount-1);controlDialogOpen=controlDialogCount>0;showControlsTemporarily();});
        dialog.show();
    }

    private MediaItem mediaItem(String url, String title) {
        Uri uri = Uri.parse(url);
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri)
            .setMediaId(title == null ? "XIPTV Play" : title);
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            String path = uri.getPath();
            int dot = path.lastIndexOf('.');
            String base = dot > path.lastIndexOf('/') ? path.substring(0,dot) : path;
            List<MediaItem.SubtitleConfiguration> files = new ArrayList<>();
            for (String suffix : new String[]{"", ".tr", ".en"}) {
                for (String ext : new String[]{"srt","vtt","ass","ssa"}) {
                    File file = new File(base + suffix + "." + ext);
                    if (!file.isFile() || !file.canRead() || file.length() == 0) continue;
                    String mime = ext.equals("srt") ? "application/x-subrip" :
                        ext.equals("vtt") ? "text/vtt" : "text/x-ssa";
                    files.add(new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
                        .setMimeType(mime).setLanguage(suffix.isEmpty() ? null : suffix.substring(1))
                        .setLabel("Harici " + ext.toUpperCase(Locale.ROOT)).build());
                }
            }
            builder.setSubtitleConfigurations(files);
        } else if (uri.isHierarchical()) {
            String output = uri.getQueryParameter("output");
            if ("m3u8".equalsIgnoreCase(output)) builder.setMimeType("application/x-mpegURL");
            if ("mpd".equalsIgnoreCase(output)) builder.setMimeType("application/dash+xml");
        }
        return builder.build();
    }

    private AlertDialog trackDialog;
    private int menuType;
    private int retries;
    private final Runnable retryPlayback = () -> {
        if (player != null && player.getPlayerError() != null && !isFinishing()) player.prepare();
    };

    private android.content.SharedPreferences trackPrefs() {
        return getSharedPreferences("track_languages_" + java.util.UUID.nameUUIDFromBytes(profileId.getBytes(java.nio.charset.StandardCharsets.UTF_8)), MODE_PRIVATE);
    }

    private DefaultDataSource.Factory playbackFactory;
    private boolean formatRetried, audioRetried;

    private boolean recoverSource(PlaybackException error) {
        if (player == null || player.getCurrentMediaItem() == null) return false;
        int code = error.errorCode;
        boolean manifest = code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
            || code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED;
        boolean container = code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
            || code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED;
        if (formatRetried || (!manifest && !container) || currentUrl == null ||
            !currentUrl.matches("(?i)^(https?|file)://.*")) return false;
        formatRetried = true;
        MediaItem item = player.getCurrentMediaItem();
        long position = Math.max(0,player.getCurrentPosition());
        if (manifest) {
            // A playlist suffix can redirect to a regular MP4, MKV or TS.
            player.setMediaSource(new androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(playbackFactory)
                .createMediaSource(item),position);
        } else {
            player.setMediaItem(item.buildUpon().setMimeType("application/x-mpegURL").build(),position);
        }
        player.prepare();
        return true;
    }

    private boolean recoverAudio(PlaybackException error) {
        if (player == null || audioRetried) return false;
        boolean audio = error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
            || error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED;
        if (error instanceof androidx.media3.exoplayer.ExoPlaybackException) {
            androidx.media3.common.Format f = ((androidx.media3.exoplayer.ExoPlaybackException)error).rendererFormat;
            audio |= f != null && f.sampleMimeType != null && f.sampleMimeType.startsWith("audio/");
        }
        if (!audio) return false;
        audioRetried = true;
        TrackSelectionOverride alternate = null;
        int best = -1;
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType()!=C.TRACK_TYPE_AUDIO) continue;
            for (int i=0;i<g.length;i++) {
                if (!g.isTrackSupported(i) || g.isTrackSelected(i)) continue;
                androidx.media3.common.Format f = g.getTrackFormat(i);
                int score = ("tr".equals(f.language)||"tur".equals(f.language)?2:0)
                    + ("audio/mp4a-latm".equals(f.sampleMimeType)?1:0);
                if (score>best) {best=score; alternate=new TrackSelectionOverride(g.getMediaTrackGroup(),i);}
            }
        }
        if (alternate==null) return false;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
            .setOverrideForType(alternate).build());
        Toast.makeText(this,"Ses hatası nedeniyle başka bir ses parçası deneniyor",Toast.LENGTH_LONG).show();
        player.prepare();
        return true;
    }

    private String trackInfo(Tracks tracks) {
        StringBuilder result = new StringBuilder();
        for (Tracks.Group g: tracks.getGroups()) {
            if (g.getType()!=C.TRACK_TYPE_AUDIO && g.getType()!=C.TRACK_TYPE_TEXT) continue;
            for (int i=0;i<g.length && result.length()<600;i++) {
                androidx.media3.common.Format f=g.getTrackFormat(i);
                result.append(g.getType()==C.TRACK_TYPE_AUDIO?"Ses ":"Altyazı ")
                    .append(f.language==null?"?":f.language).append(" · ").append(trackFormat(f))
                    .append(g.isTrackSupported(i)?"":" (desteklenmiyor)").append("\n");
            }
        }
        return result.toString().trim();
    }

    private String trackFormat(androidx.media3.common.Format f) {
        String mime = f.sampleMimeType==null?"":f.sampleMimeType;
        String codec = f.codecs==null?"":f.codecs;
        if (mime.contains("media3-cues")) mime=codec.contains("pgs")?"PGS":
            codec.contains("subrip")?"SRT":codec.contains("vtt")?"WebVTT":
            codec.contains("ssa")?"ASS/SSA":"Altyazı";
        return mime+(f.channelCount>0?" · "+f.channelCount+" kanal":"")
            +((f.selectionFlags & C.SELECTION_FLAG_FORCED)!=0?" · Zorunlu":"");
    }

    private void resetTracks() {
        formatRetried = audioRetried = false;
        controlsHandler.removeCallbacks(retryPlayback);
        retries = 0;
        if (trackDialog != null) trackDialog.dismiss();
        resumeTracks = null;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredAudioLanguage(trackPrefs().getString("audio","tr"))
            .setPreferredTextLanguage(trackPrefs().getString("text",null))
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,!trackPrefs().getBoolean("enabled",false))
            .build());
    }

    private void showTracks(int type) {
        if (player == null) return;
        menuType = type;
        trackDialog = new AlertDialog.Builder(this)
            .setTitle(type == C.TRACK_TYPE_TEXT ? "Altyazı" : "Ses parçası")
            .setSingleChoiceItems(new String[0], -1, null)
            .setNegativeButton("Kapat", null).create();
        showControlDialog(trackDialog);
        refreshTracks();
    }

    private void refreshTracks() {
        if (player == null || trackDialog == null || !trackDialog.isShowing()) return;
        int type = menuType;
        boolean text = type == C.TRACK_TYPE_TEXT;
        List<String> labels = new ArrayList<>();
        List<TrackSelectionOverride> choices = new ArrayList<>();
        int selected = -1, count = 0;
        if (text) {
            labels.add("Kapalı");
            choices.add(null);
            if (player.getTrackSelectionParameters().disabledTrackTypes.contains(type)) selected = 0;
        }
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != type) continue;
            for (int i = 0; i < group.length; i++) {
                androidx.media3.common.Format format = group.getTrackFormat(i);
                String name = TrackPolicy.label(format.language,format.label,text,++count);
                name += " · " + trackFormat(format) + " · #" + count;
                boolean supported = group.isTrackSupported(i);
                if (group.isTrackSelected(i)) selected = labels.size();
                labels.add(supported ? name : name + " (desteklenmiyor)");
                choices.add(supported ? new TrackSelectionOverride(group.getMediaTrackGroup(),i) : null);
            }
        }
        if (count == 0) {
            labels.add(player.getPlayerError() != null ? "Kaynak açılamadı" :
                player.getPlaybackState() == Player.STATE_READY || player.getPlaybackState() == Player.STATE_ENDED
                ? (text ? "Altyazı bulunamadı" : "Ses parçası bulunamadı") : "Parçalar aranıyor…");
            choices.add(null);
        } else if (!text && count == 1) labels.set(0,labels.get(0)+" (tek parça)");
        android.widget.ListView list = trackDialog.getListView();
        list.setAdapter(new android.widget.ArrayAdapter<String>(trackDialog.getContext(),
                android.R.layout.simple_list_item_single_choice,labels) {
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int row) { return (text && row == 0) || choices.get(row) != null; }
        });
        list.clearChoices();
        if (selected >= 0) {
            list.setItemChecked(selected,true);
            list.setSelection(selected);
        }
        list.setOnItemClickListener((parent,view,row,id) -> {
            if (player == null || row < 0 || row >= choices.size()) return;
            TrackSelectionOverride choice = choices.get(row);
            if (choice == null && !(text && row == 0)) return;
            trackDialog.dismiss();
            selectTrack(type,choice);
        });
    }

    void selectTrack(int type, TrackSelectionOverride choice) {
        boolean text = type == C.TRACK_TYPE_TEXT;
        var params = player.getTrackSelectionParameters().buildUpon()
            .clearOverridesOfType(type).setTrackTypeDisabled(type,choice == null);
        var prefs = trackPrefs().edit();
        if (text) prefs.putBoolean("enabled",choice != null);
        if (choice != null) {
            params.setOverrideForType(choice);
            String lang = TrackPolicy.language(choice.mediaTrackGroup.getFormat(choice.trackIndices.get(0)).language);
            if (lang != null) {
                prefs.putString(text ? "text" : "audio",lang);
                if (text) params.setPreferredTextLanguage(lang);
                else params.setPreferredAudioLanguage(lang);
            }
        }
        player.setTrackSelectionParameters(params.build());
        prefs.apply();
    }

    private void updateAudioButton(Tracks tracks) {
        boolean available = false;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() == C.TRACK_TYPE_AUDIO && group.length > 0) {
                available = true;
                break;
            }
        }
        if (audioButton != null) audioButton.setAlpha(available ? 1f : 0.65f);
    }

    private void updateSubtitleButton(Tracks tracks) {
        boolean available = false;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() == C.TRACK_TYPE_TEXT && group.length > 0) {
                available = true;
                break;
            }
        }
        if (subtitleButton != null) subtitleButton.setAlpha(available ? 1f : 0.65f);
    }

    private void showVolumeDialog() {
        if (player == null) return;
        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        seek.setProgress(Math.round(player.getVolume() * 100));
        LinearLayout layout = dialogLayout("Ses seviyesi");
        layout.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) {
                    player.setVolume(value / 100f);
                    if (value > 0) lastVolume = value / 100f;
                }
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        showControlDialog(new AlertDialog.Builder(this).setTitle("Ses seviyesi").setView(layout)
            .setPositiveButton("Sessiz", (d, w) -> player.setVolume(0f))
            .setNegativeButton("Kapat", null).setNeutralButton("Sesi aç", (d, w) -> player.setVolume(lastVolume)).create());
    }

    private void showBrightnessDialog() {
        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        seek.setProgress(Math.round(lastBrightness * 100));
        LinearLayout layout = dialogLayout("Ekran parlaklığı");
        layout.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                setScreenBrightness(value / 100f);
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        showControlDialog(new AlertDialog.Builder(this).setTitle("Ekran parlaklığı").setView(layout)
            .setPositiveButton("Tamam", null).setNegativeButton("Kapat", null).create());
    }

    private LinearLayout dialogLayout(String label) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(12), dp(20), dp(8));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(Color.WHITE);
        layout.addView(text);
        return layout;
    }

    private void showSpeedDialog() {
        if (player == null) return;
        final float[] speeds = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f, 6f, 8f, 10f, 12f, 16f};
        String[] labels = new String[speeds.length];
        for (int i = 0; i < speeds.length; i++) labels[i] = String.format(Locale.getDefault(), "%.2gx", speeds[i]).replace(".00x", "x").replace(".50x", ".5x").replace(".25x", ".25x").replace(".75x", ".75x");
        showControlDialog(new AlertDialog.Builder(this).setTitle("Oynatma hızı")
            .setSingleChoiceItems(labels, -1, (dialog, which) -> {
                player.setPlaybackSpeed(speeds[which]);
                speedButton.setText(labels[which]);
                dialog.dismiss();
            }).setNegativeButton("Kapat", null).create());
    }

    private void setOfflineNextFromQueue() {
        if (offlineEpisodeQueue == null) return;
        JSONObject first = offlineEpisodeQueue.optJSONObject(offlineEpisodeIndex);
        JSONObject second = offlineEpisodeQueue.optJSONObject(offlineEpisodeIndex + 1);
        nextUrl = first == null ? null : first.optString("uri", null);
        nextTitle = first == null ? null : first.optString("title", null);
        nextNextUrl = second == null ? null : second.optString("uri", null);
        nextNextTitle = second == null ? null : second.optString("title", null);
    }

    private void updateNextButtonVisibility() {
        boolean available=nextUrl!=null&&!nextUrl.trim().isEmpty();
        if(nextButton!=null)nextButton.setVisibility(available?View.VISIBLE:View.GONE);
        if(actionButtons!=null)actionButtons.setMinimumWidth(dp((available?8:7)*52));
    }

    private void playNextEpisode() {
        if (player == null || nextUrl == null || nextUrl.trim().isEmpty()) {
            Toast.makeText(this, "Sonraki bölüm bilgisi bulunamadı.", Toast.LENGTH_SHORT).show();
            return;
        }
        savePlaybackPosition();
        String urlToPlay = nextUrl;
        String titleToPlay = nextTitle;
        nextUrl = nextNextUrl;
        nextTitle = nextNextTitle;
        nextNextUrl = null;
        nextNextTitle = null;
        if (offlineEpisodeQueue != null) {
            offlineEpisodeIndex++;
            setOfflineNextFromQueue();
        }
        updateNextButtonVisibility();
        updatePipActions();
        resetTracks();
        MediaItem next = mediaItem(urlToPlay,titleToPlay);
        currentUrl = urlToPlay;
        historyIndex++;
        progressPreferenceKey = TrackPolicy.progressKey(profileId,urlToPlay);
        player.setMediaItem(next);
        player.prepare();
        player.play();
        if (currentEpisodeTitleView != null) {
            currentEpisodeTitleView.setText(titleToPlay == null || titleToPlay.isEmpty() ? "Sonraki bölüm" : titleToPlay);
        }
        if (titleToPlay != null && !titleToPlay.isEmpty()) {
            Toast.makeText(this, "Oynatılıyor: " + titleToPlay, Toast.LENGTH_SHORT).show();
        }
        showControlsTemporarily();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(player==null)initializePlayer();
        if (orientationListener != null && orientationListener.canDetectOrientation()) orientationListener.enable();
        showControlsTemporarily();
    }

    @Override
    protected void onStop() {
        savePlaybackPosition();
        // PiP'ye geciste Activity durabilir: pencere yasarken oynaticiyi
        // kapatmak mini pencerenin tamamen kaybolmasina yol aciyordu.
        if (!isInPictureInPictureMode()) {
            if(player!=null){resumePositionMs=player.getCurrentPosition();resumePlayWhenReady=player.getPlayWhenReady();resumeTracks=player.getTrackSelectionParameters();resumeSpeed=player.getPlaybackParameters().speed;resumeVolume=player.getVolume();}
            releasePlayer();
            controlsHandler.removeCallbacks(hideControlsRunnable);
            controlsHandler.removeCallbacks(progressUpdater);
            controlsHandler.removeCallbacks(showControlsAfterTap);
            controlsHandler.removeCallbacks(hideGestureFeedback);
            firstTapTime = -1L;
            hideGestureFeedback.run();
            if (orientationListener != null) orientationListener.disable();
        }
        super.onStop();
    }

    private void releasePlayer() {
        controlsHandler.removeCallbacks(retryPlayback);
        if (trackDialog != null) trackDialog.dismiss();
        ExoPlayer oldPlayer = player;
        player = null;
        if (playerView != null) {
            try {
                playerView.setPlayer(null);
            } catch (Exception ignored) {
            }
        }
        if (oldPlayer != null) {
            try {
                oldPlayer.setVolume(0f);
                oldPlayer.pause();
                oldPlayer.stop();
                oldPlayer.clearMediaItems();
            } catch (Exception ignored) {
            }
            try {
                oldPlayer.release();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (pipActionReceiver != null) {
            try { unregisterReceiver(pipActionReceiver); } catch (Exception ignored) {}
            pipActionReceiver = null;
        }

        controlsHandler.removeCallbacksAndMessages(null);
        if(orientationListener!=null)orientationListener.disable();
        releasePlayer();
        if (activeInstance == this) activeInstance = null;
        super.onDestroy();
    }
}
