package com.powermusic.ui.theme;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.powermusic.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

public final class UiStyleSwitcherSheet {

    public interface OnStudioActionListener {
        void onPreviewStyle(UiStyleMode mode);
        void onAssignStyle(UiStyleMode mode);
        void onToggleShowEqDeck(boolean showEq);
        void onOpenAudioFxStudio();
    }

    private UiStyleSwitcherSheet() {}

    public static void show(
            Activity activity,
            UiStyleMode initialAssignedMode,
            boolean showEqDeck,
            OnStudioActionListener listener) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity, R.style.NeonBottomSheetTheme);
        View view = activity.getLayoutInflater().inflate(R.layout.dialog_ui_switcher, null);
        dialog.setContentView(view);

        float density = activity.getResources().getDisplayMetrics().density;

        View cardNeonWaveV2 = view.findViewById(R.id.ui_card_neon_wave_v2);
        View cardPower3d = view.findViewById(R.id.ui_card_power_3d);
        View cardPulsar = view.findViewById(R.id.ui_card_pulsar_studio);
        View cardAla = view.findViewById(R.id.ui_card_ala101_console);
        View cardAmber = view.findViewById(R.id.ui_card_amber_ember);
        View cardMagenta = view.findViewById(R.id.ui_card_magenta_big_knob);
        View cardMagma = view.findViewById(R.id.ui_card_magma_tube_rack);
        View cardDatamind = view.findViewById(R.id.ui_card_datamind_granular);
        View cardStanic = view.findViewById(R.id.ui_card_stanic_beast);
        View cardMinimal = view.findViewById(R.id.ui_card_dark_minimal);
        View cardAcoustic = view.findViewById(R.id.ui_card_acoustic_wave);
        View cardRetro = view.findViewById(R.id.ui_card_retro);
        View cardLiquid = view.findViewById(R.id.ui_card_liquid);

        applySwatch(view.findViewById(R.id.ui_swatch_neon_wave_v2), density, 0xFF35E0FF, 0xFFFF4FD8, 0xFF05060B);
        applySwatch(view.findViewById(R.id.ui_swatch_power_3d), density, 0xFF22D3EE, 0xFFEC4899, 0xFF0F1629);
        applySwatch(view.findViewById(R.id.ui_swatch_pulsar_studio), density, 0xFFF5C451, 0xFFDC9A1F, 0xFF141210);
        applySwatch(view.findViewById(R.id.ui_swatch_ala101_console), density, 0xFF56C9E0, 0xFFE9C455, 0xFF121820);
        applySwatch(view.findViewById(R.id.ui_swatch_amber_ember), density, 0xFFFF6A1A, 0xFFFFB02E, 0xFF111317);
        applySwatch(view.findViewById(R.id.ui_swatch_magenta_big_knob), density, 0xFFE62EE6, 0xFFFF66F4, 0xFF212024);
        applySwatch(view.findViewById(R.id.ui_swatch_magma_tube_rack), density, 0xFFFFB347, 0xFFD92B2B, 0xFF151921);
        applySwatch(view.findViewById(R.id.ui_swatch_datamind_granular), density, 0xFFC86DD7, 0xFF7BE8D2, 0xFF100D16);
        applySwatch(view.findViewById(R.id.ui_swatch_stanic_beast), density, 0xFF2EE6D6, 0xFFA855F7, 0xFF090B10);
        applySwatch(view.findViewById(R.id.ui_swatch_dark_minimal), density, 0xFFF8FAFC, 0xFF64748B, 0xFF000000);
        applySwatch(view.findViewById(R.id.ui_swatch_acoustic_wave), density, 0xFF38BDF8, 0xFFEC4899, 0xFF090C1E);

        ImageView checkNeonWaveV2 = view.findViewById(R.id.ui_check_neon_wave_v2);
        ImageView checkPower3d = view.findViewById(R.id.ui_check_power_3d);
        ImageView checkPulsar = view.findViewById(R.id.ui_check_pulsar_studio);
        ImageView checkAla = view.findViewById(R.id.ui_check_ala101_console);
        ImageView checkAmber = view.findViewById(R.id.ui_check_amber_ember);
        ImageView checkMagenta = view.findViewById(R.id.ui_check_magenta_big_knob);
        ImageView checkMagma = view.findViewById(R.id.ui_check_magma_tube_rack);
        ImageView checkDatamind = view.findViewById(R.id.ui_check_datamind_granular);
        ImageView checkStanic = view.findViewById(R.id.ui_check_stanic_beast);
        ImageView checkMinimal = view.findViewById(R.id.ui_check_dark_minimal);
        ImageView checkAcoustic = view.findViewById(R.id.ui_check_acoustic_wave);
        ImageView checkRetro = view.findViewById(R.id.ui_check_retro);
        ImageView checkLiquid = view.findViewById(R.id.ui_check_liquid);

        MaterialSwitch switchShowEqDeck = view.findViewById(R.id.switch_show_eq_deck);
        MaterialButton btnAudioFx = view.findViewById(R.id.btn_open_audio_studio);
        MaterialButton btnAssign = view.findViewById(R.id.btn_assign_ui_style);

        final UiStyleMode[] selectedHolder = {initialAssignedMode != null ? initialAssignedMode : UiStyleMode.NEON_WAVE_V2};
        final boolean[] committed = {false};

        View[] cards = {
                cardNeonWaveV2, cardPower3d,
                cardPulsar, cardAla,
                cardAmber, cardMagenta, cardMagma,
                cardDatamind, cardStanic,
                cardMinimal, cardAcoustic, cardRetro, cardLiquid
        };
        ImageView[] checks = {
                checkNeonWaveV2, checkPower3d,
                checkPulsar, checkAla,
                checkAmber, checkMagenta, checkMagma,
                checkDatamind, checkStanic,
                checkMinimal, checkAcoustic, checkRetro, checkLiquid
        };
        UiStyleMode[] modes = {
                UiStyleMode.NEON_WAVE_V2,
                UiStyleMode.POWER_3D,
                UiStyleMode.PULSAR_STUDIO,
                UiStyleMode.ALA101_CONSOLE,
                UiStyleMode.AMBER_EMBER,
                UiStyleMode.MAGENTA_BIG_KNOB,
                UiStyleMode.MAGMA_TUBE_RACK,
                UiStyleMode.DATAMIND_GRANULAR,
                UiStyleMode.STANIC_BEAST,
                UiStyleMode.DARK_MINIMAL,
                UiStyleMode.ACOUSTIC_WAVE,
                UiStyleMode.RETRO_VINYL,
                UiStyleMode.LIQUID_GLASS
        };

        Runnable renderSelection = () -> {
            UiStyleMode sel = selectedHolder[0];
            for (int i = 0; i < modes.length; i++) {
                boolean active = sel == modes[i];
                if (cards[i] != null) {
                    cards[i].setBackgroundResource(active
                            ? R.drawable.bg_ui_card_selected : R.drawable.bg_ui_card_normal);
                }
                if (checks[i] != null) {
                    checks[i].setVisibility(active ? View.VISIBLE : View.GONE);
                }
            }
        };

        renderSelection.run();

        for (int i = 0; i < modes.length; i++) {
            final UiStyleMode mode = modes[i];
            if (cards[i] != null) {
                cards[i].setOnClickListener(v -> {
                    selectedHolder[0] = mode;
                    renderSelection.run();
                    listener.onPreviewStyle(mode);
                });
            }
        }

        if (switchShowEqDeck != null) {
            switchShowEqDeck.setChecked(showEqDeck);
            switchShowEqDeck.setOnCheckedChangeListener((b, isChecked) ->
                    listener.onToggleShowEqDeck(isChecked));
        }

        // Panel opacity: persisted immediately and applied live to the
        // player panels behind this sheet (backgrounds only; text and
        // buttons stay solid) so the wallpaper shows through.
        SeekBar seekPanelOpacity = view.findViewById(R.id.seek_panel_opacity);
        TextView textPanelOpacityValue = view.findViewById(R.id.text_panel_opacity_value);
        if (seekPanelOpacity != null) {
            UiStylePreferences opacityPrefs = new UiStylePreferences(activity);
            int initialOpacity = opacityPrefs.getPanelOpacityPercent();
            seekPanelOpacity.setMax(80); // 20..100%
            seekPanelOpacity.setProgress(initialOpacity - 20);
            if (textPanelOpacityValue != null) {
                textPanelOpacityValue.setText(initialOpacity + "%");
            }
            seekPanelOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int percent = progress + 20;
                    opacityPrefs.setPanelOpacityPercent(percent);
                    if (textPanelOpacityValue != null) {
                        textPanelOpacityValue.setText(percent + "%");
                    }
                    PlayerUiStyleController.applyPanelOpacityToRoot(
                            activity.findViewById(R.id.root_scroll), percent);
                }

                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }

        if (btnAudioFx != null) {
            btnAudioFx.setOnClickListener(v -> {
                committed[0] = true;
                listener.onAssignStyle(selectedHolder[0]);
                dialog.dismiss();
                listener.onOpenAudioFxStudio();
            });
        }

        if (btnAssign != null) {
            btnAssign.setOnClickListener(v -> {
                committed[0] = true;
                listener.onAssignStyle(selectedHolder[0]);
                Toast.makeText(
                        activity,
                        activity.getString(R.string.ui_interface_assigned_toast,
                                activity.getString(selectedHolder[0].titleRes)),
                        Toast.LENGTH_SHORT
                ).show();
                dialog.dismiss();
            });
        }

        dialog.setOnDismissListener(d -> {
            if (!committed[0] && selectedHolder[0] != initialAssignedMode) {
                listener.onPreviewStyle(initialAssignedMode);
            }
        });

        dialog.show();
    }

    private static void applySwatch(View swatch, float density, int ringStart, int ringEnd, int centerColor) {
        if (swatch == null) return;
        GradientDrawable ring = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ringStart, ringEnd});
        ring.setShape(GradientDrawable.OVAL);
        GradientDrawable core = new GradientDrawable();
        core.setShape(GradientDrawable.OVAL);
        core.setColor(centerColor);
        LayerDrawable layer = new LayerDrawable(new Drawable[]{ring, core});
        int inset = Math.max(2, Math.round(3f * density));
        layer.setLayerInset(1, inset, inset, inset, inset);
        swatch.setBackground(layer);
    }
}
