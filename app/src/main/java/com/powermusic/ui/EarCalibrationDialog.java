package com.powermusic.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.R;
import com.powermusic.audio.AudioFxEngine;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Interactive 3-frequency Ear-Balance Acoustic Calibration wizard (500Hz / 2kHz / 6kHz):
 * Alternates soft L then R pure stereo sine waves via AudioTrack so users calibrate earphone/ear asymmetry.
 */
public final class EarCalibrationDialog {
    public interface CalibrationListener {
        void onCalibrationApplied(int newBalancePercent, String summary);
    }

    private static final int[] FREQ_STEPS_HZ = {500, 2000, 6000};
    private static final int SAMPLE_RATE = 44100;

    private EarCalibrationDialog() {}

    /**
     * Pure testable calibration solver: votes[i] in {-1 (Left louder), 0 (Equal), +1 (Right louder)}.
     * Returns recommended balancePercent (-60..+60) and optional treble clarity delta dB.
     */
    @NonNull
    public static int computeCalibrationBalance(@NonNull int[] votes) {
        if (votes.length == 0) return 0;
        int sum = 0;
        for (int v : votes) {
            sum += Math.max(-1, Math.min(1, v));
        }
        // If Left ear hears louder (v < 0), shift balance right (+); if Right hears louder (v > 0), shift left (-)
        int balance = Math.round((-sum / (float) votes.length) * 32f);
        return Math.max(-60, Math.min(60, balance));
    }

