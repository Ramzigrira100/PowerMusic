package com.powermusic.ui.theme;

import androidx.annotation.StringRes;
import com.powermusic.R;

public enum UiStyleMode {
    NEON_WAVE_V2(
            "neon_wave_v2",
            R.string.ui_style_neon_wave_v2,
            R.string.ui_style_neon_wave_v2_short,
            R.string.ui_style_neon_wave_v2_desc,
            true
    ),
    POWER_3D(
            "power_3d",
            R.string.ui_style_power_3d,
            R.string.ui_style_power_3d_short,
            R.string.ui_style_power_3d_desc,
            true
    ),
    NEON_COSMIC(
            "neon_cosmic",
            R.string.ui_style_neon_cosmic,
            R.string.ui_style_neon_cosmic_short,
            R.string.ui_style_neon_cosmic_desc,
            true
    ),
    FLOATING_MINI(
            "floating_mini",
            R.string.ui_style_floating_mini,
            R.string.ui_style_floating_mini_short,
            R.string.ui_style_floating_mini_desc,
            true
    ),
    RETRO_VINYL(
            "retro_vinyl",
            R.string.ui_style_retro_vinyl,
            R.string.ui_style_retro_vinyl_short,
            R.string.ui_style_retro_vinyl_desc,
            false
    ),
    LIQUID_GLASS(
            "liquid_glass",
            R.string.ui_style_liquid_glass,
            R.string.ui_style_liquid_glass_short,
            R.string.ui_style_liquid_glass_desc,
            false
    ),
    INDUSTRIAL_STEEL(
            "industrial_steel",
            R.string.ui_style_industrial_steel,
            R.string.ui_style_industrial_steel_short,
            R.string.ui_style_industrial_steel_desc,
            true
    ),
    RED_HELL(
            "red_hell",
            R.string.ui_style_red_hell,
            R.string.ui_style_red_hell_short,
            R.string.ui_style_red_hell_desc,
            true
    ),
    CYBERPUNK_NEON(
            "cyberpunk_neon",
            R.string.ui_style_cyberpunk_neon,
            R.string.ui_style_cyberpunk_neon_short,
            R.string.ui_style_cyberpunk_neon_desc,
            true
    ),
    STUDIO_MASTER(
            "studio_master",
            R.string.ui_style_studio_master,
            R.string.ui_style_studio_master_short,
            R.string.ui_style_studio_master_desc,
            true
    ),
    LUXURY_GOLD(
            "luxury_gold",
            R.string.ui_style_luxury_gold,
            R.string.ui_style_luxury_gold_short,
            R.string.ui_style_luxury_gold_desc,
            true
    ),
    DARK_MINIMAL(
            "dark_minimal",
            R.string.ui_style_dark_minimal,
            R.string.ui_style_dark_minimal_short,
            R.string.ui_style_dark_minimal_desc,
            true
    );

    public final String key;
    @StringRes public final int titleRes;
    @StringRes public final int shortBadgeRes;
    @StringRes public final int descRes;
    public final boolean isDarkCanvas;

    private static final NeonPalette PALETTE_NEON_WAVE_V2 = new NeonPalette(
            0xFF35E0FF, // primaryNeon (Cyan)
            0xFFFF4FD8, // secondaryNeon (Pink)
            0xFF9B6BFF, // tertiaryGlow (Purple)
            0xFF05060B, // canvasStart (Deep Space Dark)
            0xFF05060B, // canvasCenter
            0xFF05060B, // canvasEnd
            0xFF28303C, // cardGlassStart (Panel2 bevel top)
            0xFF212934, // cardGlassCenter
            0xFF1B222C, // cardGlassEnd (Panel bottom)
            0xFF1B222C, // subCardFill
            0xAA35E0FF, // subCardStroke
            0xFF35E0FF, // playCenterStart
            0xFFFF4FD8  // playCenterEnd
    );

