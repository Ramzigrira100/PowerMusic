package com.powermusic.audio;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionResult;
import com.powermusic.MainActivity;
import com.powermusic.util.DeviceResourceOptimizer;
import com.powermusic.widget.NeonWaveWidgetProvider;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

public class NeonAudioService extends MediaSessionService {
    public static final String ACTION_WIDGET_PLAY_PAUSE = "com.powermusic.action.WIDGET_PLAY_PAUSE";
    public static final String ACTION_WIDGET_NEXT = "com.powermusic.action.WIDGET_NEXT";
    public static final String ACTION_WIDGET_PREV = "com.powermusic.action.WIDGET_PREV";
    public static final String CMD_SYNC_AUDIO_PREFS = "com.powermusic.cmd.SYNC_AUDIO_PREFS";
    public static final String CMD_TOGGLE_PLAY_PAUSE = "com.powermusic.cmd.TOGGLE_PLAY_PAUSE";
    public static final String CMD_PAUSE_PLAYBACK = "com.powermusic.cmd.PAUSE_PLAYBACK";
    public static final String CMD_RESUME_PLAYBACK = "com.powermusic.cmd.RESUME_PLAYBACK";
    public static final String EXTRA_SPEED = "speed";
    public static final String EXTRA_PITCH = "pitch";
    public static final String EXTRA_IMMEDIATE = "immediate";

    private static final long VINYL_BRAKE_DURATION_MS = 140L;
    private static final long BRAKE_TICK_MS = 16L;

    private static volatile NeonAudioService activeInstance;

    private ExoPlayer player;
    private MediaSession mediaSession;
    private DeviceResourceOptimizer resourceOptimizer;
    private final Handler fadeHandler = new Handler(Looper.getMainLooper());
    private float fadeProgress = 1.0f;
    private float fadeStepPerTick = 0.08f;
    private boolean brakingToPause = false;
    private long brakeStartMs = 0L;
    private float brakeStartVol = 1.0f;
    private float targetSpeed = 1.0f;
    private float targetPitch = 1.0f;
    private boolean pendingTransitionFade = false;
    private Boolean lastOffloadEnabled = null;
    private int consecutivePlaybackErrors = 0;
    private final DeviceResourceOptimizer.OptimizerListener optimizerListener =
            tier -> applyMediaOptimizationParams();

    public static boolean handleWidgetActionIfActive(@Nullable String action) {
        NeonAudioService service = activeInstance;
        if (service == null || service.player == null || action == null) {
            return false;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            // ExoPlayer must only be touched on its application (main) thread.
            service.fadeHandler.post(() -> service.dispatchWidgetAction(action));
            return service.player.getMediaItemCount() > 0;
        }
        return service.dispatchWidgetAction(action);
    }

    private boolean dispatchWidgetAction(@NonNull String action) {
        if (player == null || player.getMediaItemCount() == 0) {
            return false;
        }
        if (ACTION_WIDGET_PLAY_PAUSE.equals(action)) {
            togglePlayPauseInService(targetSpeed, targetPitch);
            return true;
        } else if (ACTION_WIDGET_NEXT.equals(action)) {
            cancelVinylBrake();
            if (player.hasNextMediaItem()) {
                if (player.getPlaybackState() == Player.STATE_IDLE) {
                    player.prepare();
                }
                player.seekToNextMediaItem();
                player.play();
            }
            return true;
        } else if (ACTION_WIDGET_PREV.equals(action)) {
            cancelVinylBrake();
            if (player.getCurrentPosition() > 3500L) {
                player.seekTo(0);
            } else if (player.hasPreviousMediaItem()) {
                if (player.getPlaybackState() == Player.STATE_IDLE) {
                    player.prepare();
                }
                player.seekToPreviousMediaItem();
                player.play();
            }
            return true;
        }
        return false;
    }

    private final Runnable vinylBrakeRunnable = new Runnable() {
        @Override
        public void run() {
            if (player == null || !brakingToPause) return;
            long elapsed = SystemClock.uptimeMillis() - brakeStartMs;
            if (elapsed >= VINYL_BRAKE_DURATION_MS) {
                brakingToPause = false;
                fadeProgress = 0.0f;
                player.setVolume(0.0f);
                player.pause();
                return;
            }
            float t = Math.max(0f, Math.min(1f, elapsed / (float) VINYL_BRAKE_DURATION_MS));
            float inv = 1.0f - t;
            float vol = Math.max(0.0f, brakeStartVol * inv * inv);
            fadeProgress = vol;
            player.setVolume(vol);
            fadeHandler.postDelayed(this, BRAKE_TICK_MS);
        }
    };