    public static void show(
            @NonNull Context context,
            @NonNull AudioFxEngine fxEngine,
            @NonNull ExecutorService audioExecutor,
            @Nullable CalibrationListener listener) {
        final BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.NeonBottomSheetTheme);
        final float dp = context.getResources().getDisplayMetrics().density;
        final int[] votes = new int[FREQ_STEPS_HZ.length];
        final int[] stepIndex = {0};
        // Written on the main thread (dismiss), read on the audio thread:
        // AtomicBoolean gives the visibility a plain boolean[] lacks.
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicBoolean tonePlaying = new AtomicBoolean(false);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_cosmic_canvas);
        int pad = Math.round(20 * dp);
        root.setPadding(pad, Math.round(16 * dp), pad, Math.round(24 * dp));

        TextView title = new TextView(context);
        title.setText(R.string.ear_cal_title);
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(18f);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        root.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText(R.string.ear_cal_subtitle);
        subtitle.setTextColor(0xFF94A3B8);
        subtitle.setTextSize(12.5f);
        subtitle.setPadding(0, Math.round(6 * dp), 0, Math.round(14 * dp));
        root.addView(subtitle);

        TextView stepBadge = new TextView(context);
        stepBadge.setBackgroundResource(R.drawable.bg_neon_sub_card);
        stepBadge.setTextColor(0xFF22D3EE);
        stepBadge.setTextSize(14f);
        stepBadge.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        stepBadge.setGravity(Gravity.CENTER);
        stepBadge.setPadding(pad, Math.round(16 * dp), pad, Math.round(16 * dp));
        root.addView(stepBadge);

        MaterialButton btnPlayTone = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        playLp.topMargin = Math.round(12 * dp);
        btnPlayTone.setLayoutParams(playLp);
        btnPlayTone.setText(R.string.ear_cal_play_tone);
        btnPlayTone.setTextColor(0xFF22D3EE);
        btnPlayTone.setStrokeColorResource(R.color.neon_cyan);
        root.addView(btnPlayTone);

        LinearLayout voteRow = new LinearLayout(context);
        voteRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Math.round(12 * dp);
        voteRow.setLayoutParams(rowLp);

        MaterialButton btnLeftLouder = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        MaterialButton btnEqual = new MaterialButton(context);
        MaterialButton btnRightLouder = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp.setMarginEnd(Math.round(6 * dp));
        btnLeftLouder.setLayoutParams(btnLp);
        btnLeftLouder.setText(R.string.ear_cal_left_louder);
        btnLeftLouder.setTextSize(11.5f);
        btnLeftLouder.setTextColor(0xFFF8FAFC);

        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        midLp.setMarginEnd(Math.round(6 * dp));
        btnEqual.setLayoutParams(midLp);
        btnEqual.setText(R.string.ear_cal_equal);
        btnEqual.setTextSize(11.5f);
        btnEqual.setBackgroundColor(Color.parseColor("#A855F7"));

        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRightLouder.setLayoutParams(rightLp);
        btnRightLouder.setText(R.string.ear_cal_right_louder);
        btnRightLouder.setTextSize(11.5f);
        btnRightLouder.setTextColor(0xFFF8FAFC);

        voteRow.addView(btnLeftLouder);
        voteRow.addView(btnEqual);
        voteRow.addView(btnRightLouder);
        root.addView(voteRow);

        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final Runnable refreshStep = () -> {
            int idx = stepIndex[0];
            int freq = FREQ_STEPS_HZ[idx];
            stepBadge.setText(String.format(
                    Locale.US,
                    context.getString(R.string.ear_cal_step_fmt),
                    idx + 1,
                    FREQ_STEPS_HZ.length,
                    freq));
        };
        refreshStep.run();

        // One tone pair at a time: play + vote controls stay disabled
        // while a tone is sounding, so rapid taps cannot queue/stack
        // overlapping tones on the shared audio executor.
        Runnable playPair = () -> {
            if (!tonePlaying.compareAndSet(false, true)) return;
            final int freq = FREQ_STEPS_HZ[stepIndex[0]];
            btnPlayTone.setEnabled(false);
            btnLeftLouder.setEnabled(false);
            btnEqual.setEnabled(false);
            btnRightLouder.setEnabled(false);
            try {
                audioExecutor.execute(() -> {
                    playStereoTonePair(freq, cancelled);
                    tonePlaying.set(false);
                    mainHandler.post(() -> {
                        if (!cancelled.get()) {
                            btnPlayTone.setEnabled(true);
                            btnLeftLouder.setEnabled(true);
                            btnEqual.setEnabled(true);
                            btnRightLouder.setEnabled(true);
                        }
                    });
                });
            } catch (Throwable rejected) {
                tonePlaying.set(false);
                if (!cancelled.get()) {
                    btnPlayTone.setEnabled(true);
                    btnLeftLouder.setEnabled(true);
                    btnEqual.setEnabled(true);
                    btnRightLouder.setEnabled(true);
                }
            }
        };

        btnPlayTone.setOnClickListener(v -> playPair.run());

        android.view.View.OnClickListener voteHandler = v -> {
            if (tonePlaying.get()) return;
            int vote = 0;
            if (v == btnLeftLouder) vote = -1;
            else if (v == btnRightLouder) vote = 1;
            votes[stepIndex[0]] = vote;
            if (stepIndex[0] + 1 < FREQ_STEPS_HZ.length) {
                stepIndex[0]++;
                refreshStep.run();
                playPair.run();
            } else {
                int newBalance = computeCalibrationBalance(votes);
                fxEngine.setBalancePercent(newBalance);
                String summary = String.format(Locale.US, context.getString(R.string.ear_cal_done_fmt), newBalance);
                if (listener != null) {
                    listener.onCalibrationApplied(newBalance, summary);
                }
                dialog.dismiss();
            }
        };

        btnLeftLouder.setOnClickListener(voteHandler);
        btnEqual.setOnClickListener(voteHandler);
        btnRightLouder.setOnClickListener(voteHandler);

        dialog.setOnDismissListener(d -> cancelled.set(true));
        dialog.setContentView(root);
        dialog.show();
    }

    private static void playStereoTonePair(int freqHz, AtomicBoolean cancelled) {
        AudioTrack track = null;
        try {
            int halfSecSamples = SAMPLE_RATE / 2;
            int pauseSamples = SAMPLE_RATE / 6;
            int totalFrames = halfSecSamples * 2 + pauseSamples;
            short[] pcm = new short[totalFrames * 2];

            for (int i = 0; i < halfSecSamples; i++) {
                double env = Math.sin((double) i / halfSecSamples * Math.PI);
                short sample = (short) Math.round(Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE) * 0.22 * env * 32767.0);
                pcm[i * 2] = sample; // Left channel
                pcm[i * 2 + 1] = 0;
            }
            int rightStart = halfSecSamples + pauseSamples;
            for (int i = 0; i < halfSecSamples; i++) {
                double env = Math.sin((double) i / halfSecSamples * Math.PI);
                short sample = (short) Math.round(Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE) * 0.22 * env * 32767.0);
                int idx = (rightStart + i) * 2;
                pcm[idx] = 0;
                pcm[idx + 1] = sample; // Right channel
            }

            int bufBytes = pcm.length * 2;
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
            track.write(pcm, 0, pcm.length);
            if (!cancelled.get()) {
                track.play();
                long waitUntil = System.currentTimeMillis() + 1220L;
                while (!cancelled.get() && System.currentTimeMillis() < waitUntil) {
                    Thread.sleep(60L);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (track != null) {
                try { track.stop(); } catch (Throwable ignored) {}
                try { track.release(); } catch (Throwable ignored) {}
            }
        }
    }
}
