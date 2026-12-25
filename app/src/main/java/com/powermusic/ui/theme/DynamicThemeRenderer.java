package com.powermusic.ui.theme;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.materialswitch.MaterialSwitch;

public final class DynamicThemeRenderer {

    private DynamicThemeRenderer() {}

    // Panel opacity (20..100%): alpha applied to card/panel backgrounds
    // only, so the skin wallpaper shows through. Text and buttons are
    // never faded. Persisted via UiStylePreferences; cached here so any
    // caller (controller or MainActivity) gets the same value.
    private static int panelOpacityPercent = 100;
    private static boolean panelOpacityLoaded = false;

    public static void setPanelOpacityPercent(int percent) {
        panelOpacityPercent = Math.max(20, Math.min(100, percent));
        panelOpacityLoaded = true;
    }

    public static int getPanelOpacityPercent(@Nullable Context context) {
        if (!panelOpacityLoaded && context != null) {
            panelOpacityPercent = new UiStylePreferences(context).getPanelOpacityPercent();
            panelOpacityLoaded = true;
        }
        return panelOpacityPercent;
    }

    /** 0..255 background alpha for the current panel opacity. */
    public static int panelAlpha(@Nullable Context context) {
        return Math.round(getPanelOpacityPercent(context) * 255f / 100f);
    }

    private static void applyPanelAlpha(View view) {
        if (view == null || view.getBackground() == null) return;
        Drawable bg = view.getBackground().mutate();
        if (bg != view.getBackground()) view.setBackground(bg);
        bg.setAlpha(panelAlpha(view.getContext()));
    }

    public static void applyCosmicCanvas(View target, NeonPalette palette, float density) {
        applyCosmicCanvas(target, palette, density, UiStyleMode.NEON_WAVE_V2);
    }

    /**
     * The skin wallpaper (skin_wallpaper_bg + scrim) sits behind the
     * scroll root in every style, dark ones included. The canvas must
     * therefore stay transparent: an opaque palette gradient here would
     * hide the wallpaper completely, whoever calls this. Palette tint
     * comes from the wallpaper scrim and the cards, not from an opaque
     * root background.
     */
    public static void applyCosmicCanvas(
            View target,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (target == null) return;
        target.setTag(com.powermusic.R.id.root_scroll, null);
        if (target.getBackground() != null) {
            target.setBackgroundColor(Color.TRANSPARENT);
        }
    }

    public static void applyHeroCard(View card, NeonPalette palette, float density) {
        applyHeroCard(card, palette, density, UiStyleMode.NEON_WAVE_V2);
    }

