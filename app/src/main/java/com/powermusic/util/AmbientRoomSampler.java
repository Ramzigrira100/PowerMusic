package com.powermusic.util;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import java.util.concurrent.ExecutorService;

/**
 * Samples ~700ms of room noise via microphone (only when RECORD_AUDIO permission is already granted)
 * and computes a recommended Ambient Noise Clarity boost (0..100%) for 2.7kHz speech/vocal intelligibility.
 */
public final class AmbientRoomSampler {
    public interface SampleCallback {
        void onSampled(double roomDbFs, int recommendedClarityPercent);
        void onPermissionRequired();
        void onError();
    }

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
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        executor.execute(() -> {
            AudioRecord recorder = null;
            try {
                int minBuf = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE_HZ,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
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
                if (readTotal <= 0L) {
                    mainHandler.post(callback::onError);
                    return;
                }
                double rms = Math.sqrt(sumSq / readTotal);
                double dbFs = 20.0 * Math.log10(Math.max(1e-4, rms));
                int recommended = computeRecommendedClarityPercent(dbFs);
                mainHandler.post(() -> callback.onSampled(dbFs, recommended));
            } catch (Throwable ignored) {
                mainHandler.post(callback::onError);
            } finally {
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
