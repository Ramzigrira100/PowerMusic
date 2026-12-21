package com.powermusic.ui.theme;

import android.graphics.Color;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure Java Visual Display Optimizer ("محسن العرض المرئي"):
 * Applies 4K contrast sharpness, HDR saturation punch, OLED Pure Pitch Black canvas,
 * Cinema Eye-Care blue attenuation, neon glow scaling, and 60/120Hz frame pacing.
 */
public final class VisualDisplayOptimizer {

    private VisualDisplayOptimizer() {}

    @NonNull
    public static NeonPalette transformPalette(
            @Nullable NeonPalette source,
            @NonNull UiStylePreferences.DisplayPreset preset,
            boolean oledPureBlack,
            int sharpnessPercent,
            int glowPercent,
            boolean optimizerEnabled) {
        NeonPalette base = source != null ? source : NeonPalette.DEFAULT;
        if (!optimizerEnabled) {
            return base;
        }

        int primary = base.primaryNeon;
        int secondary = base.secondaryNeon;
        int tertiary = base.tertiaryGlow;
        int cStart = base.canvasStart;
        int cCenter = base.canvasCenter;
        int cEnd = base.canvasEnd;
        int gStart = base.cardGlassStart;
        int gCenter = base.cardGlassCenter;
        int gEnd = base.cardGlassEnd;
        int subFill = base.subCardFill;
        int subStroke = base.subCardStroke;
        int playStart = base.playCenterStart;
        int playEnd = base.playCenterEnd;

        float sharpRatio = Math.max(0f, Math.min(1f, sharpnessPercent / 100f));
        float glowRatio = Math.max(0.25f, Math.min(1.50f, glowPercent / 100f));

        switch (preset) {
            case HDR_NEON_VIVID:
                primary = boostVibrance(primary, 0.18f, 0.10f);
                secondary = boostVibrance(secondary, 0.18f, 0.10f);
                tertiary = boostVibrance(tertiary, 0.16f, 0.08f);
                subStroke = NeonPalette.withAlpha(primary, Math.min(255, Math.round(135 * glowRatio)));
                break;

            case OLED_PURE_DARK:
                cStart = 0xFF000000;
                cCenter = 0xFF010104;
                cEnd = 0xFF000000;
                gStart = 0xF206060C;
                gCenter = 0xF2030308;
                gEnd = 0xF5000000;
                subFill = 0xEB05050B;
                subStroke = NeonPalette.withAlpha(secondary, Math.min(240, Math.round(115 * glowRatio)));
                break;

            case CINEMA_EYE_CARE:
                primary = warmEyeCareTint(primary, 0.22f);
                secondary = warmEyeCareTint(secondary, 0.28f);
                tertiary = warmEyeCareTint(tertiary, 0.24f);
                cStart = NeonPalette.lerpColor(cStart, 0xFF140D08, 0.35f);
                cCenter = NeonPalette.lerpColor(cCenter, 0xFF0E0906, 0.35f);
                cEnd = NeonPalette.lerpColor(cEnd, 0xFF070403, 0.35f);
                break;

            case ULTRA_4K_CRISP:
            default:
                //Crisper highlight separation & micro-contrast stroke definition
                primary = NeonPalette.lerpColor(primary, Color.WHITE, sharpRatio * 0.14f);
                secondary = NeonPalette.lerpColor(secondary, Color.WHITE, sharpRatio * 0.12f);
                int sharpStrokeAlpha = Math.max(60, Math.min(255, Math.round((85 + sharpRatio * 105f) * glowRatio)));
                subStroke = NeonPalette.withAlpha(NeonPalette.lerpColor(subStroke, secondary, 0.45f), sharpStrokeAlpha);
                break;
        }

        if (oledPureBlack && preset != UiStylePreferences.DisplayPreset.OLED_PURE_DARK) {
            cStart = 0xFF000000;
            cCenter = 0xFF020206;
            cEnd = 0xFF000000;
            gStart = 0xED070710;
            gCenter = 0xF004040A;
            gEnd = 0xF4000000;
            subFill = 0xE605050C;
        }

        // Apply Neon Glow Intensity scaling on stroke & glow highlights
        if (glowRatio < 0.99f || glowRatio > 1.01f) {
            int curAlpha = Color.alpha(subStroke);
            int scaledAlpha = Math.max(28, Math.min(255, Math.round(curAlpha * glowRatio)));
            subStroke = NeonPalette.withAlpha(subStroke, scaledAlpha);
        }

        return new NeonPalette(
                primary,
                secondary,
                tertiary,
                cStart,
                cCenter,
                cEnd,
                gStart,
                gCenter,
                gEnd,
                subFill,
                subStroke,
                playStart,
                playEnd
        );
    }

    public static int computeEffectiveTargetFps(int refreshRateMode, int adaptiveFps, int panelRefreshHz) {
        // Visual meters/animations are capped at 60fps: postDelayed-driven
        // 90-120fps loops are not vsync-aligned, so they mostly burn CPU/GPU
        // and battery without visible benefit. Ballistics are time-based, so
        // response speed is unchanged at 60fps.
        if (refreshRateMode == 1 || refreshRateMode == 2) {
            return 60;
        }
        return Math.max(18, Math.min(60, adaptiveFps));
    }

    private static int boostVibrance(int argb, float satBoost, float valBoost) {
        float[] hsv = new float[3];
        Color.colorToHSV(argb, hsv);
        hsv[1] = Math.max(0f, Math.min(1f, hsv[1] + satBoost));
        hsv[2] = Math.max(0f, Math.min(1f, hsv[2] + valBoost));
        return Color.HSVToColor(Color.alpha(argb), hsv);
    }

    private static int warmEyeCareTint(int argb, float warmth) {
        int a = Color.alpha(argb);
        int r = Math.min(255, Math.round(Color.red(argb) * (1f + warmth * 0.08f)));
        int g = Color.green(argb);
        int b = Math.max(0, Math.round(Color.blue(argb) * (1f - warmth * 0.52f)));
        return Color.argb(a, r, g, b);
    }
}
