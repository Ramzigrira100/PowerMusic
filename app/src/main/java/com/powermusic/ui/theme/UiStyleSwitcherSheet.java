package com.powermusic.ui.theme;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;
import com.powermusic.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

public final class UiStyleSwitcherSheet {

    public interface OnStudioActionListener {
        void onPreviewStyle(UiStyleMode mode);
        void onAssignStyle(UiStyleMode mode);
        void onToggleFloatingCollapsed(boolean collapsed);
        void onToggleShowEqDeck(boolean showEq);
        void onOpenAudioFxStudio();
    }

    private UiStyleSwitcherSheet() {}

    public static void show(
            Activity activity,
            UiStyleMode initialAssignedMode,
            boolean floatingCollapsed,
            boolean showEqDeck,
            OnStudioActionListener listener) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity, R.style.NeonBottomSheetTheme);
        View view = activity.getLayoutInflater().inflate(R.layout.dialog_ui_switcher, null);
        dialog.setContentView(view);

        float density = activity.getResources().getDisplayMetrics().density;

        View cardNeonWaveV2 = view.findViewById(R.id.ui_card_neon_wave_v2);
        View cardPower3d = view.findViewById(R.id.ui_card_power_3d);
        View cardSteel = view.findViewById(R.id.ui_card_industrial_steel);
        View cardRedHell = view.findViewById(R.id.ui_card_red_hell);
        View cardCyber = view.findViewById(R.id.ui_card_cyberpunk);
        View cardMaster = view.findViewById(R.id.ui_card_studio_master);
        View cardGold = view.findViewById(R.id.ui_card_luxury_gold);
        View cardMinimal = view.findViewById(R.id.ui_card_dark_minimal);
        View cardNeon = view.findViewById(R.id.ui_card_neon);
        View cardFloating = view.findViewById(R.id.ui_card_floating);
        View cardRetro = view.findViewById(R.id.ui_card_retro);
        View cardLiquid = view.findViewById(R.id.ui_card_liquid);

        applySwatch(view.findViewById(R.id.ui_swatch_neon_wave_v2), density, 0xFF35E0FF, 0xFFFF4FD8, 0xFF05060B);
        applySwatch(view.findViewById(R.id.ui_swatch_power_3d), density, 0xFF22D3EE, 0xFFEC4899, 0xFF0F1629);
        applySwatch(view.findViewById(R.id.ui_swatch_neon), density, 0xFF22D3EE, 0xFFF43F9E, 0xFF171E38);
        applySwatch(view.findViewById(R.id.ui_swatch_industrial_steel), density, 0xFFF59E0B, 0xFFD97706, 0xFF262B31);
        applySwatch(view.findViewById(R.id.ui_swatch_red_hell), density, 0xFFEF4444, 0xFFF97316, 0xFF160405);
        applySwatch(view.findViewById(R.id.ui_swatch_cyberpunk), density, 0xFF00F0FF, 0xFFFF2EF5, 0xFF0A0618);
        applySwatch(view.findViewById(R.id.ui_swatch_studio_master), density, 0xFFD4AF37, 0xFF94A3B8, 0xFF1A1E24);
        applySwatch(view.findViewById(R.id.ui_swatch_luxury_gold), density, 0xFFF5D061, 0xFFB48811, 0xFF090703);
        applySwatch(view.findViewById(R.id.ui_swatch_dark_minimal), density, 0xFFF8FAFC, 0xFF64748B, 0xFF000000);

        ImageView checkNeonWaveV2 = view.findViewById(R.id.ui_check_neon_wave_v2);
        ImageView checkPower3d = view.findViewById(R.id.ui_check_power_3d);
        ImageView checkSteel = view.findViewById(R.id.ui_check_industrial_steel);
        ImageView checkRedHell = view.findViewById(R.id.ui_check_red_hell);
        ImageView checkCyber = view.findViewById(R.id.ui_check_cyberpunk);
        ImageView checkMaster = view.findViewById(R.id.ui_check_studio_master);
        ImageView checkGold = view.findViewById(R.id.ui_check_luxury_gold);
        ImageView checkMinimal = view.findViewById(R.id.ui_check_dark_minimal);
        ImageView checkNeon = view.findViewById(R.id.ui_check_neon);
        ImageView checkFloating = view.findViewById(R.id.ui_check_floating);
        ImageView checkRetro = view.findViewById(R.id.ui_check_retro);
        ImageView checkLiquid = view.findViewById(R.id.ui_check_liquid);

        View rowFloatingToggle = view.findViewById(R.id.row_toggle_floating_mini);
        MaterialSwitch switchFloatingCollapsed = view.findViewById(R.id.switch_floating_collapsed);
        MaterialSwitch switchShowEqDeck = view.findViewById(R.id.switch_show_eq_deck);
        MaterialButton btnAudioFx = view.findViewById(R.id.btn_open_audio_studio);
        MaterialButton btnAssign = view.findViewById(R.id.btn_assign_ui_style);

        final UiStyleMode[] selectedHolder = {initialAssignedMode != null ? initialAssignedMode : UiStyleMode.NEON_WAVE_V2};
        final boolean[] committed = {false};

        View[] cards = {
                cardNeonWaveV2, cardPower3d, cardNeon, cardSteel, cardRedHell, cardCyber, cardMaster, cardGold, cardMinimal,
                cardFloating, cardRetro, cardLiquid
        };
        ImageView[] checks = {
                checkNeonWaveV2, checkPower3d, checkNeon, checkSteel, checkRedHell, checkCyber, checkMaster, checkGold, checkMinimal,
                checkFloating, checkRetro, checkLiquid
        };
        UiStyleMode[] modes = {
                UiStyleMode.NEON_WAVE_V2,
                UiStyleMode.POWER_3D,
                UiStyleMode.NEON_COSMIC,
                UiStyleMode.INDUSTRIAL_STEEL,
                UiStyleMode.RED_HELL,
                UiStyleMode.CYBERPUNK_NEON,
                UiStyleMode.STUDIO_MASTER,
                UiStyleMode.LUXURY_GOLD,
                UiStyleMode.DARK_MINIMAL,
                UiStyleMode.FLOATING_MINI,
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
            if (rowFloatingToggle != null) {
                rowFloatingToggle.setVisibility(sel == UiStyleMode.FLOATING_MINI ? View.VISIBLE : View.GONE);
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

        if (switchFloatingCollapsed != null) {
            switchFloatingCollapsed.setChecked(floatingCollapsed);
            switchFloatingCollapsed.setOnCheckedChangeListener((b, isChecked) ->
                    listener.onToggleFloatingCollapsed(isChecked));
        }

        if (switchShowEqDeck != null) {
            switchShowEqDeck.setChecked(showEqDeck);
            switchShowEqDeck.setOnCheckedChangeListener((b, isChecked) ->
                    listener.onToggleShowEqDeck(isChecked));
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
