package com.powermusic.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import com.powermusic.R;
import com.powermusic.audio.AudioFxEngine;
import com.powermusic.ui.theme.UiStylePreferences;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import java.util.Locale;

/**
 * Unified Neon Studio Sheet housing:
 * 1) Visual Display Optimizer ("محسن العرض المرئي") — 4K Crisp, HDR Neon Vivid, OLED Pure Dark, Cinema Eye-Care
 * 2) Gesture Controls ("التحكم بالإيماءات") — Touch, Edge Swipes, Shake, Flip Face-Down, Proximity Wave, Smart Desk
 * 3) Live 4-Stem Focus Bar — Vocal Focus, Instrumental Width, Sub-Bass Stem + quick presets
 * 4) Smart Psychoacoustics — Night Whisper Curve, Beat-Synced Crossfade, Ambient Room Clarity + Reel Export + Ear Calibration
 */
public final class DisplayAndGesturesDialog {

    public interface StudioCallbacks {
        void onDisplayOptimizerChanged();
        void onGestureSettingsChanged();
        void onRequestAmbientSample(TextView statusTarget, SeekBar claritySlider, TextView clarityLabel);
        void onLaunchEarCalibration();
        void onExportNeonReel();
    }

    private DisplayAndGesturesDialog() {}

    public static void show(
            @NonNull Context context,
            @NonNull UiStylePreferences uiPrefs,
            @NonNull AudioFxEngine fxEngine,
            @NonNull StudioCallbacks callbacks) {
        BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.NeonBottomSheetTheme);
        float dp = context.getResources().getDisplayMetrics().density;

        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundResource(R.drawable.bg_cosmic_canvas);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * dp);
        root.setPadding(pad, Math.round(14 * dp), pad, Math.round(28 * dp));
        scroll.addView(root);

        // Title
        TextView title = new TextView(context);
        title.setText(R.string.studio_display_gestures_title);
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(19f);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        root.addView(title);

        // ============================================================
        // 1. VISUAL DISPLAY OPTIMIZER
        // ============================================================
        root.addView(createSectionHeader(context, dp, R.string.display_opt_section));
        LinearLayout displayCard = createSubCard(context, dp);
        root.addView(displayCard);

        addSwitchRow(context, dp, displayCard, R.string.display_opt_enable, uiPrefs.isVisualOptimizerEnabled(), checked -> {
            uiPrefs.setVisualOptimizerEnabled(checked);
            callbacks.onDisplayOptimizerChanged();
        });

        ChipGroup presetGroup = new ChipGroup(context);
        presetGroup.setSingleSelection(true);
        presetGroup.setSelectionRequired(true);
        LinearLayout.LayoutParams cgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cgLp.topMargin = Math.round(6 * dp);
        presetGroup.setLayoutParams(cgLp);

        Chip chip4k = createStyledChip(context, R.string.display_preset_4k);
        Chip chipHdr = createStyledChip(context, R.string.display_preset_hdr);
        Chip chipOled = createStyledChip(context, R.string.display_preset_oled);
        Chip chipCinema = createStyledChip(context, R.string.display_preset_cinema);
        presetGroup.addView(chip4k);
        presetGroup.addView(chipHdr);
        presetGroup.addView(chipOled);
        presetGroup.addView(chipCinema);

        switch (uiPrefs.getDisplayPreset()) {
            case HDR_NEON_VIVID: chipHdr.setChecked(true); break;
            case OLED_PURE_DARK: chipOled.setChecked(true); break;
            case CINEMA_EYE_CARE: chipCinema.setChecked(true); break;
            case ULTRA_4K_CRISP:
            default: chip4k.setChecked(true); break;
        }
        presetGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == chipHdr.getId()) uiPrefs.setDisplayPreset(UiStylePreferences.DisplayPreset.HDR_NEON_VIVID);
            else if (id == chipOled.getId()) uiPrefs.setDisplayPreset(UiStylePreferences.DisplayPreset.OLED_PURE_DARK);
            else if (id == chipCinema.getId()) uiPrefs.setDisplayPreset(UiStylePreferences.DisplayPreset.CINEMA_EYE_CARE);
            else uiPrefs.setDisplayPreset(UiStylePreferences.DisplayPreset.ULTRA_4K_CRISP);
            callbacks.onDisplayOptimizerChanged();
        });
        displayCard.addView(presetGroup);

        addSliderRow(context, dp, displayCard,
                R.string.display_sharpness_fmt,
                0, 100, uiPrefs.getVisualSharpnessPercent(),
                val -> {
                    uiPrefs.setVisualSharpnessPercent(val);
                    callbacks.onDisplayOptimizerChanged();
                });

        addSliderRow(context, dp, displayCard,
                R.string.display_glow_fmt,
                25, 150, uiPrefs.getNeonGlowIntensityPercent(),
                val -> {
                    uiPrefs.setNeonGlowIntensityPercent(val);
                    callbacks.onDisplayOptimizerChanged();
                });

        // Refresh Rate Mode
        TextView fpsTitle = new TextView(context);
        fpsTitle.setText(R.string.display_fps_mode_label);
        fpsTitle.setTextColor(0xFFCBD5E1);
        fpsTitle.setTextSize(12f);
        fpsTitle.setPadding(0, Math.round(8 * dp), 0, Math.round(4 * dp));
        displayCard.addView(fpsTitle);

        ChipGroup fpsGroup = new ChipGroup(context);
        fpsGroup.setSingleSelection(true);
        fpsGroup.setSelectionRequired(true);
        Chip chipFpsAuto = createStyledChip(context, R.string.display_fps_auto);
        Chip chipFps60 = createStyledChip(context, R.string.display_fps_60);
        Chip chipFps120 = createStyledChip(context, R.string.display_fps_120);
        fpsGroup.addView(chipFpsAuto);
        fpsGroup.addView(chipFps60);
        fpsGroup.addView(chipFps120);
        int fpsMode = uiPrefs.getVisualRefreshRateMode();
        if (fpsMode == 1) chipFps60.setChecked(true);
        else if (fpsMode == 2) chipFps120.setChecked(true);
        else chipFpsAuto.setChecked(true);
        fpsGroup.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.isEmpty()) return;
            int id = ids.get(0);
            if (id == chipFps60.getId()) uiPrefs.setVisualRefreshRateMode(1);
            else if (id == chipFps120.getId()) uiPrefs.setVisualRefreshRateMode(2);
            else uiPrefs.setVisualRefreshRateMode(0);
            callbacks.onDisplayOptimizerChanged();
        });
        displayCard.addView(fpsGroup);

        addSwitchRow(context, dp, displayCard, R.string.display_oled_black, uiPrefs.isOledPureBlackEnabled(), checked -> {
            uiPrefs.setOledPureBlackEnabled(checked);
            callbacks.onDisplayOptimizerChanged();
        });

        // ============================================================
        // 2. GESTURE CONTROLS ("التحكم بواسطة الإيماءات")
        // ============================================================
        root.addView(createSectionHeader(context, dp, R.string.gestures_section));
        LinearLayout gestureCard = createSubCard(context, dp);
        root.addView(gestureCard);

        addSwitchRow(context, dp, gestureCard, R.string.gesture_touch_enable, uiPrefs.isTouchGesturesEnabled(), c -> {
            uiPrefs.setTouchGesturesEnabled(c);
            callbacks.onGestureSettingsChanged();
        });
        addSwitchRow(context, dp, gestureCard, R.string.gesture_edge_enable, uiPrefs.isEdgeSwipesEnabled(), c -> {
            uiPrefs.setEdgeSwipesEnabled(c);
            callbacks.onGestureSettingsChanged();
        });
        addSwitchRow(context, dp, gestureCard, R.string.gesture_smart_desk, uiPrefs.isSmartDeskModeEnabled(), c -> {
            uiPrefs.setSmartDeskModeEnabled(c);
            callbacks.onGestureSettingsChanged();
        });
        addSwitchRow(context, dp, gestureCard, R.string.gesture_shake_next, uiPrefs.isSensorShakeNextEnabled(), c -> {
            uiPrefs.setSensorShakeNextEnabled(c);
            callbacks.onGestureSettingsChanged();
        });
        addSwitchRow(context, dp, gestureCard, R.string.gesture_flip_pause, uiPrefs.isSensorFlipPauseEnabled(), c -> {
            uiPrefs.setSensorFlipPauseEnabled(c);
            callbacks.onGestureSettingsChanged();
        });
        addSwitchRow(context, dp, gestureCard, R.string.gesture_proximity_wave, uiPrefs.isSensorProximityWaveEnabled(), c -> {
            uiPrefs.setSensorProximityWaveEnabled(c);
            callbacks.onGestureSettingsChanged();
        });

        TextView cheatSheet = new TextView(context);
        cheatSheet.setText(R.string.gesture_cheat_sheet);
        cheatSheet.setTextColor(0xFF22D3EE);
        cheatSheet.setTextSize(11.5f);
        cheatSheet.setLineSpacing(0f, 1.25f);
        cheatSheet.setPadding(0, Math.round(8 * dp), 0, 0);
        gestureCard.addView(cheatSheet);

        // ============================================================
        // 3. LIVE 4-STEM FOCUS BAR
        // ============================================================
        root.addView(createSectionHeader(context, dp, R.string.stems_section));
        LinearLayout stemCard = createSubCard(context, dp);
        root.addView(stemCard);

        final int[] stemVals = {
                fxEngine.getStemVoiceFocusPercent(),
                fxEngine.getStemInstrumentalPercent(),
                fxEngine.getStemSubBassPercent()
        };

        SeekBar voiceSeek = addSliderRow(context, dp, stemCard, R.string.stem_voice_fmt, 0, 150, stemVals[0], val -> {
            stemVals[0] = val;
            fxEngine.setStemMix(stemVals[0], stemVals[1], stemVals[2]);
        });
        SeekBar instSeek = addSliderRow(context, dp, stemCard, R.string.stem_inst_fmt, 0, 150, stemVals[1], val -> {
            stemVals[1] = val;
            fxEngine.setStemMix(stemVals[0], stemVals[1], stemVals[2]);
        });
        SeekBar bassSeek = addSliderRow(context, dp, stemCard, R.string.stem_bass_fmt, 0, 150, stemVals[2], val -> {
            stemVals[2] = val;
            fxEngine.setStemMix(stemVals[0], stemVals[1], stemVals[2]);
        });

        ChipGroup stemPresets = new ChipGroup(context);
        Chip stNatural = createStyledChip(context, R.string.stem_preset_natural);
        Chip stAcapella = createStyledChip(context, R.string.stem_preset_acapella);
        Chip stKaraoke = createStyledChip(context, R.string.stem_preset_karaoke);
        Chip stSubOnly = createStyledChip(context, R.string.stem_preset_bass);
        stemPresets.addView(stNatural);
        stemPresets.addView(stAcapella);
        stemPresets.addView(stKaraoke);
        stemPresets.addView(stSubOnly);
        stNatural.setOnClickListener(v -> {
            stemVals[0] = 100; stemVals[1] = 100; stemVals[2] = 100;
            voiceSeek.setProgress(100); instSeek.setProgress(100); bassSeek.setProgress(100);
            fxEngine.setStemMix(100, 100, 100);
        });
        stAcapella.setOnClickListener(v -> {
            stemVals[0] = 140; stemVals[1] = 20; stemVals[2] = 35;
            voiceSeek.setProgress(140); instSeek.setProgress(20); bassSeek.setProgress(35);
            fxEngine.setStemMix(140, 20, 35);
        });
        stKaraoke.setOnClickListener(v -> {
            stemVals[0] = 10; stemVals[1] = 130; stemVals[2] = 115;
            voiceSeek.setProgress(10); instSeek.setProgress(130); bassSeek.setProgress(115);
            fxEngine.setStemMix(10, 130, 115);
        });
        stSubOnly.setOnClickListener(v -> {
            stemVals[0] = 35; stemVals[1] = 55; stemVals[2] = 150;
            voiceSeek.setProgress(35); instSeek.setProgress(55); bassSeek.setProgress(150);
            fxEngine.setStemMix(35, 55, 150);
        });
        stemCard.addView(stemPresets);

        // ============================================================
        // 4. SMART PSYCHOACOUSTICS, AMBIENT ROOM & CREATOR EXPORT
        // ============================================================
        root.addView(createSectionHeader(context, dp, R.string.smart_audio_section));
        LinearLayout smartCard = createSubCard(context, dp);
        root.addView(smartCard);

        addSwitchRow(context, dp, smartCard, R.string.smart_night_whisper, fxEngine.isNightWhisperEnabled(), fxEngine::setNightWhisperEnabled);
        addSwitchRow(context, dp, smartCard, R.string.smart_beat_crossfade, fxEngine.isBeatSyncedCrossfadeEnabled(), fxEngine::setBeatSyncedCrossfadeEnabled);

        final TextView[] clarityLabelRef = new TextView[1];
        SeekBar claritySeek = addSliderRowWithLabelRef(context, dp, smartCard,
                R.string.smart_ambient_clarity_fmt,
                0, 100, fxEngine.getAmbientClarityPercent(),
                clarityLabelRef,
                fxEngine::setAmbientClarityPercent);

        TextView ambientStatus = new TextView(context);
        ambientStatus.setTextColor(0xFF94A3B8);
        ambientStatus.setTextSize(11.5f);
        ambientStatus.setPadding(0, Math.round(4 * dp), 0, Math.round(8 * dp));
        smartCard.addView(ambientStatus);

        MaterialButton btnSampleRoom = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnSampleRoom.setText(R.string.btn_sample_room_noise);
        btnSampleRoom.setTextColor(0xFF22D3EE);
        btnSampleRoom.setStrokeColorResource(R.color.neon_cyan);
        btnSampleRoom.setOnClickListener(v -> callbacks.onRequestAmbientSample(ambientStatus, claritySeek, clarityLabelRef[0]));
        smartCard.addView(btnSampleRoom);

        LinearLayout actionRow = new LinearLayout(context);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = Math.round(8 * dp);
        actionRow.setLayoutParams(actLp);

        MaterialButton btnEarCal = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        leftLp.setMarginEnd(Math.round(5 * dp));
        btnEarCal.setLayoutParams(leftLp);
        btnEarCal.setText(R.string.btn_ear_calibration);
        btnEarCal.setTextSize(11.5f);
        btnEarCal.setTextColor(0xFFF8FAFC);
        btnEarCal.setOnClickListener(v -> {
            dialog.dismiss();
            callbacks.onLaunchEarCalibration();
        });

        MaterialButton btnReelExport = new MaterialButton(context);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rightLp.setMarginStart(Math.round(5 * dp));
        btnReelExport.setLayoutParams(rightLp);
        btnReelExport.setText(R.string.btn_export_neon_reel);
        btnReelExport.setTextSize(11.5f);
        btnReelExport.setBackgroundColor(Color.parseColor("#EC4899"));
        btnReelExport.setOnClickListener(v -> {
            dialog.dismiss();
            callbacks.onExportNeonReel();
        });

        actionRow.addView(btnEarCal);
        actionRow.addView(btnReelExport);
        smartCard.addView(actionRow);

        // ============================================================
        // 5. PRO ACOUSTIC MASTERING & AUDIO PURITY ENGINE
        // ============================================================
        root.addView(createSectionHeader(context, dp, R.string.pro_mastering_section));
        LinearLayout proMasterCard = createSubCard(context, dp);
        root.addView(proMasterCard);

        TextView proTelemetryText = new TextView(context);
        proTelemetryText.setTextColor(0xFF22D3EE);
        proTelemetryText.setTextSize(11f);
        proTelemetryText.setLineSpacing(0f, 1.2f);
        proTelemetryText.setPadding(0, 0, 0, Math.round(6 * dp));
        // Live telemetry: refresh periodically while the sheet is open
        // (previously it only updated when a control below changed, so
        // the "live" values froze). The loop stops on dismiss; control
        // changes below removeCallbacks + postDelayed(80) to refresh
        // sooner, which also resets this timer, so copies never stack.
        Runnable refreshTelemetry = new Runnable() {
            @Override
            public void run() {
                proTelemetryText.setText(String.format(
                        Locale.US,
                        context.getString(R.string.pro_live_telemetry_fmt),
                        fxEngine.getLiveTruePeakGuardDb(),
                        fxEngine.getDspAudioProcessor().getLiveLimitingDb(),
                        fxEngine.getLiveAutoBalanceDb(),
                        fxEngine.getLiveSpectralNotchCutDb(),
                        fxEngine.getLiveFatigueGuardAttenDb()));
                proTelemetryText.removeCallbacks(this);
                if (dialog.isShowing()) {
                    proTelemetryText.postDelayed(this, 500L);
                }
            }
        };
        refreshTelemetry.run();
        proMasterCard.addView(proTelemetryText);

        TextView tpLabel = new TextView(context);
        tpLabel.setText(R.string.pro_tp_guard_label);
        tpLabel.setTextColor(0xFFCBD5E1);
        tpLabel.setTextSize(12f);
        tpLabel.setPadding(0, Math.round(4 * dp), 0, Math.round(4 * dp));
        proMasterCard.addView(tpLabel);

        ChipGroup tpGroup = new ChipGroup(context);
        tpGroup.setSingleSelection(true);
        tpGroup.setSelectionRequired(true);
        Chip chipTpAuto = createStyledChip(context, R.string.pro_tp_auto);
        Chip chipTpBt = createStyledChip(context, R.string.pro_tp_bt);
        Chip chipTpWired = createStyledChip(context, R.string.pro_tp_wired);
        Chip chipTpOff = createStyledChip(context, R.string.pro_tp_off);
        tpGroup.addView(chipTpAuto);
        tpGroup.addView(chipTpBt);
        tpGroup.addView(chipTpWired);
        tpGroup.addView(chipTpOff);
        String curTpMode = fxEngine.getTruePeakGuardMode();
        if (AudioFxEngine.TP_GUARD_BT_CODEC.equals(curTpMode)) chipTpBt.setChecked(true);
        else if (AudioFxEngine.TP_GUARD_WIRED_HIFI.equals(curTpMode)) chipTpWired.setChecked(true);
        else if (AudioFxEngine.TP_GUARD_OFF.equals(curTpMode)) chipTpOff.setChecked(true);
        else chipTpAuto.setChecked(true);
        tpGroup.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.isEmpty()) return;
            int id = ids.get(0);
            if (id == chipTpBt.getId()) fxEngine.setTruePeakGuardMode(AudioFxEngine.TP_GUARD_BT_CODEC);
            else if (id == chipTpWired.getId()) fxEngine.setTruePeakGuardMode(AudioFxEngine.TP_GUARD_WIRED_HIFI);
            else if (id == chipTpOff.getId()) fxEngine.setTruePeakGuardMode(AudioFxEngine.TP_GUARD_OFF);
            else fxEngine.setTruePeakGuardMode(AudioFxEngine.TP_GUARD_AUTO);
            proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
        });
        proMasterCard.addView(tpGroup);

        addSwitchRow(context, dp, proMasterCard, R.string.pro_bass_mono_maker, fxEngine.isBassMonoMakerEnabled(), checked -> {
            fxEngine.setBassMonoMakerEnabled(checked);
            proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
        });
        addSwitchRow(context, dp, proMasterCard, R.string.pro_equal_loudness, fxEngine.isEqualLoudnessEnabled(), checked -> {
            fxEngine.setEqualLoudnessEnabled(checked);
            proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
        });
        addSwitchRow(context, dp, proMasterCard, R.string.pro_spectral_notch, fxEngine.isSpectralNotchGuardEnabled(), checked -> {
            fxEngine.setSpectralNotchGuardEnabled(checked);
            proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
        });
        addSwitchRow(context, dp, proMasterCard, R.string.pro_ear_fatigue, fxEngine.isEarFatigueGuardEnabled(), checked -> {
            fxEngine.setEarFatigueGuardEnabled(checked);
            proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
        });

        addSliderRow(context, dp, proMasterCard, R.string.pro_sub_harmonic_fmt,
                0, 100, fxEngine.getSubHarmonicPercent(), val -> {
                    fxEngine.setSubHarmonicPercent(val);
                    proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
                });
        addSliderRow(context, dp, proMasterCard, R.string.pro_transient_attack_fmt,
                -50, 100, fxEngine.getTransientAttackPercent(), val -> {
                    fxEngine.setTransientAttackPercent(val);
                    proTelemetryText.removeCallbacks(refreshTelemetry);
            proTelemetryText.postDelayed(refreshTelemetry, 80L);
                });

        dialog.setOnDismissListener(d ->
                proTelemetryText.removeCallbacks(refreshTelemetry));
        dialog.setContentView(scroll);
        dialog.show();
        // Start the periodic telemetry loop now that the sheet is
        // showing (the initial run above only filled the first values).
        refreshTelemetry.run();
    }

    private static TextView createSectionHeader(Context context, float dp, @StringRes int titleRes) {
        TextView tv = new TextView(context);
        tv.setText(titleRes);
        tv.setTextColor(0xFF94A3B8);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(16 * dp);
        lp.bottomMargin = Math.round(6 * dp);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static LinearLayout createSubCard(Context context, float dp) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_neon_sub_card);
        int pad = Math.round(12 * dp);
        card.setPadding(pad, pad, pad, pad);
        return card;
    }

    private static Chip createStyledChip(Context context, @StringRes int labelRes) {
        Chip chip = new Chip(context, null, com.google.android.material.R.attr.chipStyle);
        chip.setId(View.generateViewId());
        chip.setCheckable(true);
        chip.setText(labelRes);
        chip.setTextColor(0xFFF8FAFC);
        chip.setTextSize(11.5f);
        chip.setEnsureMinTouchTargetSize(false);
        return chip;
    }

    private interface BoolConsumer {
        void accept(boolean value);
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private static void addSwitchRow(
            Context context,
            float dp,
            LinearLayout parent,
            @StringRes int labelRes,
            boolean initial,
            BoolConsumer listener) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Math.round(4 * dp);
        row.setLayoutParams(rlp);

        TextView label = new TextView(context);
        label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        label.setText(labelRes);
        label.setTextColor(0xFFF8FAFC);
        label.setTextSize(12.5f);

        MaterialSwitch sw = new MaterialSwitch(context);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, checked) -> listener.accept(checked));

        row.addView(label);
        row.addView(sw);
        parent.addView(row);
    }

    private static SeekBar addSliderRow(
            Context context,
            float dp,
            LinearLayout parent,
            @StringRes int fmtRes,
            int min,
            int max,
            int initial,
            IntConsumer listener) {
        return addSliderRowWithLabelRef(context, dp, parent, fmtRes, min, max, initial, null, listener);
    }

    private static SeekBar addSliderRowWithLabelRef(
            Context context,
            float dp,
            LinearLayout parent,
            @StringRes int fmtRes,
            int min,
            int max,
            int initial,
            TextView[] outLabelRef,
            IntConsumer listener) {
        TextView label = new TextView(context);
        label.setText(String.format(Locale.US, context.getString(fmtRes), initial));
        label.setTextColor(0xFFF8FAFC);
        label.setTextSize(12f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Math.round(8 * dp);
        label.setLayoutParams(tlp);
        if (outLabelRef != null && outLabelRef.length > 0) {
            outLabelRef[0] = label;
        }

        SeekBar seek = new SeekBar(context);
        seek.setMax(max - min);
        seek.setProgress(Math.max(0, Math.min(max - min, initial - min)));
        seek.setProgressDrawable(context.getDrawable(R.drawable.seekbar_neon_progress));
        seek.setThumb(context.getDrawable(R.drawable.seekbar_neon_thumb));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int val = min + progress;
                label.setText(String.format(Locale.US, context.getString(fmtRes), val));
                if (fromUser) {
                    listener.accept(val);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        parent.addView(label);
        parent.addView(seek);
        return seek;
    }
}