    private final Runnable fadeRunnable = new Runnable() {
        @Override
        public void run() {
            if (player == null || brakingToPause || !player.getPlayWhenReady()) return;
            fadeProgress = Math.min(1.0f, fadeProgress + fadeStepPerTick);
            player.setVolume(fadeProgress);
            if (fadeProgress < 1.0f) {
                fadeHandler.postDelayed(this, 16L);
            }
        }
    };

    public static float computeBeatSyncedFadeFraction(long remainingMs, int crossfadeSeconds, float liveBpm, boolean beatSynced) {
        if (crossfadeSeconds <= 0 || remainingMs <= 0L) return 1.0f;
        float bpm = Math.max(60f, Math.min(190f, liveBpm > 0f ? liveBpm : 120f));
        long cfMs = crossfadeSeconds * 1000L;
        if (beatSynced) {
            long beatMs = Math.round(60000.0 / bpm);
            long targetBeats = Math.max(2L, Math.round(cfMs / (double) Math.max(250L, beatMs)));
            cfMs = Math.max(1200L, Math.min(12000L, targetBeats * beatMs));
        }
        if (remainingMs >= cfMs) return 1.0f;
        return Math.max(0.05f, Math.min(1.0f, (float) remainingMs / (float) cfMs));
    }

    private final Runnable crossfadeMonitorRunnable = new Runnable() {
        @Override
        public void run() {
            if (player == null || !player.isPlaying() || brakingToPause) return;
            AudioFxEngine fx = AudioFxEngine.getInstance();
            int cfSec = fx.getCrossfadeSeconds();
            if (cfSec <= 0) {
                fx.setCrossfadeSweepLevel(0f);
                return;
            }
            long dur = player.getDuration();
            long pos = player.getCurrentPosition();
            long cfMs = cfSec * 1000L;
            if (dur > cfMs + 1500L && pos >= 0L && (player.hasNextMediaItem() || player.getRepeatMode() == Player.REPEAT_MODE_ALL)) {
                long remaining = dur - pos;
                boolean beatSync = fx.isBeatSyncedCrossfadeEnabled();
                float vol = computeBeatSyncedFadeFraction(remaining, cfSec, fx.getLatestLiveBpm(), beatSync);
                if (vol < 0.99f) {
                    fadeHandler.removeCallbacks(fadeRunnable);
                    player.setVolume(vol);
                    fx.setCrossfadeSweepLevel(beatSync ? Math.min(0.85f, (1.0f - vol) * 0.85f) : 0f);
                } else if (fadeProgress >= 1.0f && player.getVolume() < 0.99f) {
                    player.setVolume(1.0f);
                    fx.setCrossfadeSweepLevel(0f);
                } else {
                    fx.setCrossfadeSweepLevel(0f);
                }
            } else {
                fx.setCrossfadeSweepLevel(0f);
            }
            fadeHandler.postDelayed(this, 120L);
        }
    };

    private static float clampParam(float v, float min, float max) {
        return !Float.isFinite(v) ? 1.0f : Math.max(min, Math.min(max, v));
    }

    private void cancelVinylBrake() {
        fadeHandler.removeCallbacks(vinylBrakeRunnable);
        brakingToPause = false;
    }

    private void applySpeedPitchIfChanged(float speed, float pitch) {
        targetSpeed = clampParam(speed, 0.5f, 2.0f);
        targetPitch = clampParam(pitch, 0.5f, 2.0f);
        if (player == null) return;
        PlaybackParameters current = player.getPlaybackParameters();
        if (Math.abs(current.speed - targetSpeed) > 0.005f
                || Math.abs(current.pitch - targetPitch) > 0.005f) {
            player.setPlaybackParameters(new PlaybackParameters(targetSpeed, targetPitch));
        }
    }

    private void togglePlayPauseInService(float speed, float pitch) {
        if (player == null || player.getMediaItemCount() == 0) return;
        targetSpeed = clampParam(speed, 0.5f, 2.0f);
        targetPitch = clampParam(pitch, 0.5f, 2.0f);

        if (brakingToPause) {
            // User tapped Resume while power-down fade was finishing: cancel brake and resume cleanly
            resumePlaybackInService(targetSpeed, targetPitch);
            return;
        }

        int state = player.getPlaybackState();
        if (player.getPlayWhenReady() && state != Player.STATE_ENDED && state != Player.STATE_IDLE) {
            pausePlaybackInService(false);
        } else {
            resumePlaybackInService(targetSpeed, targetPitch);
        }
    }

