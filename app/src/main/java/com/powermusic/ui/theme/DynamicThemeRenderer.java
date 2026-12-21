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

    public static void applyCosmicCanvas(View target, NeonPalette palette, float density) {
        applyCosmicCanvas(target, palette, density, UiStyleMode.NEON_COSMIC);
    }

    public static void applyCosmicCanvas(
            View target,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (target == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_COSMIC;

        if (safeMode == UiStyleMode.DARK_MINIMAL) {
            target.setTag(com.powermusic.R.id.root_scroll, null);
            target.setBackgroundColor(Color.BLACK);
            return;
        }

        if (safeMode == UiStyleMode.INDUSTRIAL_STEEL) {
            Object existing = target.getTag(com.powermusic.R.id.root_scroll);
            if (existing instanceof LayerDrawable
                    && ((LayerDrawable) existing).getNumberOfLayers() == 2
                    && target.getBackground() == existing) {
                return;
            }
            // Warm dark walnut wood side rails framing a gunmetal steel obsidian rack cavity
            GradientDrawable walnutRails = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xFF522D17, 0xFF341B0D, 0xFF101317, 0xFF101317, 0xFF341B0D, 0xFF522D17});
            walnutRails.setDither(true);
            GradientDrawable rackShadow = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x880B0D10, 0x4413161B, 0xAA08090C});
            rackShadow.setDither(true);
            LayerDrawable steelLayer = new LayerDrawable(new Drawable[]{walnutRails, rackShadow});
            int railInset = Math.max(5, Math.round(9f * density));
            steelLayer.setLayerInset(1, railInset, 0, railInset, 0);
            target.setTag(com.powermusic.R.id.root_scroll, steelLayer);
            target.setBackground(steelLayer);
            return;
        }

        if (safeMode == UiStyleMode.NEON_WAVE_V2) {
            LayerDrawable v2Layer;
            if (target.getTag(com.powermusic.R.id.root_scroll) instanceof LayerDrawable
                    && ((LayerDrawable) target.getTag(com.powermusic.R.id.root_scroll)).getNumberOfLayers() == 3) {
                v2Layer = (LayerDrawable) target.getTag(com.powermusic.R.id.root_scroll);
            } else {
                GradientDrawable base = new GradientDrawable();
                base.setColor(0xFF05060B);

                GradientDrawable glowTopRight = new GradientDrawable();
                glowTopRight.setGradientType(GradientDrawable.RADIAL_GRADIENT);
                glowTopRight.setGradientCenter(0.95f, 0.04f);
                glowTopRight.setGradientRadius(360f * density);
                glowTopRight.setDither(true);

                GradientDrawable glowMidLeft = new GradientDrawable();
                glowMidLeft.setGradientType(GradientDrawable.RADIAL_GRADIENT);
                glowMidLeft.setGradientCenter(0.04f, 0.42f);
                glowMidLeft.setGradientRadius(350f * density);
                glowMidLeft.setDither(true);

                v2Layer = new LayerDrawable(new Drawable[]{base, glowTopRight, glowMidLeft});
                target.setTag(com.powermusic.R.id.root_scroll, v2Layer);
                target.setBackground(v2Layer);
            }
            ((GradientDrawable) v2Layer.getDrawable(0)).setColor(0xFF05060B);
            GradientDrawable gTopRight = (GradientDrawable) v2Layer.getDrawable(1);
            gTopRight.setGradientCenter(0.95f, 0.04f);
            gTopRight.setColors(new int[]{0x389B6BFF, 0x009B6BFF});
            GradientDrawable gMidLeft = (GradientDrawable) v2Layer.getDrawable(2);
            gMidLeft.setGradientCenter(0.04f, 0.42f);
            gMidLeft.setColors(new int[]{0x2435E0FF, 0x0035E0FF});
            return;
        }

        LayerDrawable layer;
        if (target.getTag(com.powermusic.R.id.root_scroll) instanceof LayerDrawable
                && ((LayerDrawable) target.getTag(com.powermusic.R.id.root_scroll)).getNumberOfLayers() == 3) {
            layer = (LayerDrawable) target.getTag(com.powermusic.R.id.root_scroll);
        } else {
            GradientDrawable base = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.canvasStart, palette.canvasCenter, palette.canvasEnd});
            base.setDither(true);

            GradientDrawable glowTopLeft = new GradientDrawable();
            glowTopLeft.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            glowTopLeft.setGradientCenter(0.18f, 0.18f);
            glowTopLeft.setGradientRadius(360f * density);
            glowTopLeft.setDither(true);

            GradientDrawable glowBottomRight = new GradientDrawable();
            glowBottomRight.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            glowBottomRight.setGradientCenter(0.88f, 0.78f);
            glowBottomRight.setGradientRadius(340f * density);
            glowBottomRight.setDither(true);

            layer = new LayerDrawable(new Drawable[]{base, glowTopLeft, glowBottomRight});
            target.setTag(com.powermusic.R.id.root_scroll, layer);
            target.setBackground(layer);
        }

        GradientDrawable base = (GradientDrawable) layer.getDrawable(0);
        base.setColors(new int[]{palette.canvasStart, palette.canvasCenter, palette.canvasEnd});

        int topAlpha = safeMode == UiStyleMode.CYBERPUNK_NEON ? 0x2E : (safeMode == UiStyleMode.RED_HELL ? 0x42 : (safeMode == UiStyleMode.POWER_3D ? 0x22 : 0x38));
        int botAlpha = safeMode == UiStyleMode.CYBERPUNK_NEON ? 0x2C : (safeMode == UiStyleMode.POWER_3D ? 0x1C : 0x26);

        GradientDrawable glowTopLeft = (GradientDrawable) layer.getDrawable(1);
        glowTopLeft.setColors(new int[]{
                NeonPalette.withAlpha(palette.primaryNeon, topAlpha),
                NeonPalette.withAlpha(palette.primaryNeon, 0x00)
        });

        GradientDrawable glowBottomRight = (GradientDrawable) layer.getDrawable(2);
        glowBottomRight.setColors(new int[]{
                NeonPalette.withAlpha(palette.secondaryNeon, botAlpha),
                NeonPalette.withAlpha(palette.secondaryNeon, 0x00)
        });
    }

    public static void applyHeroCard(View card, NeonPalette palette, float density) {
        applyHeroCard(card, palette, density, UiStyleMode.NEON_COSMIC);
    }

    public static void applyHeroCard(
            View card,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (card == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_COSMIC;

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

        GradientDrawable border = (GradientDrawable) layer.getDrawable(0);
        GradientDrawable fill = (GradientDrawable) layer.getDrawable(1);
        GradientDrawable topSpecular = layer.getNumberOfLayers() > 2 && layer.getDrawable(2) instanceof GradientDrawable
                ? (GradientDrawable) layer.getDrawable(2) : null;

        if (safeMode == UiStyleMode.INDUSTRIAL_STEEL) {
            border.setCornerRadius(18f * density);
            fill.setCornerRadius(16.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            border.setColors(new int[]{0xFF7B848E, 0xFF3E454D, 0xFF68707A});
            fill.setColors(new int[]{0xFF282D34, 0xFF1D2127, 0xFF13161B});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.RED_HELL) {
            border.setCornerRadius(24f * density);
            fill.setCornerRadius(22.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TL_BR);
            border.setColors(new int[]{0xFFEF4444, 0xFFF97316, 0xFFDC2626});
            fill.setColors(new int[]{0xF4180405, 0xF40E0203, 0xF7070101});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.CYBERPUNK_NEON) {
            border.setCornerRadius(26f * density);
            fill.setCornerRadius(24.5f * density);
            border.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            border.setColors(new int[]{0xFF00F0FF, 0xFF8B5CF6, 0xFFFF2EF5});
            fill.setColors(new int[]{0xF20B081B, 0xF2060410, 0xF604020B});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.STUDIO_MASTER) {
            border.setCornerRadius(20f * density);
            fill.setCornerRadius(19f * density);
            border.setOrientation(GradientDrawable.Orientation.TL_BR);
            border.setColors(new int[]{0xCCD4AF37, 0x8894A3B8, 0xCCB45309});
            fill.setColors(new int[]{0xF41E232A, 0xF4151920, 0xF60E1116});
            if (topSpecular != null) topSpecular.setAlpha(0);
        } else if (safeMode == UiStyleMode.LUXURY_GOLD) {
            border.setCornerRadius(22f * density);
            fill.setCornerRadius(20.5f * density);
            border.setOrientation(GradientDrawable.Orientation.TL_BR);
            border.setColors(new int[]{0xFFF5D061, 0xFFD4AF37, 0xFFB48811});
            fill.setColors(new int[]{0xF7100D06, 0xF70A0803, 0xFA050402});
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
    }

    public static void applySubCard(View card, NeonPalette palette, float density) {
        applySubCard(card, palette, density, UiStyleMode.NEON_COSMIC);
    }

    public static void applySubCard(
            View card,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (card == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_COSMIC;

        if (safeMode == UiStyleMode.INDUSTRIAL_STEEL) {
            if (card.getTag() == Boolean.TRUE && card.getBackground() != null) {
                return;
            }
            card.setTag(Boolean.TRUE);
            card.setBackground(SteelHardwareDrawables.createRackPlate(density, 11f, true));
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

        if (safeMode == UiStyleMode.RED_HELL) {
            bg.setCornerRadius(18f * density);
            bg.setColor(0xEE120304);
            bg.setStroke(Math.max(1, Math.round(1.3f * density)), 0xCCEF4444);
        } else if (safeMode == UiStyleMode.CYBERPUNK_NEON) {
            bg.setCornerRadius(18f * density);
            bg.setColor(0xEA080515);
            bg.setStroke(Math.max(1, Math.round(1.3f * density)), 0xBB00F0FF);
        } else if (safeMode == UiStyleMode.STUDIO_MASTER) {
            bg.setCornerRadius(16f * density);
            bg.setColor(0xEE151920);
            bg.setStroke(Math.max(1, Math.round(1.1f * density)), 0x99D4AF37);
        } else if (safeMode == UiStyleMode.LUXURY_GOLD) {
            bg.setCornerRadius(16f * density);
            bg.setColor(0xF20B0904);
            bg.setStroke(Math.max(1, Math.round(1.2f * density)), 0xCCD4AF37);
        } else if (safeMode == UiStyleMode.DARK_MINIMAL) {
            bg.setCornerRadius(16f * density);
            bg.setColor(0xFF040406);
            bg.setStroke(Math.max(1, Math.round(0.95f * density)), 0x55E2E8F0);
        } else {
            bg.setCornerRadius(22f * density);
            bg.setColor(palette.subCardFill);
            bg.setStroke(Math.max(1, Math.round(1.2f * density)), palette.subCardStroke);
        }
    }

    public static void applyPlayButton(ImageButton button, NeonPalette palette, float density) {
        applyPlayButton(button, palette, density, UiStyleMode.NEON_COSMIC);
    }

    public static void applyPlayButton(
            ImageButton button,
            NeonPalette palette,
            float density,
            @Nullable UiStyleMode mode) {
        if (button == null || palette == null) return;
        UiStyleMode safeMode = mode != null ? mode : UiStyleMode.NEON_COSMIC;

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

        if (safeMode == UiStyleMode.INDUSTRIAL_STEEL) {
            ring.setColors(new int[]{0xFFFDE68A, 0xFFF59E0B, 0xFFB45309});
            center.setColors(new int[]{0xFFD97706, 0xFF78350F});
        } else if (safeMode == UiStyleMode.RED_HELL) {
            ring.setColors(new int[]{0xFFFBBF24, 0xFFF97316, 0xFFEF4444});
            center.setColors(new int[]{0xFFDC2626, 0xFF450A0A});
        } else if (safeMode == UiStyleMode.CYBERPUNK_NEON) {
            ring.setColors(new int[]{0xFF00F0FF, 0xFFFF2EF5, 0xFF8B5CF6});
            center.setColors(new int[]{0xFF9D174D, 0xFF3B0764});
        } else if (safeMode == UiStyleMode.STUDIO_MASTER) {
            ring.setColors(new int[]{0xFFF1F5F9, 0xFFD4AF37, 0xFFB45309});
            center.setColors(new int[]{0xFFC59B27, 0xFF5C430D});
        } else if (safeMode == UiStyleMode.LUXURY_GOLD) {
            ring.setColors(new int[]{0xFFFEF08A, 0xFFF5D061, 0xFFB48811});
            center.setColors(new int[]{0xFFD4AF37, 0xFF684A09});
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
