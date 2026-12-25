package com.powermusic.ui.theme;

import android.app.Activity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.media3.common.Player;
import com.powermusic.R;
import com.powermusic.audio.AudioFxEngine;
import com.powermusic.model.Track;
import com.powermusic.ui.views.AcousticWaveChamberView;
import com.powermusic.ui.views.StudioLights;
import com.powermusic.ui.views.StudioRingKnobView;
import com.powermusic.util.TimeFormatter;
import java.util.Locale;

/**
 * Controller helper for 12 • Binaural Acoustic Chamber (UiStyleMode.ACOUSTIC_WAVE).
 *
 * Strictly real-audio reactive:
 *  - AcousticWaveChamberView receives real FFT bars[], true L/R channel levels,
 *    energy, and bassEnergy, and settles calmly when paused or silent.
 *  - Telemetry badges show real BS.1770 short-term LUFS (when PCM-measured, not
 *    estimated), sample rate, L/R levels, dominant Hz/note, live BPM/key, and
 *    stereo phase correlation — displaying "--" whenever unavailable or paused.
 *  - Knobs/pills drive live AudioFxEngine parameters using unified v6.2.25 ranges:
 *    LOUDNESS 0..100 %, CLARITY 0..+12 dB boost-only shelf, BASS & WIDTH 0..200 %.
 */
final class AcousticWaveStageHelper {

    private final Activity activity;
    private final AudioFxEngine fx;
    private final PlayerUiStyleController.ActionsCallback cb;

    View stage;

    private TextView titleView;
    private TextView artistView;
    private TextView readoutLufs;
    private TextView readoutSr;
    private TextView readoutLr;
    private TextView readoutFreqBpm;
    private TextView readoutPhase;

    private AcousticWaveChamberView waveChamber;

    private StudioRingKnobView knobBass;
    private StudioRingKnobView knobWidth;
    private StudioRingKnobView knobClarity;
    private StudioRingKnobView knobLoud;

    private TextView valBass;
    private TextView valWidth;
    private TextView valClarity;
    private TextView valLoud;

    private TextView btnEq;
    private TextView btnTube;
    private TextView btnMono;
    private TextView btnDemask;

    private SeekBar seekBar;
    private TextView elapsedView;
    private TextView totalView;

    private ImageButton btnShuffle;
    private ImageButton btnPrev;
    private ImageButton btnPlay;
    private ImageButton btnNext;
    private ImageButton btnRepeat;
    private ImageButton btnMore;

    private boolean isPlaying = false;

    // Telemetry formatting caches (avoid per-frame String.format/setText churn)
    private int lastLufsKey = Integer.MIN_VALUE;
    private int lastSrKey = Integer.MIN_VALUE;
    private int lastLrKey = Integer.MIN_VALUE;
    private int lastPhaseKey = Integer.MIN_VALUE;
    private long lastFreqBpmKey = Long.MIN_VALUE;

    AcousticWaveStageHelper(Activity activity, AudioFxEngine fx, PlayerUiStyleController.ActionsCallback cb) {
        this.activity = activity;
        this.fx = fx;
        this.cb = cb;
    }

