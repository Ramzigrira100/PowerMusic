package com.powermusic.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Built-in PCM signal generator for verifying Left/Right earphone channels
 * and Sub-Bass (65Hz -> 36Hz) response directly without external test files.
 *
 * <p>Every test runs under transient audio focus: other playback (including
 * this app's own player) is paused/ducked by the system for the duration,
 * a focus loss stops the test, and focus is abandoned when the test ends,
 * is stopped, or is superseded. If focus is denied the test does not play
 * over whatever else is sounding.
 */
public final class BuiltInAudioTester {
    public enum TestSignal {
        LEFT_CHANNEL,
        RIGHT_CHANNEL,
        SUB_BASS_PUNCH
    }

    public interface TestCompletionListener {
        void onTestFinished();
    }

    private static final int SAMPLE_RATE = 44100;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);
    /** Generation token: a superseded test must not stop or complete the newer one. */
    private final AtomicInteger generation = new AtomicInteger(0);
    private volatile AudioTrack activeTrack;
    private final AudioManager audioManager;
    /** AudioFocusRequest on API 26+; typed as Object so this class still
     *  loads on API 24-25 where that type does not exist. */
    private volatile Object focusRequest;
    private volatile TestCompletionListener currentListener;

    private final AudioManager.OnAudioFocusChangeListener focusChangeListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            // Someone else took the output: stop and report completion so
            // the UI does not sit on "Playing..." forever.
            TestCompletionListener listener = currentListener;
            stop();
            if (listener != null) listener.onTestFinished();
        }
    };

    public BuiltInAudioTester(Context context) {
        this.audioManager = context != null
                ? (AudioManager) context.getApplicationContext()
                        .getSystemService(Context.AUDIO_SERVICE)
                : null;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** @return true when focus was granted (or no AudioManager exists). */
    private boolean requestAudioFocus() {
        if (audioManager == null) return true;
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest request = new AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .setOnAudioFocusChangeListener(focusChangeListener,
                            new Handler(Looper.getMainLooper()))
                    .setWillPauseWhenDucked(true)
                    .build();
            focusRequest = request;
            return audioManager.requestAudioFocus(request)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
        //noinspection deprecation
        return audioManager.requestAudioFocus(focusChangeListener,
                AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Object request = focusRequest;
                if (request instanceof AudioFocusRequest) {
                    audioManager.abandonAudioFocusRequest((AudioFocusRequest) request);
                }
            } else {
                //noinspection deprecation
                audioManager.abandonAudioFocus(focusChangeListener);
            }
        } catch (Throwable ignored) {
        } finally {
            focusRequest = null;
        }
    }

    /**
     * Call from the UI thread (focus callbacks are delivered there).
     *
     * @return false when audio focus was denied and nothing was played;
     *         onDone is NOT invoked in that case, the caller reports it.
     */
    public boolean playTest(TestSignal signal, TestCompletionListener onDone) {
        stop();
        final int gen = generation.incrementAndGet();
        currentListener = onDone;
        // Request focus before generating/playing anything: if another
        // app or a call owns the output, the test must not play over it.
        if (!requestAudioFocus()) {
            currentListener = null;
            return false;
        }
        running.set(true);
        try {
            executor.execute(() -> runTest(signal, onDone, gen));
            return true;
        } catch (RejectedExecutionException e) {
            running.set(false);
            currentListener = null;
            abandonAudioFocus();
            return false;
        }
    }

    private void runTest(TestSignal signal, TestCompletionListener onDone, int gen) {
        {
            AudioTrack track = null;
            try {
                float durationSec = signal == TestSignal.SUB_BASS_PUNCH ? 2.2f : 1.1f;
                int totalFrames = Math.round(SAMPLE_RATE * durationSec);
                short[] pcm = new short[totalFrames * 2];

                for (int i = 0; i < totalFrames; i++) {
                    double t = (double) i / SAMPLE_RATE;
                    double env = 1.0;
                    if (t < 0.03) env = t / 0.03;
                    else if (t > durationSec - 0.08) env = Math.max(0.0, (durationSec - t) / 0.08);

                    double l = 0.0;
                    double r = 0.0;
                    if (signal == TestSignal.LEFT_CHANNEL) {
                        double tone = Math.sin(2.0 * Math.PI * 440.0 * t)
                                + 0.35 * Math.sin(2.0 * Math.PI * 880.0 * t);
                        double pulse = 0.55 + 0.45 * Math.sin(2.0 * Math.PI * 4.0 * t);
                        l = tone * pulse * 0.48;
                    } else if (signal == TestSignal.RIGHT_CHANNEL) {
                        double tone = Math.sin(2.0 * Math.PI * 587.33 * t)
                                + 0.35 * Math.sin(2.0 * Math.PI * 1174.66 * t);
                        double pulse = 0.55 + 0.45 * Math.sin(2.0 * Math.PI * 4.0 * t);
                        r = tone * pulse * 0.48;
                    } else {
                        // Repeating punchy sub-bass kick + 60Hz -> 36Hz sweep
                        double beatTime = t % 0.55;
                        double freq = 68.0 - 30.0 * Math.min(1.0, beatTime / 0.25);
                        double kickEnv = Math.exp(-beatTime * 6.5);
                        double sub = Math.sin(2.0 * Math.PI * freq * beatTime) * kickEnv
                                + 0.28 * Math.sin(2.0 * Math.PI * 55.0 * t);
                        l = sub * 0.72;
                        r = sub * 0.72;
                    }

                    pcm[i * 2] = (short) Math.max(-32767, Math.min(32767, Math.round(l * env * 32767.0)));
                    pcm[i * 2 + 1] = (short) Math.max(-32767, Math.min(32767, Math.round(r * env * 32767.0)));
                }

                int minBufBytes = AudioTrack.getMinBufferSize(
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT);
                if (minBufBytes <= 0) return;
                int bufBytes = Math.max(pcm.length * 2, minBufBytes);

                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .build())
                        .setBufferSizeInBytes(bufBytes)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();

                if (track.getState() != AudioTrack.STATE_INITIALIZED) return;
                activeTrack = track;
                int written = track.write(pcm, 0, pcm.length);
                if (written < pcm.length) return;
                if (running.get() && generation.get() == gen) {
                    track.play();
                    long endWait = System.currentTimeMillis() + Math.round(durationSec * 1000f) + 80L;
                    while (running.get() && generation.get() == gen
                            && System.currentTimeMillis() < endWait) {
                        Thread.sleep(40L);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (track != null) {
                    try {
                        track.stop();
                    } catch (Throwable ignored) {}
                    try {
                        track.release();
                    } catch (Throwable ignored) {}
                }
                if (activeTrack == track) {
                    activeTrack = null;
                }
                if (generation.get() == gen) {
                    running.set(false);
                    currentListener = null;
                    abandonAudioFocus();
                    if (onDone != null) {
                        onDone.onTestFinished();
                    }
                }
            }
        }
    }

    public void stop() {
        generation.incrementAndGet();
        running.set(false);
        currentListener = null;
        abandonAudioFocus();
        AudioTrack t = activeTrack;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.stop();
            } catch (Throwable ignored) {}
        }
    }

    public void shutdown() {
        stop();
        executor.shutdownNow();
    }
}
