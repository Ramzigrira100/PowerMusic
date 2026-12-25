package com.powermusic.util;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Samples ~700ms of room noise via microphone (only when RECORD_AUDIO permission is already granted)
 * and computes a recommended Ambient Noise Clarity boost (0..100%) for 2.7kHz speech/vocal intelligibility.
 */
public final class AmbientRoomSampler {
    public interface SampleCallback {
        void onSampled(double roomDbFs, int recommendedClarityPercent);
        void onPermissionRequired();
        void onError();
        /** Music is playing: sampling now would measure the music, not the room. */
        default void onMusicActive() {
            onError();
        }
    }

    /** One measurement at a time; extra taps must not queue stale samples. */
    private static final AtomicBoolean SAMPLING = new AtomicBoolean(false);
    /** Minimum usable capture (~250 ms); less is reported as an error. */
    private static final int MIN_CAPTURE_SAMPLES = 4_000;

    private static final int SAMPLE_RATE_HZ = 16_000;
    private static final int CAPTURE_SAMPLES = 11_200; // ~700ms @ 16kHz

    private AmbientRoomSampler() {}

    public static void sampleRoomClarityAsync(
            @NonNull Context context,
            @NonNull ExecutorService executor,
            @NonNull SampleCallback callback) {
        if (!PermissionHelper.hasRecordAudioPermission(context)) {
            new Handler(Looper.getMainLooper()).post(callback::onPermissionRequired);
            return;
        }
        // Never measure while music is playing (this app or another): the
        // microphone would mostly hear the music, and the resulting
        // "room" recommendation would be fiction.
        AudioManager audioManager =
                (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null && audioManager.isMusicActive()) {
            new Handler(Looper.getMainLooper()).post(callback::onMusicActive);
            return;
        }
        if (!SAMPLING.compareAndSet(false, true)) {
            new Handler(Looper.getMainLooper()).post(callback::onError);
            return;
        }
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        try {
        executor.execute(() -> {
            AudioRecord recorder = null;
            try {
                int minBuf = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE_HZ,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                if (minBuf <= 0) {
                    mainHandler.post(callback::onError);
                    return;
                }
                int bufBytes = Math.max(4096, minBuf * 2);
                recorder = createAudioRecord(bufBytes);
                if (recorder == null || recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    mainHandler.post(callback::onError);
                    return;
                }
                recorder.startRecording();
                short[] buf = new short[1024];
                long readTotal = 0L;
                double sumSq = 0.0;
                while (readTotal < CAPTURE_SAMPLES) {
                    int n = recorder.read(buf, 0, buf.length);
                    if (n <= 0) break;
                    for (int i = 0; i < n; i++) {
                        double norm = buf[i] / 32768.0;
                        sumSq += norm * norm;
                    }
                    readTotal += n;
                }
                if (readTotal < MIN_CAPTURE_SAMPLES) {
                    // Too little audio for an honest room estimate.
                    mainHandler.post(callback::onError);
                    return;
                }
                double rms = Math.sqrt(sumSq / readTotal);
                // Floor at one 16-bit LSB (-90.3 dBFS), the real
                // quantisation limit, not an invented -80 dBFS.
                double dbFs = 20.0 * Math.log10(Math.max(1.0 / 32768.0, rms));
                int recommended = computeRecommendedClarityPercent(dbFs);
                mainHandler.post(() -> callback.onSampled(dbFs, recommended));
            } catch (Throwable ignored) {
                mainHandler.post(callback::onError);
            } finally {
                SAMPLING.set(false);
                if (recorder != null) {
                    try {
                        if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                            recorder.stop();
                        }
                    } catch (Throwable ignored) {}
                    try {
                        recorder.release();
                    } catch (Throwable ignored) {}
                }
            }
        });
        } catch (Throwable e) {
            SAMPLING.set(false);
            mainHandler.post(callback::onError);
        }
    }

    @SuppressLint("MissingPermission")
    private static AudioRecord createAudioRecord(int bufferBytes) {
        return new AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
        );
    }

    /**
     * Pure testable mapping from room loudness (dBFS) to recommended 2.7kHz vocal clarity %.
     */
    public static int computeRecommendedClarityPercent(double dbFs) {
        // Quiet studio/bedroom <= -48 dBFS -> 15%
        // Moderate ambient >= -30 dBFS -> ~60%
        // Loud bus/street >= -14 dBFS -> 100%
        double norm = (dbFs - (-52.0)) / 36.0;
        double clamped = Math.max(0.0, Math.min(1.0, norm));
        int pct = (int) Math.round(10.0 + clamped * 90.0);
        return Math.max(0, Math.min(100, pct));
    }
}
