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
import com.powermusic.ui.views.AlaArcVuMeterView;
import com.powermusic.ui.views.AlaLedColumnMeterView;
import com.powermusic.ui.views.AlaTransferHarmonicsView;
import com.powermusic.ui.views.AmberCurveGraphView;
import com.powermusic.ui.views.DatamindEnvelopeWaveView;
import com.powermusic.ui.views.DatamindParticleRingView;
import com.powermusic.ui.views.PulsarStereoCirclesView;
import com.powermusic.ui.views.StanicConcentricRingView;
import com.powermusic.ui.views.StanicWaveformBarView;
import com.powermusic.ui.views.StudioLights;
import com.powermusic.ui.views.StudioRingKnobView;
import com.powermusic.ui.views.VerticalHardwareFaderView;
import com.powermusic.util.TimeFormatter;
import java.util.Locale;

/**
 * Dedicated controller helper for the 4 studio hardware skins:
 * - 02 Pulsar Vocal Studio (PULSAR_STUDIO)
 * - 03 ALA-101 Hybridization (ALA101_CONSOLE)
 * - 07 Datamind Granular (DATAMIND_GRANULAR)
 * - 08 STANIC//BEAST Sampler (STANIC_BEAST)
 *
 * Knobs/faders/buttons drive real AudioFxEngine / NeonDspAudioProcessor
 * controls. Meters show measured telemetry; the ALA Transfer/Harmonics
 * panel is a labelled EST model (see AlaTransferHarmonicsView), not a
 * measurement.
 *
 * Unified ranges (single source of truth in AudioFxEngine):
 *  - Loudness: 0..100 % everywhere; knob norm = percent/100, double-tap
 *    resets to the engine default (10 % -> norm 0.10).
 *  - Treble Clarity / Focus (ALA HIGH, Datamind TREBLE, Pulsar FOCUS):
 *    0..+12 dB boost-only shelf; knob norm = dB/12, double-tap resets to
 *    the engine default (+2.5 dB). No -6..+6 mapping (bottom half was dead).
 */
final class FourNewStagesHelper {

    private final Activity activity;
    private final AudioFxEngine fx;
    private final PlayerUiStyleController.ActionsCallback cb;

    // Roots
    View pulsarStage;
    View alaStage;
    View datamindStage;
    View stanicStage;

    // Pulsar views
    private TextView pulsarTitle, pulsarArtist, pulsarBtnEq, pulsarBtnTube, pulsarBtnAntiMask, pulsarBtnMonoBass;
    private TextView pulsarValSens, pulsarValDrive, pulsarValComp, pulsarValVol, pulsarValBass, pulsarValFocus, pulsarValWidth;
    private TextView pulsarReadLufs, pulsarReadGr, pulsarElapsed, pulsarTotal;
    private StudioRingKnobView pKnobSens, pKnobDrive, pKnobComp, pKnobCeil, pKnobBass, pKnobFocus, pKnobWidth;
    private AmberCurveGraphView pulsarCurve;
    private PulsarStereoCirclesView pulsarStereo;
    private SeekBar pulsarSeek;
    private ImageButton pulsarShuffle, pulsarPrev, pulsarPlay, pulsarNext, pulsarRepeat, pulsarMore;

    // ALA-101 views
    private TextView alaTitle, alaBtnBypass, alaBtnAutoGain, alaBtnLufs, alaBtnTube, alaBtnEqLoud, alaElapsed, alaTotal;
    private AlaArcVuMeterView alaVuIn, alaVuOut;
    private AlaLedColumnMeterView alaLedCols;
    private AmberCurveGraphView alaEqResp;
    private AlaTransferHarmonicsView alaTransfer;
    private StudioRingKnobView aKnobTube, aKnobLow, aKnobHigh, aKnobCeil, aKnobWidth, aKnobLoud;
    private SeekBar alaSeek;
    private ImageButton alaShuffle, alaPrev, alaPlay, alaNext, alaRepeat, alaMore;

    // Datamind views
    private TextView dmTitle, dmCpuBadge, dmBtnTube, dmElapsed, dmTotal;
    private DatamindParticleRingView dmRing;
    private StudioRingKnobView dmKnobBass, dmKnobLoud, dmKnobTreble, dmKnobWidth, dmKnobDrive;
    private DatamindEnvelopeWaveView dmEnvBass, dmEnvRms, dmEnvGr;
    private SeekBar dmSeek;
    private ImageButton dmShuffle, dmPrev, dmPlay, dmNext, dmRepeat, dmMore;

    // STANIC//BEAST views
    private TextView stanicTitle, stanicSrBadge, stanicBtnEq, stanicBtnTube, stanicBtnMask, stanicBtnAuto, stanicElapsed, stanicTotal;
    private StanicConcentricRingView stanicRing;
    private StanicWaveformBarView stanicWave;
    private final VerticalHardwareFaderView[] stanicFaders = new VerticalHardwareFaderView[8];
    private final TextView[] stanicDbs = new TextView[8];
    private static final int[] STANIC_BAND_MAP = {0, 1, 2, 3, 4, 5, 7, 9}; // map 8 channels to 10-band EQ
    private static final int[] STANIC_COLORS = {
            0xFF38BDF8, 0xFF60A5FA, 0xFFA855F7, 0xFFC084FC,
            0xFFE879F9, 0xFFEAB308, 0xFF2EE6D6, 0xFF4ADE80
    };
    private SeekBar stanicSeek;
    private ImageButton stanicShuffle, stanicPrev, stanicPlay, stanicNext, stanicRepeat, stanicMore;

    private boolean isPlaying = false;
    // Telemetry text cache keys (avoid per-frame String.format/setText).
    private int lastPulsarLufsKey = Integer.MIN_VALUE;
    private int lastPulsarGrKey = Integer.MIN_VALUE;
    private int lastDmCpuKey = Integer.MIN_VALUE;
    private long lastDmCaptionKey = Long.MIN_VALUE;
    private int lastStanicSrKey = Integer.MIN_VALUE;
    private float lastProgressFrac = 0f;

    FourNewStagesHelper(Activity activity, AudioFxEngine fx, PlayerUiStyleController.ActionsCallback cb) {
        this.activity = activity;
        this.fx = fx;
        this.cb = cb;
    }

    void bind() {
        bindPulsar();
        bindAla101();
        bindDatamind();
        bindStanic();
        syncAll();
    }