    void bind() {
        stage = activity.findViewById(R.id.stage_acoustic_wave);
        if (stage == null) return;

        titleView = activity.findViewById(R.id.ac_track_title);
        if (titleView != null) titleView.setSelected(true);
        artistView = activity.findViewById(R.id.ac_track_artist);
        readoutLufs = activity.findViewById(R.id.ac_readout_lufs);
        readoutSr = activity.findViewById(R.id.ac_readout_sr);
        readoutLr = activity.findViewById(R.id.ac_readout_lr);
        readoutFreqBpm = activity.findViewById(R.id.ac_readout_freq_bpm);
        readoutPhase = activity.findViewById(R.id.ac_readout_phase);

        waveChamber = activity.findViewById(R.id.ac_wave_chamber);

        knobBass = activity.findViewById(R.id.ac_knob_bass);
        knobWidth = activity.findViewById(R.id.ac_knob_width);
        knobClarity = activity.findViewById(R.id.ac_knob_clarity);
        knobLoud = activity.findViewById(R.id.ac_knob_loud);

        valBass = activity.findViewById(R.id.ac_val_bass);
        valWidth = activity.findViewById(R.id.ac_val_width);
        valClarity = activity.findViewById(R.id.ac_val_clarity);
        valLoud = activity.findViewById(R.id.ac_val_loud);

        btnEq = activity.findViewById(R.id.ac_btn_eq);
        btnTube = activity.findViewById(R.id.ac_btn_tube);
        btnMono = activity.findViewById(R.id.ac_btn_mono);
        btnDemask = activity.findViewById(R.id.ac_btn_demask);

        seekBar = activity.findViewById(R.id.ac_seek_bar);
        elapsedView = activity.findViewById(R.id.ac_elapsed_time);
        totalView = activity.findViewById(R.id.ac_total_time);

        btnShuffle = activity.findViewById(R.id.ac_btn_shuffle);
        btnPrev = activity.findViewById(R.id.ac_btn_prev);
        btnPlay = activity.findViewById(R.id.ac_btn_play_pause);
        btnNext = activity.findViewById(R.id.ac_btn_next);
        btnRepeat = activity.findViewById(R.id.ac_btn_repeat);
        btnMore = activity.findViewById(R.id.ac_btn_more);

        if (knobBass != null) {
            knobBass.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF38BDF8, 0xFF818CF8, 0x887DD3FC, 0.0f);
            knobBass.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * 200f);
                fx.setBassBoostPercent(pct);
                if (valBass != null) valBass.setText(pct + "%");
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (knobWidth != null) {
            knobWidth.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF818CF8, 0xFFA855F7, 0x88D8B4FE, 0.5f);
            knobWidth.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * 200f);
                fx.setStereoWidthPercent(pct);
                if (valWidth != null) valWidth.setText(pct + "%");
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (knobClarity != null) {
            knobClarity.configure(
                    StudioRingKnobView.STYLE_ALA_GLOW,
                    0xFFC084FC,
                    0xFFEC4899,
                    0x88F9A8D4,
                    AudioFxEngine.TREBLE_CLARITY_DEFAULT_DB / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
            knobClarity.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                float db = n * AudioFxEngine.TREBLE_CLARITY_MAX_DB;
                fx.setTrebleClarityDb(db);
                if (valClarity != null) valClarity.setText(String.format(Locale.US, "%+.1f dB", db));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (knobLoud != null) {
            knobLoud.configure(
                    StudioRingKnobView.STYLE_ALA_GLOW,
                    0xFF38BDF8,
                    0xFFEC4899,
                    0x88BAE6FD,
                    AudioFxEngine.LOUDNESS_DEFAULT_PERCENT / (float) AudioFxEngine.LOUDNESS_MAX_PERCENT);
            knobLoud.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * AudioFxEngine.LOUDNESS_MAX_PERCENT);
                fx.setLoudnessPercent(pct);
                if (valLoud != null) valLoud.setText(pct + "%");
                cb.onFxStateChangedFromCustomStage();
            });
        }

        if (btnEq != null) btnEq.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setEqEnabled(!fx.isEqEnabled());
            syncAll();
            cb.onFxStateChangedFromCustomStage();
        });
        if (btnTube != null) btnTube.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setTubeEnabled(!fx.isTubeEnabled());
            syncAll();
            cb.onFxStateChangedFromCustomStage();
        });
        if (btnMono != null) btnMono.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setBassMonoMakerEnabled(!fx.isBassMonoMakerEnabled());
            syncAll();
            cb.onFxStateChangedFromCustomStage();
        });
        if (btnDemask != null) btnDemask.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setAntiMaskingEnabled(!fx.isAntiMaskingEnabled());
            syncAll();
            cb.onFxStateChangedFromCustomStage();
        });

        if (btnShuffle != null) btnShuffle.setOnClickListener(v -> cb.onShuffleClicked());
        if (btnPrev != null) btnPrev.setOnClickListener(v -> cb.onPrevClicked());
        if (btnPlay != null) btnPlay.setOnClickListener(v -> cb.onPlayPauseClicked());
        if (btnNext != null) btnNext.setOnClickListener(v -> cb.onNextClicked());
        if (btnRepeat != null) btnRepeat.setOnClickListener(v -> cb.onRepeatClicked());
        if (btnMore != null) btnMore.setOnClickListener(v -> cb.onMoreOptionsClicked());

        if (seekBar != null) {
            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (fromUser && elapsedView != null) {
                        elapsedView.setText(TimeFormatter.formatDuration(progress));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                    cb.onUserSeekingChanged(true);
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                    cb.onUserSeekingChanged(false);
                    cb.onSeekTo(bar.getProgress());
                }
            });
        }

        syncAll();
        clearIdleTelemetry();
    }

    void updateVisibility(UiStyleMode mode) {
        if (stage != null) {
            stage.setVisibility(mode == UiStyleMode.ACOUSTIC_WAVE ? View.VISIBLE : View.GONE);
        }
    }

    void syncAll() {
        if (fx == null || stage == null) return;

        int bassPct = fx.getBassBoostPercent();
        int widthPct = fx.getStereoWidthPercent();
        float clarityDb = fx.getTrebleClarityDb();
        int loudPct = fx.getLoudnessPercent();

        if (knobBass != null && !knobBass.isDragging()) {
            knobBass.setValue(bassPct / 200f);
        }
        if (valBass != null) valBass.setText(bassPct + "%");
        if (knobBass != null) knobBass.setLampActive(fx.isEqEnabled());

        if (knobWidth != null && !knobWidth.isDragging()) {
            knobWidth.setValue(widthPct / 200f);
        }
        if (valWidth != null) valWidth.setText(widthPct + "%");
        if (knobWidth != null) knobWidth.setLampActive(widthPct != 100);

        if (knobClarity != null && !knobClarity.isDragging()) {
            knobClarity.setValue(clarityDb / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
        }
        if (valClarity != null) valClarity.setText(String.format(Locale.US, "%+.1f dB", clarityDb));
        if (knobClarity != null) knobClarity.setLampActive(fx.isEqEnabled());

        if (knobLoud != null && !knobLoud.isDragging()) {
            knobLoud.setValue(loudPct / (float) AudioFxEngine.LOUDNESS_MAX_PERCENT);
        }
        if (valLoud != null) valLoud.setText(loudPct + "%");
        if (knobLoud != null) knobLoud.setLampActive(loudPct > 0);

        if (btnEq != null) {
            boolean on = fx.isEqEnabled();
            btnEq.setText(on ? "EQ ON" : "EQ OFF");
            StudioLights.applyLitButton(btnEq, on, 0xFF38BDF8, 10f, 0xFF041421);
        }
        if (btnTube != null) {
            boolean on = fx.isTubeEnabled();
            btnTube.setText(on ? "TUBE ON" : "TUBE");
            StudioLights.applyLitButton(btnTube, on, 0xFFEC4899, 10f, 0xFF2B061B);
        }
        if (btnMono != null) {
            boolean on = fx.isBassMonoMakerEnabled();
            btnMono.setText("MONO BASS");
            StudioLights.applyLitButton(btnMono, on, 0xFFA855F7, 10f, 0xFF1D0730);
        }
        if (btnDemask != null) {
            boolean on = fx.isAntiMaskingEnabled();
            btnDemask.setText("DE-MASK");
            StudioLights.applyLitButton(btnDemask, on, 0xFF7DD3FC, 10f, 0xFF061B2A);
        }

        if (readoutSr != null) {
            int sr = fx.getLatestSampleRateHz();
            if (sr != lastSrKey) {
                lastSrKey = sr;
                readoutSr.setText(sr > 0
                        ? String.format(Locale.US, "%.1fkHz", sr / 1000f)
                        : "-- kHz");
            }
        }
    }

    void bindTrack(@Nullable Track track) {
        if (track == null) return;
        if (titleView != null) titleView.setText(track.getTitle());
        if (artistView != null) artistView.setText(track.getArtist());
        if (track.getDurationMs() > 0) {
            int max = (int) track.getDurationMs();
            if (seekBar != null) seekBar.setMax(max);
            if (totalView != null) totalView.setText(TimeFormatter.formatDuration(track.getDurationMs()));
        }
    }

    void updatePlaying(boolean playing) {
        this.isPlaying = playing;
        if (btnPlay != null) {
            btnPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        }
        if (waveChamber != null) {
            waveChamber.setPlaying(playing);
        }
        if (!playing) {
            clearIdleTelemetry();
        }
    }

    void updateProgress(UiStyleMode mode, int pos, int max, boolean updateMax,
                        @Nullable String posStr, @Nullable String durStr) {
        if (mode != UiStyleMode.ACOUSTIC_WAVE) return;
        if (seekBar != null) {
            if (updateMax && max > 0) seekBar.setMax(max);
            if (!seekBar.isPressed()) seekBar.setProgress(pos);
        }
        if (elapsedView != null && posStr != null) elapsedView.setText(posStr);
        if (totalView != null && durStr != null) totalView.setText(durStr);
    }

    void updateShuffleAndRepeat(boolean shuffleOn, int repeatMode) {
        if (btnShuffle != null) {
            btnShuffle.setColorFilter(shuffleOn ? 0xFF38BDF8 : 0xFF94A3B8);
        }
        if (btnRepeat != null) {
            int repIcon = repeatMode == Player.REPEAT_MODE_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat;
            boolean repOn = repeatMode != Player.REPEAT_MODE_OFF;
            btnRepeat.setImageResource(repIcon);
            btnRepeat.setColorFilter(repOn
                    ? (repeatMode == Player.REPEAT_MODE_ONE ? 0xFFEC4899 : 0xFFA855F7)
                    : 0xFF94A3B8);
        }
    }

    void updateSpectrum(UiStyleMode mode, @Nullable float[] bars, float energy, float bassEnergy) {
        if (mode != UiStyleMode.ACOUSTIC_WAVE) return;
        if (waveChamber != null) {
            waveChamber.updateSpectrum(bars, energy, bassEnergy);
        }
    }

    void updateStereoTelemetry(UiStyleMode mode, float leftLevel, float rightLevel,
                               float energy, float bassEnergy, boolean signalActive) {
        if (mode != UiStyleMode.ACOUSTIC_WAVE) return;
        boolean live = isPlaying && signalActive;

        if (waveChamber != null) {
            waveChamber.updateStereoLevels(leftLevel, rightLevel, energy, bassEnergy, live);
        }
        if (fx == null) return;

        if (!live) {
            clearIdleTelemetry();
            return;
        }

        if (readoutLufs != null) {
            float lufs = fx.getLatestLufsShortTerm();
            boolean lufsKnown = !fx.isLatestMetricsEstimated() && Float.isFinite(lufs) && lufs > -89f;
            int lufsKey = lufsKnown ? Math.round(lufs * 10f) : Integer.MAX_VALUE;
            if (lufsKey != lastLufsKey) {
                lastLufsKey = lufsKey;
                readoutLufs.setText(lufsKnown
                        ? String.format(Locale.US, "%.1f LUFS", lufsKey / 10f)
                        : "--.- LUFS");
            }
        }

        if (readoutSr != null) {
            int sr = fx.getLatestSampleRateHz();
            if (sr != lastSrKey) {
                lastSrKey = sr;
                readoutSr.setText(sr > 0
                        ? String.format(Locale.US, "%.1fkHz", sr / 1000f)
                        : "-- kHz");
            }
        }

        if (readoutLr != null) {
            int lPct = Float.isFinite(leftLevel) ? Math.max(0, Math.min(100, Math.round(leftLevel * 100f))) : -1;
            int rPct = Float.isFinite(rightLevel) ? Math.max(0, Math.min(100, Math.round(rightLevel * 100f))) : -1;
            int lrKey = (lPct << 8) | (rPct & 0xFF);
            if (lrKey != lastLrKey) {
                lastLrKey = lrKey;
                readoutLr.setText(String.format(Locale.US, "L %02d%%  R %02d%%",
                        Math.max(0, lPct), Math.max(0, rPct)));
            }
        }

        if (readoutPhase != null) {
            float phi = fx.getLatestPhaseCorrelation();
            boolean phiKnown = Float.isFinite(phi) && phi >= -1.01f && phi <= 1.01f;
            int phiKey = phiKnown ? Math.round(phi * 100f) : Integer.MAX_VALUE;
            if (phiKey != lastPhaseKey) {
                lastPhaseKey = phiKey;
                readoutPhase.setText(phiKnown
                        ? String.format(Locale.US, "Φ %+.2f", phiKey / 100f)
                        : "Φ --");
            }
        }

        if (readoutFreqBpm != null) {
            float hz = fx.getLatestDominantFreqHz();
            float bpm = fx.getLatestLiveBpm();
            String note = fx.getLatestDominantNote();
            String key = fx.getLatestKeyLabel();
            int hzInt = (Float.isFinite(hz) && hz >= 20f && hz <= 20000f) ? Math.round(hz) : 0;
            int bpmInt = (Float.isFinite(bpm) && bpm >= 40f && bpm <= 240f) ? Math.round(bpm) : 0;
            long comboKey = (((long) hzInt) << 20) ^ (((long) bpmInt) << 8)
                    ^ ((note != null ? note.hashCode() : 0) & 0xFFL)
                    ^ ((key != null ? key.hashCode() : 0) & 0xFFL);
            if (comboKey != lastFreqBpmKey) {
                lastFreqBpmKey = comboKey;
                String leftPart;
                if (hzInt > 0) {
                    leftPart = (note != null && !note.isEmpty() && !"--".equals(note))
                            ? hzInt + " Hz " + note
                            : hzInt + " Hz";
                } else {
                    leftPart = "-- Hz";
                }
                String rightPart;
                if (bpmInt > 0) {
                    rightPart = (key != null && !key.isEmpty() && !"--".equals(key))
                            ? bpmInt + " BPM " + key
                            : bpmInt + " BPM";
                } else {
                    rightPart = "-- BPM";
                }
                readoutFreqBpm.setText(leftPart + "  •  " + rightPart);
            }
        }
    }

    private void clearIdleTelemetry() {
        lastLufsKey = Integer.MIN_VALUE;
        lastLrKey = Integer.MIN_VALUE;
        lastPhaseKey = Integer.MIN_VALUE;
        lastFreqBpmKey = Long.MIN_VALUE;
        if (readoutLufs != null) readoutLufs.setText("--.- LUFS");
        if (readoutLr != null) readoutLr.setText("L --%  R --%");
        if (readoutFreqBpm != null) readoutFreqBpm.setText("-- Hz  •  -- BPM");
        if (readoutPhase != null) readoutPhase.setText("Φ --");
    }
}