    public static void applyHeroCard(
            View card,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (card == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;

        LayerDrawable layer;
        if (card.getTag() instanceof LayerDrawable && ((LayerDrawable) card.getTag()).getNumberOfLayers() >= 2) {
            layer = (LayerDrawable) card.getTag();
        } else {
            GradientDrawable border = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.primaryNeon, palette.tertiaryGlow, palette.secondaryNeon});
            border.setCornerRadius(28f * density);
            border.setDither(true);

            GradientDrawable fill = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.cardGlassStart, palette.cardGlassCenter, palette.cardGlassEnd});
            fill.setCornerRadius(26.5f * density);
            fill.setDither(true);

            GradientDrawable topSpecular = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x26BAE6FD, 0x06A855F7, 0x00000000});
            topSpecular.setCornerRadius(26.5f * density);
            topSpecular.setDither(true);

            layer = new LayerDrawable(new Drawable[]{border, fill, topSpecular});
            int inset = Math.max(1, Math.round(1.5f * density));
            layer.setLayerInset(1, inset, inset, inset, inset);
            layer.setLayerInset(2, inset, inset, inset, inset);
            card.setTag(layer);
            card.setBackground(layer);
        }
        if (card.getBackground() != layer) card.setBackground(layer);

        GradientDrawable border = (GradientDrawable) layer.getDrawable(0);
        GradientDrawable fill = (GradientDrawable) layer.getDrawable(1);
        GradientDrawable topSpecular = layer.getNumberOfLayers() > 2 && layer.getDrawable(2) instanceof GradientDrawable
                ? (GradientDrawable) layer.getDrawable(2) : null;

        if (safeMode == UiStyleMode.AMBER_EMBER) {
            border.setCornerRadius(18f * density);
            fill.setCornerRadius(16.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            border.setColors(new int[]{0xFF343B46, 0xFF1F242C, 0xFF422719});
            fill.setColors(new int[]{0xFF1A1E24, 0xFF12151A, 0xFF0E1014});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            border.setCornerRadius(18f * density);
            fill.setCornerRadius(16.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            border.setColors(new int[]{0xFF4A4250, 0xFF2B2530, 0xFF6B226B});
            fill.setColors(new int[]{0xFF252129, 0xFF1C1920, 0xFF141118});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.MAGMA_TUBE_RACK) {
            border.setCornerRadius(14f * density);
            fill.setCornerRadius(12.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            border.setColors(new int[]{0xFF6A7382, 0xFF2A313D, 0xFF555D6B});
            fill.setColors(new int[]{0xFF1A202B, 0xFF12161E, 0xFF0C0F16});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.DARK_MINIMAL) {
            border.setCornerRadius(22f * density);
            fill.setCornerRadius(21f * density);
            border.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            border.setColors(new int[]{0x8AE2E8F0, 0x4464748B, 0x7AE2E8F0});
            fill.setColors(new int[]{0xFF060608, 0xFF020203, 0xFF000000});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.POWER_3D) {
            border.setCornerRadius(26f * density);
            fill.setCornerRadius(24.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            border.setColors(new int[]{0xCC35E0FF, 0xCC9B6BFF, 0xCCFF4FD8});
            fill.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            fill.setColors(new int[]{palette.cardGlassStart, palette.cardGlassCenter, palette.cardGlassEnd});
            if (topSpecular != null) {
                topSpecular.setCornerRadius(24.5f * density);
                topSpecular.setColors(new int[]{0x40FFFFFF, 0x0AFFFFFF, 0x00000000});
                topSpecular.setAlpha(255);
            }
        } else {
            border.setCornerRadius(28f * density);
            fill.setCornerRadius(26.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TL_BR);
            border.setColors(new int[]{
                    NeonPalette.withAlpha(palette.secondaryNeon, 0xDE),
                    NeonPalette.withAlpha(palette.tertiaryGlow, 0xD6),
                    NeonPalette.withAlpha(palette.primaryNeon, 0xDE)
            });
            fill.setOrientation(GradientDrawable.Orientation.TL_BR);
            fill.setColors(new int[]{palette.cardGlassStart, palette.cardGlassCenter, palette.cardGlassEnd});
            if (topSpecular != null) {
                topSpecular.setCornerRadius(26.5f * density);
                topSpecular.setColors(new int[]{0x26BAE6FD, 0x06A855F7, 0x00000000});
                topSpecular.setAlpha(255);
            }
        }
        applyPanelAlpha(card);
    }

    public static void applySubCard(View card, NeonPalette palette, float density) {
        applySubCard(card, palette, density, UiStyleMode.NEON_WAVE_V2);
    }

    public static void applySubCard(
            View card,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (card == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;

        if (safeMode == UiStyleMode.AMBER_EMBER) {
            if (!safeMode.name().equals(card.getTag()) || card.getBackground() == null) {
                card.setTag(safeMode.name());
                card.setBackground(HardwareFaceplateDrawables.createAmberChassisPlate(density));
            }
            applyPanelAlpha(card);
            return;
        }
        if (safeMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            if (!safeMode.name().equals(card.getTag()) || card.getBackground() == null) {
                card.setTag(safeMode.name());
                card.setBackground(HardwareFaceplateDrawables.createWovenGraphitePlate(density));
            }
            applyPanelAlpha(card);
            return;
        }
        if (safeMode == UiStyleMode.MAGMA_TUBE_RACK) {
            if (!safeMode.name().equals(card.getTag()) || card.getBackground() == null) {
                card.setTag(safeMode.name());
                card.setBackground(HardwareFaceplateDrawables.createBrushedMagmaSteelPlate(density));
            }
            applyPanelAlpha(card);
            return;
        }

        if (safeMode.is3dGlassStyle()) {
            LayerDrawable layer;
            if (card.getTag() instanceof LayerDrawable && ((LayerDrawable) card.getTag()).getNumberOfLayers() >= 2) {
                layer = (LayerDrawable) card.getTag();
            } else {
                GradientDrawable rim = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{
                                NeonPalette.withAlpha(palette.secondaryNeon, 0x88),
                                NeonPalette.withAlpha(palette.tertiaryGlow, 0x78),
                                NeonPalette.withAlpha(palette.primaryNeon, 0x88)
                        });
                rim.setCornerRadius(20f * density);
                rim.setDither(true);

                GradientDrawable body = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0xEE1B2240, palette.subCardFill, 0xF50D1022});
                body.setCornerRadius(18.8f * density);
                body.setDither(true);

                GradientDrawable topSheen = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x1EBAE6FD, 0x00000000});
                topSheen.setCornerRadius(18.8f * density);
                topSheen.setDither(true);

                layer = new LayerDrawable(new Drawable[]{rim, body, topSheen});
                int inset = Math.max(1, Math.round(1.2f * density));
                layer.setLayerInset(1, inset, inset, inset, inset);
                layer.setLayerInset(2, inset, inset, inset, inset);
                card.setTag(layer);
                card.setBackground(layer);
            }
            if (layer.getDrawable(0) instanceof GradientDrawable) {
                GradientDrawable rimDrawable = (GradientDrawable) layer.getDrawable(0);
                if (safeMode == UiStyleMode.POWER_3D || safeMode == UiStyleMode.NEON_WAVE_V2) {
                    rimDrawable.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                    rimDrawable.setColors(new int[]{0x48FFFFFF, 0x2235E0FF, 0x14FFFFFF});
                } else {
                    rimDrawable.setOrientation(GradientDrawable.Orientation.TL_BR);
                    rimDrawable.setColors(new int[]{
                            NeonPalette.withAlpha(palette.secondaryNeon, 0x88),
                            NeonPalette.withAlpha(palette.tertiaryGlow, 0x78),
                            NeonPalette.withAlpha(palette.primaryNeon, 0x88)
                    });
                }
            }
            if (layer.getDrawable(1) instanceof GradientDrawable) {
                GradientDrawable bodyDrawable = (GradientDrawable) layer.getDrawable(1);
                if (safeMode == UiStyleMode.POWER_3D || safeMode == UiStyleMode.NEON_WAVE_V2) {
                    bodyDrawable.setColors(new int[]{0xFF28303C, 0xFF212934, 0xFF1B222C});
                } else {
                    bodyDrawable.setColors(new int[]{
                            NeonPalette.lerpColor(palette.cardGlassStart, 0xFF1B2240, 0.45f),
                            palette.subCardFill,
                            0xF50D1022
                    });
                }
            }
            if (layer.getNumberOfLayers() > 2 && layer.getDrawable(2) instanceof GradientDrawable) {
                ((GradientDrawable) layer.getDrawable(2)).setColors(
                        (safeMode == UiStyleMode.POWER_3D || safeMode == UiStyleMode.NEON_WAVE_V2)
                                ? new int[]{0x28FFFFFF, 0x00000000}
                                : new int[]{0x1EBAE6FD, 0x00000000});
            }
            if (card.getBackground() != layer) card.setBackground(layer);
            applyPanelAlpha(card);
            return;
        }

        GradientDrawable bg;
        if (card.getTag() instanceof GradientDrawable) {
            bg = (GradientDrawable) card.getTag();
        } else {
            bg = new GradientDrawable();
            bg.setCornerRadius(22f * density);
            bg.setDither(true);
            card.setTag(bg);
            card.setBackground(bg);
        }

        if (safeMode == UiStyleMode.DARK_MINIMAL) {
            bg.setCornerRadius(16f * density);
            bg.setColor(0xFF040406);
            bg.setStroke(Math.max(1, Math.round(0.95f * density)), 0x55E2E8F0);
        } else {
            bg.setCornerRadius(22f * density);
            bg.setColor(palette.subCardFill);
            bg.setStroke(Math.max(1, Math.round(1.2f * density)), palette.subCardStroke);
        }
        if (card.getBackground() != bg) card.setBackground(bg);
        applyPanelAlpha(card);
    }

    public static void applyPlayButton(ImageButton button, NeonPalette palette, float density) {
        applyPlayButton(button, palette, density, UiStyleMode.NEON_WAVE_V2);
    }

    public static void applyPlayButton(
            ImageButton button,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (button == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;

        LayerDrawable layer;
        if (button.getTag() instanceof LayerDrawable) {
            layer = (LayerDrawable) button.getTag();
        } else {
            GradientDrawable ring = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.tertiaryGlow, palette.primaryNeon, palette.secondaryNeon});
            ring.setShape(GradientDrawable.OVAL);
            ring.setDither(true);

            GradientDrawable center = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.playCenterStart, palette.playCenterEnd});
            center.setShape(GradientDrawable.OVAL);
            center.setDither(true);

            layer = new LayerDrawable(new Drawable[]{ring, center});
            int inset = Math.max(2, Math.round(2.5f * density));
            layer.setLayerInset(1, inset, inset, inset, inset);
            button.setTag(layer);
            button.setBackground(layer);
        }

        GradientDrawable ring = (GradientDrawable) layer.getDrawable(0);
        GradientDrawable center = (GradientDrawable) layer.getDrawable(1);

        if (safeMode == UiStyleMode.AMBER_EMBER) {
            ring.setColors(new int[]{0xFFFFB273, 0xFFFF6A1A, 0xFFB83D00});
            center.setColors(new int[]{0xFF281A14, 0xFF141010});
        } else if (safeMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            ring.setColors(new int[]{0xFFFF8BFF, 0xFFE62EE6, 0xFF8C1499});
            center.setColors(new int[]{0xFF2A142D, 0xFF140E17});
        } else if (safeMode == UiStyleMode.MAGMA_TUBE_RACK) {
            ring.setColors(new int[]{0xFFFFE0A3, 0xFFFFB347, 0xFF9F3124});
            center.setColors(new int[]{0xFF261C18, 0xFF121014});
        } else if (safeMode == UiStyleMode.DARK_MINIMAL) {
            ring.setColors(new int[]{0xFFFFFFFF, 0xFFE2E8F0, 0xFF94A3B8});
            center.setColors(new int[]{0xFF121216, 0xFF050507});
        } else if (safeMode == UiStyleMode.POWER_3D) {
            ring.setColors(new int[]{0xFF35E0FF, 0xFF9B6BFF, 0xFFFF4FD8});
            center.setColors(new int[]{0xFF28303C, 0xFF1B222C});
        } else {
            ring.setColors(new int[]{palette.tertiaryGlow, palette.primaryNeon, palette.secondaryNeon});
            center.setColors(new int[]{palette.playCenterStart, palette.playCenterEnd});
        }
    }

    public static void applySeekBarColors(SeekBar seekBar, NeonPalette palette) {
        if (seekBar == null || palette == null) return;
        Drawable progressDrawable = seekBar.getProgressDrawable();
        if (progressDrawable instanceof LayerDrawable) {
            LayerDrawable layer = (LayerDrawable) progressDrawable;
            Drawable prog = layer.findDrawableByLayerId(android.R.id.progress);
            if (prog instanceof ClipDrawable) {
                Drawable inner = ((ClipDrawable) prog).getDrawable();
                if (inner instanceof GradientDrawable) {
                    ((GradientDrawable) inner).setColors(
                            new int[]{palette.tertiaryGlow, palette.primaryNeon, palette.secondaryNeon});
                }
            }
            Drawable sec = layer.findDrawableByLayerId(android.R.id.secondaryProgress);
            if (sec instanceof ClipDrawable) {
                Drawable inner = ((ClipDrawable) sec).getDrawable();
                if (inner instanceof GradientDrawable) {
                    ((GradientDrawable) inner).setColor(NeonPalette.withAlpha(palette.tertiaryGlow, 0x66));
                }
            }
        }

        Drawable thumb = seekBar.getThumb();
        if (thumb instanceof LayerDrawable) {
            LayerDrawable thumbLayer = (LayerDrawable) thumb;
            if (thumbLayer.getNumberOfLayers() > 0 && thumbLayer.getDrawable(0) instanceof GradientDrawable) {
                ((GradientDrawable) thumbLayer.getDrawable(0))
                        .setColor(NeonPalette.withAlpha(palette.primaryNeon, 0x66));
            }
        }
        seekBar.invalidate();
    }

    public static void applyAlbumArtStroke(ShapeableImageView imageView, NeonPalette palette) {
        if (imageView == null || palette == null) return;
        imageView.setStrokeColor(ColorStateList.valueOf(NeonPalette.withAlpha(palette.primaryNeon, 0xCC)));
    }

    public static void applySwitchColors(MaterialSwitch materialSwitch, NeonPalette palette) {
        if (materialSwitch == null || palette == null) return;
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        ColorStateList trackTint = new ColorStateList(states, new int[]{
                NeonPalette.withAlpha(palette.primaryNeon, 0x99),
                0x44FFFFFF
        });
        ColorStateList thumbTint = new ColorStateList(states, new int[]{
                palette.secondaryNeon,
                0xFFD4D4D8
        });
        materialSwitch.setTrackTintList(trackTint);
        materialSwitch.setThumbTintList(thumbTint);
    }

    public static void applySelectedTileBackground(View view, NeonPalette palette, float density, float cornerDp) {
        if (view == null || palette == null) return;
        int accent = palette.primaryNeon;
        int core = NeonPalette.lerpColor(accent, 0xFFFFFFFF, 0.34f);
        int edge = NeonPalette.lerpColor(accent, 0xFF060914, 0.32f);

        Object tagged = view.getTag(com.powermusic.R.id.preset_tile_root);
        LayerDrawable layer;
        GradientDrawable outerHalo;
        GradientDrawable body;
        if (tagged instanceof LayerDrawable && ((LayerDrawable) tagged).getNumberOfLayers() == 2) {
            layer = (LayerDrawable) tagged;
            outerHalo = (GradientDrawable) layer.getDrawable(0);
            body = (GradientDrawable) layer.getDrawable(1);
        } else {
            outerHalo = new GradientDrawable();
            outerHalo.setCornerRadius((cornerDp + 2f) * density);
            outerHalo.setDither(true);

            body = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{core, accent, edge});
            body.setCornerRadius(cornerDp * density);
            body.setDither(true);

            layer = new LayerDrawable(new Drawable[]{outerHalo, body});
            int pad = Math.max(1, Math.round(1.8f * density));
            layer.setLayerInset(1, pad, pad, pad, pad);
            view.setTag(com.powermusic.R.id.preset_tile_root, layer);
        }

        outerHalo.setColor(NeonPalette.withAlpha(accent, 0x55));
        body.setColors(new int[]{core, accent, edge});
        body.setStroke(Math.max(2, Math.round(1.6f * density)),
                NeonPalette.lerpColor(accent, 0xFFFFFFFF, 0.55f));
        if (view.getBackground() != layer) {
            view.setBackground(layer);
        } else {
            view.invalidate();
        }
    }

    public static void applyAccentTextColor(TextView view, int color) {
        if (view != null) {
            view.setTextColor(color);
        }
    }

    public static void applySubtitlePill(Context context, TextView badge, NeonPalette palette) {
        if (context == null || badge == null || palette == null) return;
        badge.setTextColor(palette.secondaryNeon);
    }
}