    private static final NeonPalette PALETTE_POWER_3D = new NeonPalette(
            0xFF35E0FF, // primaryNeon (NeonWave Cyan)
            0xFFFF4FD8, // secondaryNeon (NeonWave Pink)
            0xFF9B6BFF, // tertiaryGlow (NeonWave Purple)
            0xFF0D1117, // canvasStart (Cyber Bg)
            0xFF0D1117, // canvasCenter
            0xFF0A0E14, // canvasEnd
            0xFF28303C, // cardGlassStart (Panel2 top)
            0xFF212934, // cardGlassCenter
            0xFF1B222C, // cardGlassEnd (Panel bottom)
            0xFF1B222C, // subCardFill
            0xAA35E0FF, // subCardStroke
            0xFF28303C, // playCenterStart (Panel2 dome)
            0xFF1B222C  // playCenterEnd (Panel dome)
    );

    private static final NeonPalette PALETTE_INDUSTRIAL_STEEL = new NeonPalette(
            0xFFF59E0B, // primaryNeon (warm amber LED)
            0xFFFBBF24, // secondaryNeon (bright gold amber)
            0xFFD97706, // tertiaryGlow (copper bronze)
            0xFF1D130B, // canvasStart (dark walnut edge)
            0xFF13161A, // canvasCenter (gunmetal slate)
            0xFF0A0C0F, // canvasEnd (deep steel shadow)
            0xF2262B31, // cardGlassStart (brushed steel top)
            0xF21A1E24, // cardGlassCenter
            0xF5111418, // cardGlassEnd
            0xEB191D23, // subCardFill
            0xCC5A636E, // subCardStroke (machined steel bezel)
            0xFFD97706, // playCenterStart
            0xFF78350F  // playCenterEnd
    );

    private static final NeonPalette PALETTE_RED_HELL = new NeonPalette(
            0xFFEF4444, // primaryNeon (inferno crimson)
            0xFFF97316, // secondaryNeon (flame orange)
            0xFFFBBF24, // tertiaryGlow (molten ember)
            0xFF140303, // canvasStart
            0xFF0B0202, // canvasCenter
            0xFF040101, // canvasEnd
            0xF2160405, // cardGlassStart
            0xF20D0203, // cardGlassCenter
            0xF5070101, // cardGlassEnd
            0xEB120304, // subCardFill
            0xCCEF4444, // subCardStroke
            0xFFDC2626, // playCenterStart
            0xFF450A0A  // playCenterEnd
    );

    private static final NeonPalette PALETTE_CYBERPUNK_NEON = new NeonPalette(
            0xFFFF2EF5, // primaryNeon (hot cyber magenta)
            0xFF00F0FF, // secondaryNeon (electric cyan)
            0xFF8B5CF6, // tertiaryGlow (hyper violet)
            0xFF090418, // canvasStart
            0xFF060312, // canvasCenter
            0xFF030109, // canvasEnd
            0xF00B081B, // cardGlassStart
            0xF0070512, // cardGlassCenter
            0xF404020B, // cardGlassEnd
            0xE80A0618, // subCardFill
            0xCC00F0FF, // subCardStroke
            0xFFBE185D, // playCenterStart
            0xFF4C0549  // playCenterEnd
    );

    private static final NeonPalette PALETTE_STUDIO_MASTER = new NeonPalette(
            0xFFD4AF37, // primaryNeon (champagne gold)
            0xFFF1F5F9, // secondaryNeon (brushed silver)
            0xFFB45309, // tertiaryGlow (warm copper)
            0xFF1A1E24, // canvasStart
            0xFF13161B, // canvasCenter
            0xFF0B0D11, // canvasEnd
            0xF21D2229, // cardGlassStart
            0xF214181E, // cardGlassCenter
            0xF50E1115, // cardGlassEnd
            0xEB151920, // subCardFill
            0xB8D4AF37, // subCardStroke
            0xFFC59B27, // playCenterStart
            0xFF6B5311  // playCenterEnd
    );