    private void pausePlaybackInService(boolean immediate) {
        if (player == null) return;
        fadeHandler.removeCallbacks(fadeRunnable);
        fadeHandler.removeCallbacks(crossfadeMonitorRunnable);

        if (immediate || !AudioFxEngine.getInstance().isVinylBrakeEnabled() || !player.isPlaying()) {
            cancelVinylBrake();
            player.pause();
            if (!AudioFxEngine.getInstance().isSmoothFadeEnabled()) {
                fadeProgress = 1.0f;
                player.setVolume(1.0f);
            }
            return;
        }

        cancelVinylBrake();
        brakingToPause = true;
        brakeStartMs = SystemClock.uptimeMillis();
        brakeStartVol = Math.max(0.20f, Math.min(1.0f, player.getVolume()));
        fadeHandler.postDelayed(vinylBrakeRunnable, BRAKE_TICK_MS);
    }

    private void resumePlaybackInService(float speed, float pitch) {
        if (player == null || player.getMediaItemCount() == 0) return;
        boolean wasBraking = brakingToPause;
        cancelVinylBrake();
        applySpeedPitchIfChanged(speed, pitch);

        int state = player.getPlaybackState();
        if (state == Player.STATE_IDLE) {
            player.prepare();
        } else if (state == Player.STATE_ENDED) {
            player.seekTo(0);
        }

        if (!player.getPlayWhenReady()) {
            player.play();
        }

        if (wasBraking || player.getVolume() < 0.99f || !AudioFxEngine.getInstance().isSmoothFadeEnabled()) {
            if (AudioFxEngine.getInstance().isSmoothFadeEnabled()) {
                startSmoothFadeIn(false);
            } else {
                fadeHandler.removeCallbacks(fadeRunnable);
                fadeProgress = 1.0f;
                player.setVolume(1.0f);
            }
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    @Override
    public void onCreate() {
        super.onCreate();
        activeInstance = this;
        AudioFxEngine fx = AudioFxEngine.getInstance();
        fx.init(this);
        fx.getProAudioAnalyzer(this);
        fx.getDspAudioProcessor().setBluetoothOutputMode(
                AudioFxEngine.DEVICE_BLUETOOTH.equals(fx.getLiveHardwareOutputKey()));
        resourceOptimizer = DeviceResourceOptimizer.getInstance(this);
        resourceOptimizer.addListener(optimizerListener);

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();

        int[] bufCfg = resourceOptimizer.getExoBufferConfig();
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(bufCfg[0], bufCfg[1], bufCfg[2], bufCfg[3])
                .setTargetBufferBytes(bufCfg[4])
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();

        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this) {
            @Nullable
            @Override
            protected AudioSink buildAudioSink(
                    @NonNull Context context,
                    boolean enableFloatOutput,
                    boolean enableAudioTrackPlaybackParams) {
                AudioFxEngine engine = AudioFxEngine.getInstance();
                boolean isBt = AudioFxEngine.DEVICE_BLUETOOTH.equals(engine.getLiveHardwareOutputKey())
                        || AudioFxEngine.DEVICE_BLUETOOTH.equals(engine.getActiveOutputDeviceKey());
                boolean useFloatOutput = enableFloatOutput
                        && resourceOptimizer.getEffectiveTier() == DeviceResourceOptimizer.EffectiveTier.HIGH
                        && !isBt;
                DefaultAudioTrackBufferSizeProvider bufferSizeProvider =
                        new DefaultAudioTrackBufferSizeProvider.Builder()
                                .setMinPcmBufferDurationUs(160_000)
                                .setMaxPcmBufferDurationUs(450_000)
                                .setPcmBufferMultiplicationFactor(3)
                                .build();
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(useFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioTrackBufferSizeProvider(bufferSizeProvider)
                        .setAudioProcessors(new AudioProcessor[]{
                                engine.getDspAudioProcessor(),
                                engine.getAudioTapProcessor().getAudioProcessor()
                        })
                        .build();
            }
        };
        renderersFactory.setEnableDecoderFallback(true);

        DefaultExtractorsFactory extractorsFactory = new DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)
                .setConstantBitrateSeekingAlwaysEnabled(true);

        player = new ExoPlayer.Builder(this, renderersFactory)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(this, extractorsFactory))
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .setLoadControl(loadControl)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build();
        player.setSkipSilenceEnabled(fx.isSkipSilenceEnabled());
        if (player.getAudioSessionId() > 0) {
            fx.attachToAudioSession(this, player.getAudioSessionId());
        }
        applyMediaOptimizationParams();

        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onAudioUnderrun(
                    @NonNull EventTime eventTime,
                    int bufferSize,
                    long bufferSizeMs,
                    long elapsedSinceLastFeedMs) {
                AudioFxEngine.getInstance().getProAudioAnalyzer(NeonAudioService.this).onAudioUnderrun();
            }

            @Override
            public void onAudioInputFormatChanged(
                    @NonNull EventTime eventTime,
                    @NonNull Format format,
                    @Nullable DecoderReuseEvaluation decoderReuseEvaluation) {
                AudioFxEngine.getInstance().getProAudioAnalyzer(NeonAudioService.this).onExoInputFormatChanged(format);
            }
        });

        player.addListener(new Player.Listener() {
            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                if (audioSessionId > 0) {
                    AudioFxEngine.getInstance().attachToAudioSession(NeonAudioService.this, audioSessionId);
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying && player != null) {
                    int sessionId = player.getAudioSessionId();
                    AudioFxEngine fxEngine = AudioFxEngine.getInstance();
                    if (sessionId > 0 && sessionId != fxEngine.getCurrentSessionId()) {
                        fxEngine.attachToAudioSession(NeonAudioService.this, sessionId);
                    }
                    if (!brakingToPause) {
                        if (fxEngine.isSmoothFadeEnabled()) {
                            boolean isTransition = pendingTransitionFade;
                            pendingTransitionFade = false;
                            startSmoothFadeIn(isTransition);
                        } else {
                            pendingTransitionFade = false;
                            fadeHandler.removeCallbacks(fadeRunnable);
                            fadeProgress = 1.0f;
                            player.setVolume(1.0f);
                        }
                    }
                    fadeHandler.removeCallbacks(crossfadeMonitorRunnable);
                    if (fxEngine.getCrossfadeSeconds() > 0) {
                        fadeHandler.postDelayed(crossfadeMonitorRunnable, 180L);
                    }
                } else {
                    fadeHandler.removeCallbacks(fadeRunnable);
                    fadeHandler.removeCallbacks(crossfadeMonitorRunnable);
                }
                AudioFxEngine.getInstance().onPlaybackStateChanged(isPlaying);
                pushWidgetUpdate();
            }

            @Override
            public void onPositionDiscontinuity(
                    @NonNull Player.PositionInfo oldPosition,
                    @NonNull Player.PositionInfo newPosition,
                    int reason) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK
                        || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                        || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    AudioFxEngine.getInstance().onPlaybackSeekOrReset();
                }
            }

            @Override
            public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
                consecutivePlaybackErrors = 0;
                cancelVinylBrake();
                AudioFxEngine fxEngine = AudioFxEngine.getInstance();
                fxEngine.setCrossfadeSweepLevel(0f);
                fxEngine.onPlaybackSeekOrReset();
                String trackId = mediaItem != null ? mediaItem.mediaId : null;
                String trackTitle = (mediaItem != null
                        && mediaItem.mediaMetadata != null
                        && mediaItem.mediaMetadata.title != null)
                        ? mediaItem.mediaMetadata.title.toString()
                        : null;
                long durMs = (player != null && player.getDuration() > 0L) ? player.getDuration() : 0L;
                fxEngine.getProAudioAnalyzer(NeonAudioService.this).onTrackChanged(trackId, trackTitle, durMs);
                // LUFS normalization estimate is per-track: reset on transition
                // (seek does not reset it; see NeonDspAudioProcessor).
                fxEngine.onTrackChangedForDsp();
                pendingTransitionFade = true;
                if ((fxEngine.isSmoothFadeEnabled() || fxEngine.getCrossfadeSeconds() > 0)
                        && player != null && player.isPlaying()) {
                    pendingTransitionFade = false;
                    startSmoothFadeIn(true);
                }
                pushWidgetUpdate();
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                cancelVinylBrake();
                fadeHandler.removeCallbacks(fadeRunnable);
                fadeHandler.removeCallbacks(crossfadeMonitorRunnable);
                if (player != null) {
                    fadeProgress = 1.0f;
                    player.setVolume(1.0f);
                    // One corrupt file must not kill the whole queue: skip ahead,
                    // but cap consecutive skips so an all-broken queue cannot loop.
                    consecutivePlaybackErrors++;
                    if (consecutivePlaybackErrors <= 3 && player.hasNextMediaItem()) {
                        player.seekToNextMediaItem();
                        player.prepare();
                        player.play();
                        pushWidgetUpdate();
                        return;
                    }
                }
                AudioFxEngine.getInstance().onPlaybackStateChanged(false);
                pushWidgetUpdate();
            }
        });

        Intent launchIntent = new Intent(this, MainActivity.class);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent sessionActivityPendingIntent = PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        mediaSession = new MediaSession.Builder(this, player)
                .setSessionActivity(sessionActivityPendingIntent)
                .setCallback(new MediaSession.Callback() {
                    @NonNull
                    @Override
                    public MediaSession.ConnectionResult onConnect(
                            @NonNull MediaSession session,
                            @NonNull MediaSession.ControllerInfo controller) {
                        boolean isOwnController = getPackageName().equals(controller.getPackageName());
                        SessionCommands sessionCommands = isOwnController
                                ? MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                        .buildUpon()
                                        .add(new SessionCommand(CMD_SYNC_AUDIO_PREFS, Bundle.EMPTY))
                                        .add(new SessionCommand(CMD_TOGGLE_PLAY_PAUSE, Bundle.EMPTY))
                                        .add(new SessionCommand(CMD_PAUSE_PLAYBACK, Bundle.EMPTY))
                                        .add(new SessionCommand(CMD_RESUME_PLAYBACK, Bundle.EMPTY))
                                        .build()
                                : MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS;
                        MediaSession.ConnectionResult.AcceptedResultBuilder builder =
                                new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                                        .setAvailableSessionCommands(sessionCommands);
                        if (!isOwnController && !controller.isTrusted()) {
                            // 6.2.20: other apps may only play/pause/seek the
                            // current queue; never inject media items/URIs.
                            builder.setAvailablePlayerCommands(
                                    new androidx.media3.common.Player.Commands.Builder()
                                            .addAll(
                                                    androidx.media3.common.Player.COMMAND_PLAY_PAUSE,
                                                    androidx.media3.common.Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                                                    androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT,
                                                    androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS,
                                                    androidx.media3.common.Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                                                    androidx.media3.common.Player.COMMAND_GET_TIMELINE,
                                                    androidx.media3.common.Player.COMMAND_GET_METADATA)
                                            .build());
                        }
                        return builder.build();
                    }

                    @NonNull
                    @Override
                    public ListenableFuture<SessionResult> onCustomCommand(
                            @NonNull MediaSession session,
                            @NonNull MediaSession.ControllerInfo controller,
                            @NonNull SessionCommand customCommand,
                            @NonNull Bundle args) {
                        if (!getPackageName().equals(controller.getPackageName())) {
                            return Futures.immediateFuture(
                                    new SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED));
                        }
                        String action = customCommand.customAction;
                        if (CMD_SYNC_AUDIO_PREFS.equals(action) && player != null) {
                            player.setSkipSilenceEnabled(AudioFxEngine.getInstance().isSkipSilenceEnabled());
                            applyMediaOptimizationParams();
                            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
                        } else if (CMD_TOGGLE_PLAY_PAUSE.equals(action) && player != null) {
                            float sp = args.getFloat(EXTRA_SPEED, targetSpeed);
                            float pt = args.getFloat(EXTRA_PITCH, targetPitch);
                            togglePlayPauseInService(sp, pt);
                            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
                        } else if (CMD_PAUSE_PLAYBACK.equals(action) && player != null) {
                            boolean imm = args.getBoolean(EXTRA_IMMEDIATE, false);
                            pausePlaybackInService(imm);
                            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
                        } else if (CMD_RESUME_PLAYBACK.equals(action) && player != null) {
                            float sp = args.getFloat(EXTRA_SPEED, targetSpeed);
                            float pt = args.getFloat(EXTRA_PITCH, targetPitch);
                            resumePlaybackInService(sp, pt);
                            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
                        }
                        return MediaSession.Callback.super.onCustomCommand(session, controller, customCommand, args);
                    }
                })
                .build();
    }

    private void applyMediaOptimizationParams() {
        if (player == null || resourceOptimizer == null) return;
        AudioFxEngine fx = AudioFxEngine.getInstance();
        // Offload bypasses the entire PCM chain, so it may engage only in
        // master-bypass passthrough with no tap/Pro-Analysis listener and no
        // crossfade: fx.isDspActive() is true whenever DSP is engaged
        // (the safety limiter is always on then), so offload can never
        // silently skip any DSP stage or the limiter.
        boolean useOffload = !fx.isSpectrumTapNeeded()
                && !fx.isProAnalysisNeeded()
                && fx.getCrossfadeSeconds() == 0
                && resourceOptimizer.shouldUseAudioOffload(fx.isDspActive());
        if (lastOffloadEnabled == null || lastOffloadEnabled.booleanValue() != useOffload) {
            lastOffloadEnabled = useOffload;
            TrackSelectionParameters.AudioOffloadPreferences offloadPrefs =
                    new TrackSelectionParameters.AudioOffloadPreferences.Builder()
                            .setAudioOffloadMode(useOffload
                                    ? TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                                    : TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                            .setIsGaplessSupportRequired(true)
                            .build();
            player.setTrackSelectionParameters(
                    player.getTrackSelectionParameters()
                            .buildUpon()
                            .setAudioOffloadPreferences(offloadPrefs)
                            .build()
            );
        }
        fx.updateAdaptiveVisualizerRate(this);
        fadeHandler.removeCallbacks(crossfadeMonitorRunnable);
        if (player.isPlaying() && fx.getCrossfadeSeconds() > 0) {
            fadeHandler.postDelayed(crossfadeMonitorRunnable, 180L);
        } else if (!brakingToPause && fadeProgress >= 1.0f && player.getVolume() < 0.99f) {
            player.setVolume(1.0f);
        }
    }

    private void startSmoothFadeIn(boolean trackTransition) {
        if (player == null || brakingToPause) return;
        fadeHandler.removeCallbacks(fadeRunnable);
        float curVol = player.getVolume();
        if (trackTransition) {
            fadeProgress = 0.12f;
            int cfSec = AudioFxEngine.getInstance().getCrossfadeSeconds();
            fadeStepPerTick = cfSec > 0 ? Math.max(0.02f, 0.18f / cfSec) : 0.065f;
        } else {
            // Continuous anti-click swell on unpause from current volume (or 0.18f if paused at 0) without jarring 1.0 -> 0.15 drop
            float baseVol = (curVol > 0.05f && curVol < 0.95f) ? curVol : 0.18f;
            fadeProgress = Math.max(0.18f, Math.min(0.92f, baseVol));
            fadeStepPerTick = 0.11f;
        }
        player.setVolume(fadeProgress);
        fadeHandler.postDelayed(fadeRunnable, 16L);
    }

    private void pushWidgetUpdate() {
        if (player == null) return;
        MediaItem current = player.getCurrentMediaItem();
        String title = null;
        String artist = null;
        if (current != null && current.mediaMetadata != null) {
            MediaMetadata meta = current.mediaMetadata;
            if (meta.title != null) title = meta.title.toString();
            if (meta.artist != null) artist = meta.artist.toString();
        }
        NeonWaveWidgetProvider.updateAllWidgets(this, title, artist, player.isPlaying());
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        // Deliberately no custom-action handling here: this service is exported for
        // MediaSession/Android Auto, so startService intents are not trusted input.
        return super.onStartCommand(intent, flags, startId);
    }

    @Nullable
    @Override
    public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        if (player != null && (!player.getPlayWhenReady() || player.getMediaItemCount() == 0)) {
            stopSelf();
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (resourceOptimizer != null && resourceOptimizer.isSevereMemoryTrimLevel(level)) {
            if (player != null && !player.isPlaying()) {
                fadeHandler.removeCallbacks(fadeRunnable);
            }
            AudioFxEngine.getInstance().setVisualizerActive(false);
        }
    }

    @Override
    public void onDestroy() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        try {
            NeonWaveWidgetProvider.updateAllWidgets(this, null, null, false);
        } catch (Throwable ignored) {
            // Widget host may be unavailable during teardown.
        }
        if (resourceOptimizer != null) {
            resourceOptimizer.removeListener(optimizerListener);
        }
        fadeHandler.removeCallbacksAndMessages(null);
        AudioFxEngine.getInstance().onPlaybackStateChanged(false);
        AudioFxEngine.getInstance().setSpectrumFrameListener(this, null);
        AudioFxEngine.getInstance().setVisualizerListener(this, null);
        AudioFxEngine.getInstance().shutdown();
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
