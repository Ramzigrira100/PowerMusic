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
    PULSAR_STUDIO(
            "pulsar_studio",
            R.string.ui_style_pulsar_studio,
            R.string.ui_style_pulsar_studio_short,
            R.string.ui_style_pulsar_studio_desc,
            true
    ),
    ALA101_CONSOLE(
            "ala101_console",
            R.string.ui_style_ala101_console,
            R.string.ui_style_ala101_console_short,
            R.string.ui_style_ala101_console_desc,
            true
    ),
    AMBER_EMBER(
            "amber_ember",
            R.string.ui_style_amber_ember,
            R.string.ui_style_amber_ember_short,
            R.string.ui_style_amber_ember_desc,
            true
    ),
    MAGENTA_BIG_KNOB(
            "magenta_big_knob",
            R.string.ui_style_magenta_big_knob,
            R.string.ui_style_magenta_big_knob_short,
            R.string.ui_style_magenta_big_knob_desc,
            true
    ),
    MAGMA_TUBE_RACK(
            "magma_tube_rack",
            R.string.ui_style_magma_tube_rack,
            R.string.ui_style_magma_tube_rack_short,
            R.string.ui_style_magma_tube_rack_desc,
            true
    ),
    DATAMIND_GRANULAR(
            "datamind_granular",
            R.string.ui_style_datamind_granular,
            R.string.ui_style_datamind_granular_short,
            R.string.ui_style_datamind_granular_desc,
            true
    ),
    STANIC_BEAST(
            "stanic_beast",
            R.string.ui_style_stanic_beast,
            R.string.ui_style_stanic_beast_short,
            R.string.ui_style_stanic_beast_desc,
            true
    ),
    DARK_MINIMAL(
            "dark_minimal",
            R.string.ui_style_dark_minimal,
            R.string.ui_style_dark_minimal_short,
            R.string.ui_style_dark_minimal_desc,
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
    ACOUSTIC_WAVE(
            "acoustic_wave",
            R.string.ui_style_acoustic_wave,
            R.string.ui_style_acoustic_wave_short,
            R.string.ui_style_acoustic_wave_desc,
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

    private static final NeonPalette PALETTE_PULSAR_STUDIO = new NeonPalette(
            0xFFF5B73D, // primaryNeon (Pulsar studio gold)
            0xFFFFD166, // secondaryNeon (warm brass glow)
            0xFF9D6E1C, // tertiaryGlow (aged ochre)
            0xFF1A1510, // canvasStart (dark matte backing)
            0xFF12100E, // canvasCenter
            0xFF0B0A09, // canvasEnd
            0xF41E1C1A, // cardGlassStart
            0xF4161412, // cardGlassCenter
            0xF80D0C0B, // cardGlassEnd
            0xF0141311, // subCardFill
            0xCCF5B73D, // subCardStroke
            0xFFF5B73D, // playCenterStart
            0xFF6B470D  // playCenterEnd
    );

    private static final NeonPalette PALETTE_ALA101_CONSOLE = new NeonPalette(
            0xFF56C9E0, // primaryNeon (crisp cyan arc)
            0xFFE9C455, // secondaryNeon (amber calibration)
            0xFFE0524C, // tertiaryGlow (red overload zone)
            0xFF161C22, // canvasStart (subtle blue-teal console)
            0xFF11161C, // canvasCenter
            0xFF0C1015, // canvasEnd
            0xF41B222A, // cardGlassStart
            0xF4141920, // cardGlassCenter
            0xF80F1318, // cardGlassEnd
            0xEE13181F, // subCardFill
            0x9956C9E0, // subCardStroke
            0xFF3FAAC2, // playCenterStart
            0xFF132C37  // playCenterEnd
    );

    private static final NeonPalette PALETTE_AMBER_EMBER = new NeonPalette(
            0xFFFF6A1A, // primaryNeon (burnt amber LED)
            0xFFFFB02E, // secondaryNeon (warm glowing ember)
            0xFFE54D0D, // tertiaryGlow (deep furnace orange)
            0xFF1D2229, // canvasStart (matte slate surround)
            0xFF111317, // canvasCenter (obsidian chassis)
            0xFF0A0C10, // canvasEnd (deep recessed shadow)
            0xF41B1E24, // cardGlassStart (console face top)
            0xF414161B, // cardGlassCenter
            0xF80D0F13, // cardGlassEnd
            0xF0111318, // subCardFill
            0x99FF6A1A, // subCardStroke (amber hairline)
            0xFFFF7A26, // playCenterStart
            0xFF4A1A06  // playCenterEnd
    );

    private static final NeonPalette PALETTE_MAGENTA_BIG_KNOB = new NeonPalette(
            0xFFE62EE6, // primaryNeon (vivid neon magenta)
            0xFFFF66F4, // secondaryNeon (hot backlit pink)
            0xFF9E1AB8, // tertiaryGlow (deep electric violet)
            0xFF262528, // canvasStart (woven graphite)
            0xFF1E1D20, // canvasCenter
            0xFF151417, // canvasEnd
            0xF4252328, // cardGlassStart
            0xF41B191E, // cardGlassCenter
            0xF8121015, // cardGlassEnd
            0xEE18161B, // subCardFill
            0xAAE62EE6, // subCardStroke
            0xFFC218C2, // playCenterStart
            0xFF330833  // playCenterEnd
    );

    private static final NeonPalette PALETTE_MAGMA_TUBE_RACK = new NeonPalette(
            0xFFFFB347, // primaryNeon (incandescent amber filament)
            0xFFD92B2B, // secondaryNeon (magma crimson badge)
            0xFF8C5318, // tertiaryGlow (warm tube brass)
            0xFF1A1E26, // canvasStart (brushed steel top)
            0xFF14181F, // canvasCenter (charcoal rack steel)
            0xFF0B0E13, // canvasEnd (rack shadow)
            0xF4222730, // cardGlassStart
            0xF4161B23, // cardGlassCenter
            0xF80E1218, // cardGlassEnd
            0xEE141820, // subCardFill
            0x889BA4B0, // subCardStroke (machined steel bezel)
            0xFFD92B2B, // playCenterStart
            0xFF421010  // playCenterEnd
    );

    private static final NeonPalette PALETTE_DATAMIND_GRANULAR = new NeonPalette(
            0xFFC86DD7, // primaryNeon (violet lavender ring)
            0xFF7BE8D2, // secondaryNeon (mint cyan arc)
            0xFFF2C94C, // tertiaryGlow (warm yellow grain)
            0xFF181421, // canvasStart (obsidian violet)
            0xFF100D16, // canvasCenter
            0xFF09070D, // canvasEnd
            0xF41B1726, // cardGlassStart
            0xF413101B, // cardGlassCenter
            0xF80C0A11, // cardGlassEnd
            0xEE14111D, // subCardFill
            0x99C86DD7, // subCardStroke
            0xFFA64EC4, // playCenterStart
            0xFF281036  // playCenterEnd
    );

    private static final NeonPalette PALETTE_STANIC_BEAST = new NeonPalette(
            0xFF2EE6D6, // primaryNeon (electric sampler cyan)
            0xFFA855F7, // secondaryNeon (sequencer violet)
            0xFF4ADE80, // tertiaryGlow (active sync green)
            0xFF0E1118, // canvasStart (dark matrix deck)
            0xFF090B10, // canvasCenter
            0xFF06070B, // canvasEnd
            0xF4151A24, // cardGlassStart
            0xF40F131B, // cardGlassCenter
            0xF80A0D13, // cardGlassEnd
            0xEE10141D, // subCardFill
            0x992EE6D6, // subCardStroke
            0xFF2EE6D6, // playCenterStart
            0xFF1B3A4B  // playCenterEnd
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

    private static final NeonPalette PALETTE_ACOUSTIC_WAVE = new NeonPalette(
            0xFF38BDF8, // primaryNeon (Binaural electric cyan)
            0xFFEC4899, // secondaryNeon (Silk wave magenta)
            0xFFA855F7, // tertiaryGlow (Harmonic violet)
            0xFF060714, // canvasStart (Deep acoustic chamber)
            0xFF0A0A22, // canvasCenter
            0xFF03040C, // canvasEnd
            0xF00F142B, // cardGlassStart
            0xF00B0E22, // cardGlassCenter
            0xF6060816, // cardGlassEnd
            0xEE090C1E, // subCardFill
            0x9938BDF8, // subCardStroke
            0xFF38BDF8, // playCenterStart
            0xFFEC4899  // playCenterEnd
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
        return this == POWER_3D || this == DARK_MINIMAL;
    }

    public boolean is3dGlassStyle() {
        return this == POWER_3D || this == NEON_WAVE_V2;
    }

    public boolean isProThemeSkin() {
        return this == NEON_WAVE_V2
                || this == POWER_3D
                || this == PULSAR_STUDIO
                || this == ALA101_CONSOLE
                || this == AMBER_EMBER
                || this == MAGENTA_BIG_KNOB
                || this == MAGMA_TUBE_RACK
                || this == DATAMIND_GRANULAR
                || this == STANIC_BEAST
                || this == ACOUSTIC_WAVE
                || this == DARK_MINIMAL;
    }

    public NeonPalette getSignaturePalette() {
        switch (this) {
            case NEON_WAVE_V2: return PALETTE_NEON_WAVE_V2;
            case POWER_3D: return PALETTE_POWER_3D;
            case PULSAR_STUDIO: return PALETTE_PULSAR_STUDIO;
            case ALA101_CONSOLE: return PALETTE_ALA101_CONSOLE;
            case AMBER_EMBER: return PALETTE_AMBER_EMBER;
            case MAGENTA_BIG_KNOB: return PALETTE_MAGENTA_BIG_KNOB;
            case MAGMA_TUBE_RACK: return PALETTE_MAGMA_TUBE_RACK;
            case DATAMIND_GRANULAR: return PALETTE_DATAMIND_GRANULAR;
            case STANIC_BEAST: return PALETTE_STANIC_BEAST;
            case ACOUSTIC_WAVE: return PALETTE_ACOUSTIC_WAVE;
            case DARK_MINIMAL: return PALETTE_DARK_MINIMAL;
            default: return NeonPalette.DEFAULT;
        }
    }

    public static UiStyleMode fromKey(String key) {
        if (key == null) return NEON_WAVE_V2;
        String normalized = key.trim();
        if (normalized.isEmpty()) return NEON_WAVE_V2;
        for (UiStyleMode mode : values()) {
            if (mode.key.equalsIgnoreCase(normalized) || mode.name().equalsIgnoreCase(normalized)) {
                return mode;
            }
        }
        // Safe migration fallback for any previously saved retired skin
        return NEON_WAVE_V2;
    }
}