    private static final NeonPalette PALETTE_LUXURY_GOLD = new NeonPalette(
            0xFFF5D061, // primaryNeon (24K bright gold)
            0xFFD4AF37, // secondaryNeon (antique 24K gold)
            0xFFB48811, // tertiaryGlow (rich bronze gold)
            0xFF0B0904, // canvasStart
            0xFF060502, // canvasCenter
            0xFF030201, // canvasEnd
            0xF50F0C06, // cardGlassStart
            0xF5090703, // cardGlassCenter
            0xF8050402, // cardGlassEnd
            0xEE0B0904, // subCardFill
            0xCCD4AF37, // subCardStroke
            0xFFD4AF37, // playCenterStart
            0xFF71540B  // playCenterEnd
    );

    private static final NeonPalette PALETTE_DARK_MINIMAL = new NeonPalette(
            0xFFF8FAFC, // primaryNeon (crisp pure white)
            0xFFE2E8F0, // secondaryNeon (silver)
            0xFF94A3B8, // tertiaryGlow (slate)
            0xFF000000, // canvasStart (OLED pure black)
            0xFF000000, // canvasCenter
            0xFF000000, // canvasEnd
            0xFF060608, // cardGlassStart
            0xFF020203, // cardGlassCenter
            0xFF000000, // cardGlassEnd
            0xFA050507, // subCardFill
            0x7AE2E8F0, // subCardStroke (crisp hairline)
            0xFF18181B, // playCenterStart
            0xFF09090B  // playCenterEnd
    );

    UiStyleMode(String key, @StringRes int titleRes, @StringRes int shortBadgeRes,
                @StringRes int descRes, boolean isDarkCanvas) {
        this.key = key;
        this.titleRes = titleRes;
        this.shortBadgeRes = shortBadgeRes;
        this.descRes = descRes;
        this.isDarkCanvas = isDarkCanvas;
    }

    public boolean usesHeroPlayerStage() {
        return this == NEON_COSMIC || (isProThemeSkin() && this != INDUSTRIAL_STEEL && this != NEON_WAVE_V2);
    }

    public boolean is3dGlassStyle() {
        return this == NEON_COSMIC || this == POWER_3D || this == NEON_WAVE_V2;
    }

    public boolean isProThemeSkin() {
        return this == NEON_WAVE_V2
                || this == POWER_3D
                || this == INDUSTRIAL_STEEL
                || this == RED_HELL
                || this == CYBERPUNK_NEON
                || this == STUDIO_MASTER
                || this == LUXURY_GOLD
                || this == DARK_MINIMAL;
    }

    public NeonPalette getSignaturePalette() {
        switch (this) {
            case NEON_WAVE_V2: return PALETTE_NEON_WAVE_V2;
            case POWER_3D: return PALETTE_POWER_3D;
            case INDUSTRIAL_STEEL: return PALETTE_INDUSTRIAL_STEEL;
            case RED_HELL: return PALETTE_RED_HELL;
            case CYBERPUNK_NEON: return PALETTE_CYBERPUNK_NEON;
            case STUDIO_MASTER: return PALETTE_STUDIO_MASTER;
            case LUXURY_GOLD: return PALETTE_LUXURY_GOLD;
            case DARK_MINIMAL: return PALETTE_DARK_MINIMAL;
            default: return NeonPalette.DEFAULT;
        }
    }

    public static UiStyleMode fromKey(String key) {
        if (key == null) return NEON_COSMIC;
        String normalized = key.trim();
        if (normalized.isEmpty()) return NEON_COSMIC;
        for (UiStyleMode mode : values()) {
            if (mode.key.equalsIgnoreCase(normalized) || mode.name().equalsIgnoreCase(normalized)) {
                return mode;
            }
        }
        return NEON_COSMIC;
    }
}