    private void bindPulsar() {
        pulsarStage = activity.findViewById(R.id.pulsar_studio_stage);
        if (pulsarStage == null) return;
        pulsarTitle = activity.findViewById(R.id.pulsar_track_title);
        pulsarArtist = activity.findViewById(R.id.pulsar_track_artist);
        pulsarBtnEq = activity.findViewById(R.id.pulsar_btn_eq_bypass);
        pulsarBtnTube = activity.findViewById(R.id.pulsar_btn_tube);
        pulsarBtnAntiMask = activity.findViewById(R.id.pulsar_btn_antimask);
        pulsarBtnMonoBass = activity.findViewById(R.id.pulsar_btn_mono_bass);
        pulsarValSens = activity.findViewById(R.id.pulsar_val_sensitivity);
        pulsarValDrive = activity.findViewById(R.id.pulsar_val_drive);
        pulsarValComp = activity.findViewById(R.id.pulsar_val_compress);
        pulsarValVol = activity.findViewById(R.id.pulsar_val_volume);
        pulsarValBass = activity.findViewById(R.id.pulsar_val_bass);
        pulsarValFocus = activity.findViewById(R.id.pulsar_val_focus);
        pulsarValWidth = activity.findViewById(R.id.pulsar_val_width);
        pulsarReadLufs = activity.findViewById(R.id.pulsar_readout_lufs);
        pulsarReadGr = activity.findViewById(R.id.pulsar_readout_gr);
        pulsarElapsed = activity.findViewById(R.id.pulsar_elapsed_time);
        pulsarTotal = activity.findViewById(R.id.pulsar_total_time);
        pulsarCurve = activity.findViewById(R.id.pulsar_curve_graph);
        if (pulsarCurve != null) {
            pulsarCurve.setAccentPalette(0xFFDC9A1F, 0xFFFFE082, 0xFF5E3A08, 0x77F5C451);
        }
        pulsarStereo = activity.findViewById(R.id.pulsar_stereo_rings);
        pulsarSeek = activity.findViewById(R.id.pulsar_seek_bar);
        pulsarShuffle = activity.findViewById(R.id.pulsar_btn_shuffle);
        pulsarPrev = activity.findViewById(R.id.pulsar_btn_prev);
        pulsarPlay = activity.findViewById(R.id.pulsar_btn_play_pause);
        pulsarNext = activity.findViewById(R.id.pulsar_btn_next);
        pulsarRepeat = activity.findViewById(R.id.pulsar_btn_repeat);
        pulsarMore = activity.findViewById(R.id.pulsar_btn_more);

        pKnobSens = activity.findViewById(R.id.pulsar_knob_sensitivity);
        pKnobDrive = activity.findViewById(R.id.pulsar_knob_drive);
        pKnobComp = activity.findViewById(R.id.pulsar_knob_compress);
        pKnobCeil = activity.findViewById(R.id.pulsar_knob_volume);
        pKnobBass = activity.findViewById(R.id.pulsar_knob_eq_amount);
        pKnobFocus = activity.findViewById(R.id.pulsar_knob_focus);
        pKnobWidth = activity.findViewById(R.id.pulsar_knob_fx_amount);

        if (pKnobSens != null) {
            pKnobSens.configure(StudioRingKnobView.STYLE_PULSAR_BLACK, 0xFFF5C451, 0xFFF5C451, 0xCC1A1510,
                    AudioFxEngine.LOUDNESS_DEFAULT_PERCENT / 100f);
            pKnobSens.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * AudioFxEngine.LOUDNESS_MAX_PERCENT);
                fx.setLoudnessPercent(pct);
                if (pulsarValSens != null) pulsarValSens.setText(pct + "%");
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (pKnobDrive != null) {
            pKnobDrive.configure(StudioRingKnobView.STYLE_PULSAR_BLACK, 0xFFF5C451, 0xFFDC9A1F, 0xCC1A1510, 0.2f);
            pKnobDrive.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * 100f);
                fx.setTubeDrivePercent(pct);
                if (pulsarValDrive != null) pulsarValDrive.setText("DRIVE " + pct + "%");
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (pKnobComp != null) {
            pKnobComp.configure(StudioRingKnobView.STYLE_PULSAR_BLACK, 0xFFF5C451, 0xFF1A1510, 0xDD1A1510, 0.2f);
            pKnobComp.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                float ratio = 1.0f + n * 7.0f;
                fx.setCompressorParams(ratio, fx.getCompressorThresholdDb());
                if (pulsarValComp != null) pulsarValComp.setText(String.format(Locale.US, "%.1f:1", ratio));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (pKnobCeil != null) {
            pKnobCeil.configure(StudioRingKnobView.STYLE_PULSAR_BLACK, 0xFFF5C451, 0xFFF5C451, 0xCC1A1510, 0.9f);
            pKnobCeil.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                float db = -12f + n * 12f;
                fx.setLimiterCeilingDb(db);
                if (pulsarValVol != null) pulsarValVol.setText(String.format(Locale.US, "%.1f dB", db));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (pKnobBass != null) {
            pKnobBass.configure(StudioRingKnobView.STYLE_PULSAR_SILVER, 0xFFF5C451, 0xFFFFD166, 0xBBF5C451, 0.5f);
            pKnobBass.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * 200f);
                fx.setBassBoostPercent(pct);
                if (pulsarValBass != null) pulsarValBass.setText(pct + "%");
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (pKnobFocus != null) {
            pKnobFocus.configure(StudioRingKnobView.STYLE_PULSAR_SILVER, 0xFFF5C451, 0xFFFFD166, 0xBBF5C451,
                    AudioFxEngine.TREBLE_CLARITY_DEFAULT_DB / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
            pKnobFocus.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                float db = n * AudioFxEngine.TREBLE_CLARITY_MAX_DB;
                fx.setTrebleClarityDb(db);
                if (pulsarValFocus != null) pulsarValFocus.setText(String.format(Locale.US, "%+.1f dB", db));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (pKnobWidth != null) {
            pKnobWidth.configure(StudioRingKnobView.STYLE_PULSAR_SILVER, 0xFFF5C451, 0xFFFFD166, 0xBBF5C451, 0.5f);
            pKnobWidth.setOnKnobChangeListener((n, fromUser) -> {
                if (!fromUser || fx == null) return;
                int pct = Math.round(n * 200f);
                fx.setStereoWidthPercent(pct);
                if (pulsarValWidth != null) pulsarValWidth.setText(pct + "%");
                if (pulsarStereo != null) pulsarStereo.updateStereo(pct, fx.getLatestPhaseCorrelation());
                cb.onFxStateChangedFromCustomStage();
            });
        }

        if (pulsarBtnEq != null) pulsarBtnEq.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setEqEnabled(!fx.isEqEnabled());
            syncPulsar();
            cb.onFxStateChangedFromCustomStage();
        });
        if (pulsarBtnTube != null) pulsarBtnTube.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setTubeEnabled(!fx.isTubeEnabled());
            syncPulsar();
            cb.onFxStateChangedFromCustomStage();
        });
        if (pulsarBtnAntiMask != null) pulsarBtnAntiMask.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setAntiMaskingEnabled(!fx.isAntiMaskingEnabled());
            syncPulsar();
            cb.onFxStateChangedFromCustomStage();
        });
        if (pulsarBtnMonoBass != null) pulsarBtnMonoBass.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setBassMonoMakerEnabled(!fx.isBassMonoMakerEnabled());
            syncPulsar();
            cb.onFxStateChangedFromCustomStage();
        });

        wireTransport(pulsarShuffle, pulsarPrev, pulsarPlay, pulsarNext, pulsarRepeat, pulsarMore);
        wireSeekBar(pulsarSeek, pulsarElapsed);
    }

    private void bindAla101() {
        alaStage = activity.findViewById(R.id.ala101_console_stage);
        if (alaStage == null) return;
        alaTitle = activity.findViewById(R.id.ala_track_title);
        alaBtnBypass = activity.findViewById(R.id.ala_btn_bypass);
        alaBtnAutoGain = activity.findViewById(R.id.ala_btn_autogain);
        alaBtnLufs = activity.findViewById(R.id.ala_btn_lufs);
        alaBtnTube = activity.findViewById(R.id.ala_btn_tube);
        alaBtnEqLoud = activity.findViewById(R.id.ala_btn_equal_loud);
        alaVuIn = activity.findViewById(R.id.ala_arc_vu_in);
        alaVuOut = activity.findViewById(R.id.ala_arc_vu_out);
        if (alaVuIn != null) alaVuIn.setCaption("RMS IN");
        if (alaVuOut != null) alaVuOut.setCaption("RMS OUT");
        alaLedCols = activity.findViewById(R.id.ala_led_columns);
        alaEqResp = activity.findViewById(R.id.ala_eq_response);
        if (alaEqResp != null) {
            alaEqResp.setAccentPalette(0xFF38BDF8, 0xFFA5F3FC, 0xFF0C3A52, 0x7756C9E0);
        }
        alaTransfer = activity.findViewById(R.id.ala_transfer_harmonics);
        alaElapsed = activity.findViewById(R.id.ala_elapsed_time);
        alaTotal = activity.findViewById(R.id.ala_total_time);
        alaSeek = activity.findViewById(R.id.ala_seek_bar);
        alaShuffle = activity.findViewById(R.id.ala_btn_shuffle);
        alaPrev = activity.findViewById(R.id.ala_btn_prev);
        alaPlay = activity.findViewById(R.id.ala_btn_play_pause);
        alaNext = activity.findViewById(R.id.ala_btn_next);
        alaRepeat = activity.findViewById(R.id.ala_btn_repeat);
        alaMore = activity.findViewById(R.id.ala_btn_more);

        aKnobTube = activity.findViewById(R.id.ala_knob_tube);
        aKnobLow = activity.findViewById(R.id.ala_knob_low);
        aKnobHigh = activity.findViewById(R.id.ala_knob_high);
        aKnobCeil = activity.findViewById(R.id.ala_knob_ceil);
        aKnobWidth = activity.findViewById(R.id.ala_knob_width);
        aKnobLoud = activity.findViewById(R.id.ala_knob_loud);

        if (aKnobTube != null) {
            aKnobTube.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFFE9C455, 0xFFE0524C, 0x88FFFFFF, 0.2f);
            aKnobTube.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setTubeDrivePercent(Math.round(n * 100f));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (aKnobLow != null) {
            aKnobLow.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF38BDF8, 0xFF56C9E0, 0x88FFFFFF, 0.5f);
            aKnobLow.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setBassBoostPercent(Math.round(n * 200f));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (aKnobHigh != null) {
            aKnobHigh.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF38BDF8, 0xFF56C9E0, 0x88FFFFFF,
                    AudioFxEngine.TREBLE_CLARITY_DEFAULT_DB / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
            aKnobHigh.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setTrebleClarityDb(n * AudioFxEngine.TREBLE_CLARITY_MAX_DB);
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (aKnobCeil != null) {
            aKnobCeil.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF4ADE80, 0xFF56C9E0, 0x88FFFFFF, 0.9f);
            aKnobCeil.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setLimiterCeilingDb(-12f + n * 12f);
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (aKnobWidth != null) {
            aKnobWidth.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF38BDF8, 0xFF56C9E0, 0x88FFFFFF, 0.5f);
            aKnobWidth.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setStereoWidthPercent(Math.round(n * 200f));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (aKnobLoud != null) {
            aKnobLoud.configure(StudioRingKnobView.STYLE_ALA_GLOW, 0xFF56C9E0, 0xFFE9C455, 0x88FFFFFF,
                    AudioFxEngine.LOUDNESS_DEFAULT_PERCENT / 100f);
            aKnobLoud.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setLoudnessPercent(Math.round(n * AudioFxEngine.LOUDNESS_MAX_PERCENT));
                cb.onFxStateChangedFromCustomStage();
            });
        }

        if (alaBtnBypass != null) alaBtnBypass.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setEqEnabled(!fx.isEqEnabled());
            syncAla();
            cb.onFxStateChangedFromCustomStage();
        });
        if (alaBtnAutoGain != null) alaBtnAutoGain.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setAutoGainEnabled(!fx.isAutoGainEnabled());
            syncAla();
            cb.onFxStateChangedFromCustomStage();
        });
        if (alaBtnLufs != null) alaBtnLufs.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setLufsNormalizationEnabled(!fx.isLufsNormalizationEnabled());
            syncAla();
            cb.onFxStateChangedFromCustomStage();
        });
        if (alaBtnTube != null) alaBtnTube.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setTubeEnabled(!fx.isTubeEnabled());
            syncAla();
            cb.onFxStateChangedFromCustomStage();
        });
        if (alaBtnEqLoud != null) alaBtnEqLoud.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setEqualLoudnessEnabled(!fx.isEqualLoudnessEnabled());
            syncAla();
            cb.onFxStateChangedFromCustomStage();
        });

        wireTransport(alaShuffle, alaPrev, alaPlay, alaNext, alaRepeat, alaMore);
        wireSeekBar(alaSeek, alaElapsed);
    }

    private void bindDatamind() {
        datamindStage = activity.findViewById(R.id.datamind_granular_stage);
        if (datamindStage == null) return;
        dmTitle = activity.findViewById(R.id.dm_track_title);
        dmCpuBadge = activity.findViewById(R.id.dm_cpu_badge);
        dmBtnTube = activity.findViewById(R.id.dm_btn_tube);
        dmRing = activity.findViewById(R.id.dm_particle_ring);
        dmEnvBass = activity.findViewById(R.id.dm_env_bass);
        dmEnvRms = activity.findViewById(R.id.dm_env_rms);
        dmEnvGr = activity.findViewById(R.id.dm_env_gr);
        if (dmEnvBass != null) dmEnvBass.setAccentColor(0xFFE879F9);
        if (dmEnvRms != null) dmEnvRms.setAccentColor(0xFF7BE8D2);
        if (dmEnvGr != null) dmEnvGr.setAccentColor(0xFFF2C94C);
        dmElapsed = activity.findViewById(R.id.dm_elapsed_time);
        dmTotal = activity.findViewById(R.id.dm_total_time);
        dmSeek = activity.findViewById(R.id.dm_seek_bar);
        dmShuffle = activity.findViewById(R.id.dm_btn_shuffle);
        dmPrev = activity.findViewById(R.id.dm_btn_prev);
        dmPlay = activity.findViewById(R.id.dm_btn_play_pause);
        dmNext = activity.findViewById(R.id.dm_btn_next);
        dmRepeat = activity.findViewById(R.id.dm_btn_repeat);
        dmMore = activity.findViewById(R.id.dm_btn_more);

        dmKnobBass = activity.findViewById(R.id.dm_knob_bass);
        dmKnobLoud = activity.findViewById(R.id.dm_knob_loud);
        dmKnobTreble = activity.findViewById(R.id.dm_knob_treble);
        dmKnobWidth = activity.findViewById(R.id.dm_knob_width);
        dmKnobDrive = activity.findViewById(R.id.dm_knob_drive);

        if (dmKnobBass != null) {
            dmKnobBass.configure(StudioRingKnobView.STYLE_RING_THIN, 0xFFC86DD7, 0xFFC86DD7, 0x44FFFFFF, 0.5f);
            dmKnobBass.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setBassBoostPercent(Math.round(n * 200f));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (dmKnobLoud != null) {
            dmKnobLoud.configure(StudioRingKnobView.STYLE_RING_THIN, 0xFF7BE8D2, 0xFF7BE8D2, 0x44FFFFFF,
                    AudioFxEngine.LOUDNESS_DEFAULT_PERCENT / 100f);
            dmKnobLoud.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setLoudnessPercent(Math.round(n * AudioFxEngine.LOUDNESS_MAX_PERCENT));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (dmKnobTreble != null) {
            dmKnobTreble.configure(StudioRingKnobView.STYLE_RING_THIN, 0xFFF2C94C, 0xFFF2C94C, 0x44FFFFFF,
                    AudioFxEngine.TREBLE_CLARITY_DEFAULT_DB / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
            dmKnobTreble.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setTrebleClarityDb(n * AudioFxEngine.TREBLE_CLARITY_MAX_DB);
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (dmKnobWidth != null) {
            dmKnobWidth.configure(StudioRingKnobView.STYLE_RING_THIN, 0xFF7BE8D2, 0xFF7BE8D2, 0x44FFFFFF, 0.5f);
            dmKnobWidth.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                fx.setStereoWidthPercent(Math.round(n * 200f));
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (dmKnobDrive != null) {
            dmKnobDrive.configure(StudioRingKnobView.STYLE_RING_THIN, 0xFFE879F9, 0xFFE879F9, 0x44FFFFFF, 0.2f);
            dmKnobDrive.setOnKnobChangeListener((n, u) -> {
                if (!u || fx == null) return;
                int pct = Math.round(n * 100f);
                fx.setTubeDrivePercent(pct);
                fx.setTubeEnabled(pct > 0);
                syncDatamindTubeButton();
                cb.onFxStateChangedFromCustomStage();
            });
        }
        if (dmBtnTube != null) dmBtnTube.setOnClickListener(v -> {
            if (fx == null) return;
            boolean enable = !fx.isTubeEnabled();
            fx.setTubeEnabled(enable);
            if (enable && fx.getTubeDrivePercent() <= 0) {
                fx.setTubeDrivePercent(35);
                if (dmKnobDrive != null && !dmKnobDrive.isDragging()) {
                    dmKnobDrive.setValue(0.35f);
                }
            }
            syncDatamindTubeButton();
            cb.onFxStateChangedFromCustomStage();
        });

        wireTransport(dmShuffle, dmPrev, dmPlay, dmNext, dmRepeat, dmMore);
        wireSeekBar(dmSeek, dmElapsed);
    }

    private void bindStanic() {
        stanicStage = activity.findViewById(R.id.stanic_beast_stage);
        if (stanicStage == null) return;
        stanicTitle = activity.findViewById(R.id.stanic_track_title);
        stanicSrBadge = activity.findViewById(R.id.stanic_sr_badge);
        stanicBtnEq = activity.findViewById(R.id.stanic_btn_eq);
        stanicBtnTube = activity.findViewById(R.id.stanic_btn_tube);
        stanicBtnMask = activity.findViewById(R.id.stanic_btn_antimask);
        stanicBtnAuto = activity.findViewById(R.id.stanic_btn_autogain);
        stanicRing = activity.findViewById(R.id.stanic_concentric_ring);
        stanicWave = activity.findViewById(R.id.stanic_waveform_bar);
        stanicElapsed = activity.findViewById(R.id.stanic_elapsed_time);
        stanicTotal = activity.findViewById(R.id.stanic_total_time);
        stanicSeek = activity.findViewById(R.id.stanic_seek_bar);
        stanicShuffle = activity.findViewById(R.id.stanic_btn_shuffle);
        stanicPrev = activity.findViewById(R.id.stanic_btn_prev);
        stanicPlay = activity.findViewById(R.id.stanic_btn_play_pause);
        stanicNext = activity.findViewById(R.id.stanic_btn_next);
        stanicRepeat = activity.findViewById(R.id.stanic_btn_repeat);
        stanicMore = activity.findViewById(R.id.stanic_btn_more);

        int[] faderIds = {
                R.id.stanic_fader_0, R.id.stanic_fader_1, R.id.stanic_fader_2, R.id.stanic_fader_3,
                R.id.stanic_fader_4, R.id.stanic_fader_5, R.id.stanic_fader_6, R.id.stanic_fader_7
        };
        int[] dbIds = {
                R.id.stanic_db_0, R.id.stanic_db_1, R.id.stanic_db_2, R.id.stanic_db_3,
                R.id.stanic_db_4, R.id.stanic_db_5, R.id.stanic_db_6, R.id.stanic_db_7
        };
        for (int i = 0; i < 8; i++) {
            final int ch = i;
            final int bandIdx = STANIC_BAND_MAP[i];
            stanicFaders[i] = activity.findViewById(faderIds[i]);
            stanicDbs[i] = activity.findViewById(dbIds[i]);
            if (stanicFaders[i] != null) {
                stanicFaders[i].setStyleMode(VerticalHardwareFaderView.STYLE_AMBER_GLOW, STANIC_COLORS[i]);
                stanicFaders[i].setLabel("");
                stanicFaders[i].setOnFaderChangedListener((pct, fromUser) -> {
                    if (!fromUser || fx == null) return;
                    float gainDb = AudioFxEngine.MIN_GAIN_DB
                            + (pct / 100f) * (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB);
                    fx.setUiBandGainDb(bandIdx, gainDb);
                    if (stanicDbs[ch] != null) {
                        stanicDbs[ch].setText(String.format(Locale.US, "%+.0f", gainDb));
                    }
                    cb.onFxStateChangedFromCustomStage();
                });
            }
        }

        if (stanicBtnEq != null) stanicBtnEq.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setEqEnabled(!fx.isEqEnabled());
            syncStanic();
            cb.onFxStateChangedFromCustomStage();
        });
        if (stanicBtnTube != null) stanicBtnTube.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setTubeEnabled(!fx.isTubeEnabled());
            syncStanic();
            cb.onFxStateChangedFromCustomStage();
        });
        if (stanicBtnMask != null) stanicBtnMask.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setAntiMaskingEnabled(!fx.isAntiMaskingEnabled());
            syncStanic();
            cb.onFxStateChangedFromCustomStage();
        });
        if (stanicBtnAuto != null) stanicBtnAuto.setOnClickListener(v -> {
            if (fx == null) return;
            fx.setAutoGainEnabled(!fx.isAutoGainEnabled());
            syncStanic();
            cb.onFxStateChangedFromCustomStage();
        });

        wireTransport(stanicShuffle, stanicPrev, stanicPlay, stanicNext, stanicRepeat, stanicMore);
        wireSeekBar(stanicSeek, stanicElapsed);
    }

    private void wireTransport(ImageButton shuf, ImageButton prev, ImageButton play,
                               ImageButton next, ImageButton rep, ImageButton more) {
        if (shuf != null) shuf.setOnClickListener(v -> cb.onShuffleClicked());
        if (prev != null) prev.setOnClickListener(v -> cb.onPrevClicked());
        if (play != null) play.setOnClickListener(v -> cb.onPlayPauseClicked());
        if (next != null) next.setOnClickListener(v -> cb.onNextClicked());
        if (rep != null) rep.setOnClickListener(v -> cb.onRepeatClicked());
        if (more != null) more.setOnClickListener(v -> cb.onMoreOptionsClicked());
    }

    private void wireSeekBar(@Nullable SeekBar bar, @Nullable TextView elapsedView) {
        if (bar == null) return;
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && elapsedView != null) {
                    elapsedView.setText(TimeFormatter.formatDuration(progress));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {
                cb.onUserSeekingChanged(true);
            }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                cb.onUserSeekingChanged(false);
                cb.onSeekTo(seekBar.getProgress());
            }
        });
    }

    void updateVisibility(UiStyleMode mode) {
        if (pulsarStage != null) pulsarStage.setVisibility(mode == UiStyleMode.PULSAR_STUDIO ? View.VISIBLE : View.GONE);
        if (alaStage != null) alaStage.setVisibility(mode == UiStyleMode.ALA101_CONSOLE ? View.VISIBLE : View.GONE);
        if (datamindStage != null) datamindStage.setVisibility(mode == UiStyleMode.DATAMIND_GRANULAR ? View.VISIBLE : View.GONE);
        if (stanicStage != null) stanicStage.setVisibility(mode == UiStyleMode.STANIC_BEAST ? View.VISIBLE : View.GONE);
    }

    void syncAll() {
        syncPulsar();
        syncAla();
        syncDatamind();
        syncStanic();
    }

    private void syncPulsar() {
        if (fx == null || pulsarStage == null) return;
        if (pKnobSens != null && !pKnobSens.isDragging()) {
            pKnobSens.setValue(fx.getLoudnessPercent() / (float) AudioFxEngine.LOUDNESS_MAX_PERCENT);
            if (pulsarValSens != null) pulsarValSens.setText(fx.getLoudnessPercent() + "%");
        }
        if (pKnobDrive != null && !pKnobDrive.isDragging()) {
            pKnobDrive.setValue(fx.getTubeDrivePercent() / 100f);
            if (pulsarValDrive != null) pulsarValDrive.setText("DRIVE " + fx.getTubeDrivePercent() + "%");
        }
        if (pKnobComp != null && !pKnobComp.isDragging()) {
            float ratio = fx.getCompressorRatio();
            pKnobComp.setValue((ratio - 1f) / 7f);
            if (pulsarValComp != null) pulsarValComp.setText(String.format(Locale.US, "%.1f:1", ratio));
        }
        if (pKnobCeil != null && !pKnobCeil.isDragging()) {
            float ceil = fx.getLimiterCeilingDb();
            pKnobCeil.setValue((ceil + 12f) / 12f);
            if (pulsarValVol != null) pulsarValVol.setText(String.format(Locale.US, "%.1f dB", ceil));
        }
        if (pKnobBass != null && !pKnobBass.isDragging()) {
            pKnobBass.setValue(fx.getBassBoostPercent() / 200f);
            if (pulsarValBass != null) pulsarValBass.setText(fx.getBassBoostPercent() + "%");
        }
        if (pKnobFocus != null && !pKnobFocus.isDragging()) {
            float treb = fx.getTrebleClarityDb();
            pKnobFocus.setValue(treb / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
            if (pulsarValFocus != null) pulsarValFocus.setText(String.format(Locale.US, "%+.1f dB", treb));
        }
        if (pKnobWidth != null && !pKnobWidth.isDragging()) {
            int w = fx.getStereoWidthPercent();
            pKnobWidth.setValue(w / 200f);
            if (pulsarValWidth != null) pulsarValWidth.setText(w + "%");
            if (pulsarStereo != null) pulsarStereo.updateStereo(w, fx.getLatestPhaseCorrelation());
        }
        // Knob pilot lamps follow the real DSP state, never decoration.
        if (pKnobSens != null) pKnobSens.setLampActive(fx.getLoudnessPercent() > 0);
        if (pKnobDrive != null) pKnobDrive.setLampActive(fx.isTubeEnabled());
        if (pKnobComp != null) pKnobComp.setLampActive(fx.getCompressorRatio() > 1.01f);
        if (pKnobCeil != null) pKnobCeil.setLampActive(true);
        if (pKnobBass != null) pKnobBass.setLampActive(fx.isEqEnabled());
        if (pKnobFocus != null) pKnobFocus.setLampActive(fx.isEqEnabled());
        if (pKnobWidth != null) pKnobWidth.setLampActive(fx.getStereoWidthPercent() != 100);

        stylePulsarPill(pulsarBtnEq, fx.isEqEnabled(), fx.isEqEnabled() ? "EQ ON" : "EQ OFF");
        stylePulsarPill(pulsarBtnTube, fx.isTubeEnabled(), fx.isTubeEnabled() ? "TUBE ON" : "TUBE");
        stylePulsarPill(pulsarBtnAntiMask, fx.isAntiMaskingEnabled(), "DE-MASK");
        stylePulsarPill(pulsarBtnMonoBass, fx.isBassMonoMakerEnabled(), "MONO SUB");
    }

    private void stylePulsarPill(@Nullable TextView v, boolean on, String label) {
        if (v == null) return;
        v.setText(label);
        // Transparent smoked glass; ON = strong gold lamp, OFF = dark.
        StudioLights.applyLitButton(v, on, 0xFFF5C451, 10f, 0xFF1A1206);
    }

    private void syncAla() {
        if (fx == null || alaStage == null) return;
        if (aKnobTube != null && !aKnobTube.isDragging()) aKnobTube.setValue(fx.getTubeDrivePercent() / 100f);
        if (aKnobLow != null && !aKnobLow.isDragging()) aKnobLow.setValue(fx.getBassBoostPercent() / 200f);
        if (aKnobHigh != null && !aKnobHigh.isDragging()) aKnobHigh.setValue(fx.getTrebleClarityDb() / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
        if (aKnobCeil != null && !aKnobCeil.isDragging()) aKnobCeil.setValue((fx.getLimiterCeilingDb() + 12f) / 12f);
        if (aKnobWidth != null && !aKnobWidth.isDragging()) aKnobWidth.setValue(fx.getStereoWidthPercent() / 200f);
        if (aKnobLoud != null && !aKnobLoud.isDragging()) aKnobLoud.setValue(fx.getLoudnessPercent() / (float) AudioFxEngine.LOUDNESS_MAX_PERCENT);

        // Knob pilot lamps follow the real DSP state, never decoration:
        // Drive only while tube is engaged, Low/High only while EQ is on,
        // Clip while the (never-bypassed) safety limiter is in the chain,
        // Width only off its neutral 100%, Loud only with boost applied.
        if (aKnobTube != null) aKnobTube.setLampActive(fx.isTubeEnabled());
        if (aKnobLow != null) aKnobLow.setLampActive(fx.isEqEnabled());
        if (aKnobHigh != null) aKnobHigh.setLampActive(fx.isEqEnabled());
        if (aKnobCeil != null) aKnobCeil.setLampActive(true);
        if (aKnobWidth != null) aKnobWidth.setLampActive(fx.getStereoWidthPercent() != 100);
        if (aKnobLoud != null) aKnobLoud.setLampActive(fx.getLoudnessPercent() > 0);

        styleAlaBtn(alaBtnBypass, fx.isEqEnabled(), false, fx.isEqEnabled() ? "EQ ON" : "EQ OFF");
        styleAlaBtn(alaBtnAutoGain, fx.isAutoGainEnabled(), false, "AUTO GAIN");
        styleAlaBtn(alaBtnLufs, fx.isLufsNormalizationEnabled(), false, "LUFS NORM");
        styleAlaBtn(alaBtnTube, fx.isTubeEnabled(), true, "TUBE");
        styleAlaBtn(alaBtnEqLoud, fx.isEqualLoudnessEnabled(), false, "EQ LOUD");
    }

    private void styleAlaBtn(@Nullable TextView v, boolean on, boolean amber, String label) {
        if (v == null) return;
        v.setText(label);
        // Transparent smoked glass; ON = strong lamp in the button accent
        // (cyan, amber for TUBE), OFF = extinguished.
        StudioLights.applyLitButton(v, on, amber ? 0xFFFFB02E : 0xFF38BDF8,
                8f, 0xFFF8FAFC);
    }

    private void syncDatamind() {
        if (fx == null || datamindStage == null) return;
        if (dmKnobBass != null && !dmKnobBass.isDragging()) dmKnobBass.setValue(fx.getBassBoostPercent() / 200f);
        if (dmKnobLoud != null && !dmKnobLoud.isDragging()) dmKnobLoud.setValue(fx.getLoudnessPercent() / (float) AudioFxEngine.LOUDNESS_MAX_PERCENT);
        if (dmKnobTreble != null && !dmKnobTreble.isDragging()) dmKnobTreble.setValue(fx.getTrebleClarityDb() / AudioFxEngine.TREBLE_CLARITY_MAX_DB);
        if (dmKnobWidth != null && !dmKnobWidth.isDragging()) dmKnobWidth.setValue(fx.getStereoWidthPercent() / 200f);
        if (dmKnobDrive != null && !dmKnobDrive.isDragging()) dmKnobDrive.setValue(fx.getTubeDrivePercent() / 100f);
        // Knob pilot lamps follow the real DSP state, never decoration.
        if (dmKnobBass != null) dmKnobBass.setLampActive(fx.isEqEnabled());
        if (dmKnobLoud != null) dmKnobLoud.setLampActive(fx.getLoudnessPercent() > 0);
        if (dmKnobTreble != null) dmKnobTreble.setLampActive(fx.isEqEnabled());
        if (dmKnobWidth != null) dmKnobWidth.setLampActive(fx.getStereoWidthPercent() != 100);
        if (dmKnobDrive != null) dmKnobDrive.setLampActive(fx.isTubeEnabled());
        syncDatamindTubeButton();
    }

    private void syncDatamindTubeButton() {
        if (dmBtnTube == null || fx == null) return;
        boolean on = fx.isTubeEnabled();
        dmBtnTube.setText(on ? "TUBE ON" : "TUBE OFF");
        StudioLights.applyLitButton(dmBtnTube, on, 0xFFE879F9, 10f, 0xFFF8FAFC);
    }

    private void syncStanic() {
        if (fx == null || stanicStage == null) return;
        float[] gains = fx.getUiBandGainsDb();
        for (int i = 0; i < 8; i++) {
            int band = STANIC_BAND_MAP[i];
            float g = band < gains.length ? gains[band] : 0f;
            int pct = Math.max(0, Math.min(100, Math.round(
                    ((g - AudioFxEngine.MIN_GAIN_DB) / (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB)) * 100f)));
            if (stanicFaders[i] != null && !stanicFaders[i].isDragging()) stanicFaders[i].setPercent(pct);
            if (stanicFaders[i] != null) stanicFaders[i].setLampActive(fx.isEqEnabled());
            if (stanicDbs[i] != null) stanicDbs[i].setText(String.format(Locale.US, "%+.0f", g));
        }
        if (stanicBtnEq != null) {
            boolean on = fx.isEqEnabled();
            stanicBtnEq.setText(on ? "EQ ON" : "EQ OFF");
            StudioLights.applyLitButton(stanicBtnEq, on, 0xFF4ADE80, 10f, 0xFF06150B);
        }
        if (stanicBtnTube != null) {
            boolean on = fx.isTubeEnabled();
            stanicBtnTube.setText("TUBE");
            StudioLights.applyLitButton(stanicBtnTube, on, 0xFF2EE6D6, 10f, 0xFF04211D);
        }
        if (stanicBtnMask != null) {
            boolean on = fx.isAntiMaskingEnabled();
            stanicBtnMask.setText("DE-MASK");
            StudioLights.applyLitButton(stanicBtnMask, on, 0xFF2EE6D6, 10f, 0xFF04211D);
        }
        if (stanicBtnAuto != null) {
            boolean on = fx.isAutoGainEnabled();
            stanicBtnAuto.setText("AUTO GAIN");
            StudioLights.applyLitButton(stanicBtnAuto, on, 0xFF4ADE80, 10f, 0xFF06150B);
        }
        if (stanicSrBadge != null) {
            int sr = fx.getLatestSampleRateHz();
            if (sr != lastStanicSrKey) {
                lastStanicSrKey = sr;
                stanicSrBadge.setText(sr > 0
                        ? String.format(Locale.US, "%.1fkHz", sr / 1000f) : "-- kHz");
            }
        }
    }

    void bindTrack(Track track) {
        if (track == null) return;
        if (pulsarTitle != null) pulsarTitle.setText(track.getTitle());
        if (pulsarArtist != null) pulsarArtist.setText(track.getArtist());
        if (alaTitle != null) alaTitle.setText(track.getTitle());
        if (dmTitle != null) dmTitle.setText(track.getTitle());
        if (stanicTitle != null) stanicTitle.setText(track.getTitle());

        if (track.getDurationMs() > 0) {
            int max = (int) track.getDurationMs();
            String totalStr = TimeFormatter.formatDuration(track.getDurationMs());
            setSeekMax(pulsarSeek, pulsarTotal, max, totalStr);
            setSeekMax(alaSeek, alaTotal, max, totalStr);
            setSeekMax(dmSeek, dmTotal, max, totalStr);
            setSeekMax(stanicSeek, stanicTotal, max, totalStr);
        }
    }

    private void setSeekMax(@Nullable SeekBar bar, @Nullable TextView total, int max, String totalStr) {
        if (bar != null) bar.setMax(max);
        if (total != null) total.setText(totalStr);
    }

    void updatePlaying(boolean playing) {
        this.isPlaying = playing;
        int iconRes = playing ? R.drawable.ic_pause : R.drawable.ic_play;
        if (pulsarPlay != null) pulsarPlay.setImageResource(iconRes);
        if (alaPlay != null) alaPlay.setImageResource(iconRes);
        if (dmPlay != null) dmPlay.setImageResource(iconRes);
        if (stanicPlay != null) stanicPlay.setImageResource(iconRes);
        if (pulsarCurve != null) pulsarCurve.setPlaying(playing);
        if (alaEqResp != null) alaEqResp.setPlaying(playing);
        if (dmRing != null) dmRing.setPlaying(playing);
        if (!playing) {
            if (pulsarReadLufs != null) pulsarReadLufs.setText("--.- LUFS");
            if (pulsarReadGr != null) pulsarReadGr.setText("--.- dB");
            // ALA IN/OUT + Transfer/Harmonics freeze on pause: updateTelemetry
            // holds their last measured/EST values instead of dropping to a
            // fabricated floor or continuing to animate.
            if (dmRing != null) dmRing.setCaption("");
        }
    }

    void updateProgress(UiStyleMode mode, int pos, int max, boolean updateMax, @Nullable String posStr, @Nullable String durStr) {
        if (max > 0) lastProgressFrac = Math.max(0f, Math.min(1f, (float) pos / (float) max));
        if (mode == UiStyleMode.PULSAR_STUDIO) {
            updateSeek(pulsarSeek, pulsarElapsed, pulsarTotal, pos, max, updateMax, posStr, durStr);
        } else if (mode == UiStyleMode.ALA101_CONSOLE) {
            updateSeek(alaSeek, alaElapsed, alaTotal, pos, max, updateMax, posStr, durStr);
        } else if (mode == UiStyleMode.DATAMIND_GRANULAR) {
            updateSeek(dmSeek, dmElapsed, dmTotal, pos, max, updateMax, posStr, durStr);
        } else if (mode == UiStyleMode.STANIC_BEAST) {
            updateSeek(stanicSeek, stanicElapsed, stanicTotal, pos, max, updateMax, posStr, durStr);
            if (stanicRing != null && fx != null) {
                stanicRing.updateState(isPlaying, lastProgressFrac, fx.getLatestLiveBpm(), fx.getLatestKeyLabel());
            }
            if (stanicWave != null) {
                stanicWave.setProgress(lastProgressFrac, isPlaying);
            }
        }
    }

    private void updateSeek(@Nullable SeekBar bar, @Nullable TextView el, @Nullable TextView tot,
                            int pos, int max, boolean updateMax, @Nullable String posStr, @Nullable String durStr) {
        if (bar != null) {
            if (updateMax && max > 0) bar.setMax(max);
            if (!bar.isPressed()) bar.setProgress(pos);
        }
        if (el != null && posStr != null) el.setText(posStr);
        if (tot != null && durStr != null) tot.setText(durStr);
    }

    void updateShuffleAndRepeat(boolean shuffleOn, int repeatMode) {
        int repIcon = repeatMode == Player.REPEAT_MODE_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat;
        boolean repOn = repeatMode != Player.REPEAT_MODE_OFF;

        if (pulsarShuffle != null) pulsarShuffle.setColorFilter(shuffleOn ? 0xFFF5C451 : 0xAACBD5E1);
        if (alaShuffle != null) alaShuffle.setColorFilter(shuffleOn ? 0xFF56C9E0 : 0xFF94A3B8);
        if (dmShuffle != null) dmShuffle.setColorFilter(shuffleOn ? 0xFFC86DD7 : 0xFF94A3B8);
        if (stanicShuffle != null) stanicShuffle.setColorFilter(shuffleOn ? 0xFF2EE6D6 : 0xFF94A3B8);

        if (pulsarRepeat != null) { pulsarRepeat.setImageResource(repIcon); pulsarRepeat.setColorFilter(repOn ? 0xFFF5C451 : 0xAACBD5E1); }
        if (alaRepeat != null) { alaRepeat.setImageResource(repIcon); alaRepeat.setColorFilter(repOn ? 0xFF56C9E0 : 0xFF94A3B8); }
        if (dmRepeat != null) { dmRepeat.setImageResource(repIcon); dmRepeat.setColorFilter(repOn ? 0xFF7BE8D2 : 0xFF94A3B8); }
        if (stanicRepeat != null) { stanicRepeat.setImageResource(repIcon); stanicRepeat.setColorFilter(repOn ? 0xFF4ADE80 : 0xFF94A3B8); }
    }

    void updateSpectrum(UiStyleMode mode, float[] bars, float energy, float bassEnergy) {
        if (mode == UiStyleMode.PULSAR_STUDIO && pulsarCurve != null) {
            pulsarCurve.updateSpectrum(bars);
            if (fx != null) pulsarCurve.setEqBandsDb(fx.getUiBandGainsDb());
        } else if (mode == UiStyleMode.ALA101_CONSOLE && alaEqResp != null) {
            alaEqResp.updateSpectrum(bars);
            if (fx != null) alaEqResp.setEqBandsDb(fx.getUiBandGainsDb());
        } else if (mode == UiStyleMode.DATAMIND_GRANULAR && dmRing != null) {
            dmRing.updateSpectrum(bars, energy, bassEnergy);
            if (fx != null) {
                float bpm = fx.getLatestLiveBpm();
                float hz = fx.getLatestDominantFreqHz();
                String note = fx.getLatestDominantNote();
                long captionKey = isPlaying && (bpm > 0f || hz > 0f)
                        ? Math.round(bpm) * 100000L + Math.round(hz) * 100L
                                + (note != null ? Math.abs(note.hashCode() % 100) : 0)
                        : -1L;
                if (captionKey != lastDmCaptionKey) {
                    lastDmCaptionKey = captionKey;
                    dmRing.setCaption(captionKey >= 0
                            ? String.format(Locale.US, "%s BPM  \u2022  %s %s",
                                    bpm > 0f ? String.format(Locale.US, "%.0f", bpm) : "--",
                                    hz > 0f ? String.format(Locale.US, "%.0f Hz", hz) : "-- Hz",
                                    note != null && !"--".equals(note) ? note : "")
                            : "");
                }
            }
        } else if (mode == UiStyleMode.STANIC_BEAST) {
            if (stanicRing != null) stanicRing.updateSpectrum(bars);
            if (stanicWave != null) stanicWave.pushAmplitude(isPlaying ? energy : 0f);
        }
    }

    void updateTelemetry(UiStyleMode mode, float energy, float bassEnergy, float masterVuDb,
                         float rmsDbfsShort, boolean signalActive, float liveLimiterGrDb) {
        if (fx == null) return;
        boolean active = signalActive && isPlaying;
        float compNowDb = fx.getLiveCompGrNowDb();
        float totalGr = Math.max(0f, compNowDb + liveLimiterGrDb);

        if (mode == UiStyleMode.PULSAR_STUDIO) {
            if (pulsarStereo != null) pulsarStereo.updateStereo(fx.getStereoWidthPercent(), fx.getLatestPhaseCorrelation());
            if (pulsarReadLufs != null) {
                // Real BS.1770 short-term LUFS from the PCM tap, not RMS
                // relabelled. The Visualizer-FFT fallback has no LUFS
                // (sentinel floor + estimated flag): show "--" there.
                float lufs = fx.getLatestLufsShortTerm();
                boolean lufsKnown = active && !fx.isLatestMetricsEstimated()
                        && Float.isFinite(lufs) && lufs > -89f;
                int lufsKey = lufsKnown ? Math.round(lufs * 10f) : Integer.MAX_VALUE;
                if (lufsKey != lastPulsarLufsKey) {
                    lastPulsarLufsKey = lufsKey;
                    pulsarReadLufs.setText(lufsKnown
                            ? String.format(Locale.US, "%.1f LUFS", lufsKey / 10f)
                            : "--.- LUFS");
                }
            }
            if (pulsarReadGr != null) {
                int grKey = active && fx.isLiveDynamicsValid()
                        ? Math.round(compNowDb * 10f) * 1000 + Math.round(liveLimiterGrDb * 10f)
                        : Integer.MAX_VALUE;
                if (grKey != lastPulsarGrKey) {
                    lastPulsarGrKey = grKey;
                    pulsarReadGr.setText(grKey != Integer.MAX_VALUE
                            ? String.format(Locale.US, "C-%.1f L-%.1f dB", compNowDb, liveLimiterGrDb)
                            : "--.- dB");
                }
            }
        } else if (mode == UiStyleMode.ALA101_CONSOLE) {
            if (!isPlaying) {
                // Freeze IN/OUT, LED columns and Transfer/Harmonics at their
                // last values while paused; do not drop them to a floor or
                // keep animating from stale telemetry.
                return;
            }
            // Measured in the DSP: input RMS before the chain, output RMS
            // after it (same 25 ms power integration). The old estimate
            // (out - preampComp) had the preamp sign backwards and ignored
            // makeup/EQ/limiter gain entirely.
            float inDb = active ? fx.getLiveInputRmsDbfs() : -96f;
            float outDb = active ? fx.getLiveOutputRmsDbfs() : -96f;
            if (alaVuIn != null) alaVuIn.updateDb(inDb, active);
            if (alaVuOut != null) alaVuOut.updateDb(outDb, active);
            if (alaLedCols != null) alaLedCols.updateLevels(inDb, outDb, active);
            if (alaTransfer != null) {
                alaTransfer.updateTelemetry(
                        fx.isTubeEnabled() ? fx.getTubeDrivePercent() : 0,
                        fx.getLimiterCeilingDb(),
                        totalGr,
                        fx.getLiveTubeGlow(),
                        fx.getLiveMbLowGrDb(),
                        fx.getLiveMbMidGrDb(),
                        fx.getLiveMbHighGrDb(),
                        fx.isLiveDynamicsValid(),
                        compNowDb,
                        fx.getLiveCompGrAvgDb(),
                        fx.getLiveCompGrPeakDb(),
                        fx.getLiveCompRatioEst(),
                        liveLimiterGrDb,
                        fx.getLiveSaturationGrDb());
            }
        } else if (mode == UiStyleMode.DATAMIND_GRANULAR) {
            if (dmCpuBadge != null) {
                int cpuKey = active
                        ? Math.round(Math.max(0f, Math.min(100f, fx.getDspCpuLoad() * 100f)))
                        : -1;
                if (cpuKey != lastDmCpuKey) {
                    lastDmCpuKey = cpuKey;
                    dmCpuBadge.setText(cpuKey >= 0 ? "CPU " + cpuKey + "%" : "CPU --%");
                }
            }
            if (dmEnvBass != null) dmEnvBass.pushSample(active ? bassEnergy : 0f);
            if (dmEnvRms != null) dmEnvRms.pushSample(active ? energy : 0f);
            if (dmEnvGr != null) dmEnvGr.pushSample(active ? Math.min(1f, totalGr / 12f) : 0f);
        } else if (mode == UiStyleMode.STANIC_BEAST) {
            if (stanicRing != null) {
                stanicRing.updateState(isPlaying, lastProgressFrac, fx.getLatestLiveBpm(), fx.getLatestKeyLabel());
            }
        }
    }
}
