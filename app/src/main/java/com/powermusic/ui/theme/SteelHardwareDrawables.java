package com.powermusic.ui.theme;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-Canvas 4K industrial brushed steel hardware drawables (zero bitmaps, zero per-frame allocations):
 * rack faceplates with corner screws, backlit silicone/acrylic keycaps, brushed circular discs,
 * glowing amber dome play button, riveted album bezel, and recessed amber-trimmed readout slots.
 */
public final class SteelHardwareDrawables {

    private SteelHardwareDrawables() {}

    public static Drawable createRackPlate(float density, float cornerDp, boolean withScrews) {
        return new RackPlateDrawable(density, cornerDp, withScrews);
    }

    public static Drawable createTopControlPlate(float density) {
        return new RackPlateDrawable(density, 12f, true);
    }

    public static Drawable createCircularMetalButton(
            float density,
            int topColor,
            int midColor,
            int botColor,
            int rimHighlight,
            int rimShadow) {
        return new CircularDiscDrawable(density, topColor, midColor, botColor, rimHighlight, rimShadow);
    }

    public static Drawable createAmberPlayDome(float density) {
        return new AmberPlayDomeDrawable(density);
    }

    public static Drawable createRivetedAlbumFrame(float density) {
        return new RivetedAlbumFrameDrawable(density);
    }

    public static Drawable createNameplateButton(float density, boolean litAmberGlow) {
        return new HardwareKeycapDrawable(density, 9f,
                litAmberGlow ? HardwareKeycapDrawable.TYPE_AMBER_LIT : HardwareKeycapDrawable.TYPE_NAMEPLATE);
    }

    public static Drawable createChipKeycap(float density, boolean active) {
        return new HardwareKeycapDrawable(density, 8f,
                active ? HardwareKeycapDrawable.TYPE_AMBER_LIT : HardwareKeycapDrawable.TYPE_DARK_KEYCAP);
    }

    public static Drawable createRecessedSlotPill(float density, float cornerDp) {
        return new RecessedSlotDrawable(density, cornerDp);
    }

    public static Drawable createSapphireLedJewel(float density, boolean lit) {
        return new LedJewelDrawable(density, lit);
    }

    private static void drawScrew(Canvas c, float cx, float cy, float r, float angleDeg,
                                  Paint bodyP, Paint rimP, Paint slotP) {
        bodyP.setColor(0xFF47505A);
        c.drawCircle(cx, cy, r, bodyP);
        rimP.setColor(0xFF8A949E);
        c.drawCircle(cx, cy, r, rimP);
        double rad = Math.toRadians(angleDeg);
        float dx = (float) Math.cos(rad) * (r * 0.65f);
        float dy = (float) Math.sin(rad) * (r * 0.65f);
        slotP.setColor(0xFF111418);
        c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, slotP);
    }

    /** Brushed gunmetal steel rack panel with weathered bevel and 4 corner screws. */
    private static final class RackPlateDrawable extends Drawable {
        private final float density;
        private final float cornerPx;
        private final boolean withScrews;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint striationPaint = new Paint();
        private final Paint bevelTopPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bevelBotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screwBody = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screwRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screwSlot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF innerRect = new RectF();
        private int lastW = -1, lastH = -1;

        RackPlateDrawable(float density, float cornerDp, boolean withScrews) {
            this.density = density;
            this.cornerPx = cornerDp * density;
            this.withScrews = withScrews;
            fillPaint.setStyle(Paint.Style.FILL);
            striationPaint.setStrokeWidth(Math.max(1f, 0.7f * density));
            bevelTopPaint.setStyle(Paint.Style.STROKE);
            bevelTopPaint.setStrokeWidth(Math.max(1.2f, 1.3f * density));
            bevelTopPaint.setColor(0xFF6B747E);
            bevelBotPaint.setStyle(Paint.Style.STROKE);
            bevelBotPaint.setStrokeWidth(Math.max(1f, 1.1f * density));
            bevelBotPaint.setColor(0xFF0A0C0F);
            screwBody.setStyle(Paint.Style.FILL);
            screwRim.setStyle(Paint.Style.STROKE);
            screwRim.setStrokeWidth(0.9f * density);
            screwSlot.setStyle(Paint.Style.STROKE);
            screwSlot.setStrokeWidth(1.1f * density);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            rebuildIfNeeded(bounds.width(), bounds.height());
        }

        private void rebuildIfNeeded(int w, int h) {
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return;
            lastW = w;
            lastH = h;
            fillPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.35f, h,
                    new int[]{0xFF2D333B, 0xFF20252B, 0xFF171A1F, 0xFF252A31, 0xFF14171B},
                    new float[]{0f, 0.28f, 0.56f, 0.80f, 1f},
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rebuildIfNeeded(b.width(), b.height());

            float pad = 1f * density;
            rect.set(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad);
            canvas.drawRoundRect(rect, cornerPx, cornerPx, fillPaint);

            // Subtle brushed horizontal grain lines (stepped coarsely for zero CPU cost)
            canvas.save();
            int step = Math.max(4, Math.round(3.5f * density));
            float left = rect.left + 4f * density;
            float right = rect.right - 4f * density;
            for (int y = Math.round(rect.top + 6f * density); y < rect.bottom - 6f * density; y += step) {
                striationPaint.setColor(((y / step) & 1) == 0 ? 0x0CFFFFFF : 0x10000000);
                canvas.drawLine(left, y, right, y, striationPaint);
            }
            canvas.restore();

            innerRect.set(rect.left + 1.2f * density, rect.top + 1.2f * density,
                    rect.right - 1.2f * density, rect.bottom - 1.2f * density);
            canvas.drawRoundRect(innerRect, Math.max(2f, cornerPx - 1f), Math.max(2f, cornerPx - 1f), bevelBotPaint);
            canvas.drawRoundRect(rect, cornerPx, cornerPx, bevelTopPaint);

            if (withScrews) {
                float r = 3.2f * density;
                float inset = 8.5f * density;
                drawScrew(canvas, rect.left + inset, rect.top + inset, r, 35f, screwBody, screwRim, screwSlot);
                drawScrew(canvas, rect.right - inset, rect.top + inset, r, -22f, screwBody, screwRim, screwSlot);
                drawScrew(canvas, rect.left + inset, rect.bottom - inset, r, 68f, screwBody, screwRim, screwSlot);
                drawScrew(canvas, rect.right - inset, rect.bottom - inset, r, 15f, screwBody, screwRim, screwSlot);
            }
        }

        @Override public void setAlpha(int alpha) { fillPaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { fillPaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 3D hardware keycap / riveted steel nameplate / warm backlit amber LED cap. */
    private static final class HardwareKeycapDrawable extends Drawable {
        static final int TYPE_DARK_KEYCAP = 0;
        static final int TYPE_AMBER_LIT = 1;
        static final int TYPE_NAMEPLATE = 2;

        private final float density;
        private final float cornerPx;
        private final int type;
        private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rivetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF outer = new RectF();
        private final RectF cap = new RectF();
        private int lastW = -1, lastH = -1;

        HardwareKeycapDrawable(float density, float cornerDp, int type) {
            this.density = density;
            this.cornerPx = cornerDp * density;
            this.type = type;
            framePaint.setStyle(Paint.Style.FILL);
            framePaint.setColor(0xFF0A0C0F);
            glowPaint.setStyle(Paint.Style.FILL);
            capPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rivetPaint.setStyle(Paint.Style.FILL);
            rivetPaint.setColor(0xFF7B848E);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            rebuild(bounds.width(), bounds.height());
        }

        private void rebuild(int w, int h) {
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return;
            lastW = w;
            lastH = h;
            if (type == TYPE_AMBER_LIT) {
                capPaint.setShader(new RadialGradient(
                        w * 0.5f, h * 0.48f, Math.max(w, h) * 0.65f,
                        new int[]{0xFFFFF3D1, 0xFFFDBA74, 0xFFEA580C, 0xFF9A3412},
                        new float[]{0f, 0.35f, 0.72f, 1f},
                        Shader.TileMode.CLAMP
                ));
                glowPaint.setShader(new RadialGradient(
                        w * 0.5f, h * 0.5f, Math.max(w, h) * 0.75f,
                        new int[]{0x77F59E0B, 0x00F59E0B},
                        null,
                        Shader.TileMode.CLAMP
                ));
            } else if (type == TYPE_NAMEPLATE) {
                capPaint.setShader(new LinearGradient(
                        0f, 0f, w, h,
                        new int[]{0xFF282D35, 0xFF181C22, 0xFF242830, 0xFF121519},
                        new float[]{0f, 0.38f, 0.70f, 1f},
                        Shader.TileMode.CLAMP
                ));
            } else {
                capPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        new int[]{0xFF333942, 0xFF1F2329, 0xFF121518},
                        new float[]{0f, 0.45f, 1f},
                        Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rebuild(b.width(), b.height());

            outer.set(b.left, b.top, b.right, b.bottom);
            if (type == TYPE_AMBER_LIT) {
                canvas.drawRoundRect(outer, cornerPx + 2f * density, cornerPx + 2f * density, glowPaint);
            }
            canvas.drawRoundRect(outer, cornerPx, cornerPx, framePaint);

            float inset = 2.0f * density;
            cap.set(outer.left + inset, outer.top + inset, outer.right - inset, outer.bottom - inset);
            float innerCorner = Math.max(2f, cornerPx - inset);
            canvas.drawRoundRect(cap, innerCorner, innerCorner, capPaint);

            rimPaint.setStrokeWidth(1.1f * density);
            if (type == TYPE_AMBER_LIT) {
                rimPaint.setColor(0xFFFED7AA);
            } else if (type == TYPE_NAMEPLATE) {
                rimPaint.setColor(0xFF7B848E);
            } else {
                rimPaint.setColor(0xFF565E68);
            }
            canvas.drawRoundRect(cap, innerCorner, innerCorner, rimPaint);

            if (type == TYPE_NAMEPLATE) {
                float r = 1.7f * density;
                float rxOffset = 5.5f * density;
                canvas.drawCircle(cap.left + rxOffset, cap.centerY(), r, rivetPaint);
                canvas.drawCircle(cap.right - rxOffset, cap.centerY(), r, rivetPaint);
            }
        }

        @Override public void setAlpha(int alpha) { capPaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { capPaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Brushed circular metal push-disc for header action buttons & Prev/Next transport discs. */
    private static final class CircularDiscDrawable extends Drawable {
        private final float density;
        private final int topColor, midColor, botColor, rimHighlight, rimShadow;
        private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1, lastH = -1;

        CircularDiscDrawable(float density, int topColor, int midColor, int botColor,
                             int rimHighlight, int rimShadow) {
            this.density = density;
            this.topColor = topColor;
            this.midColor = midColor;
            this.botColor = botColor;
            this.rimHighlight = rimHighlight;
            this.rimShadow = rimShadow;
            outerRingPaint.setStyle(Paint.Style.FILL);
            outerRingPaint.setColor(0xFF0A0C0F);
            facePaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(1.4f * density);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            rebuild(bounds.width(), bounds.height());
        }

        private void rebuild(int w, int h) {
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return;
            lastW = w;
            lastH = h;
            facePaint.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[]{topColor, midColor, botColor, midColor},
                    new float[]{0f, 0.42f, 0.78f, 1f},
                    Shader.TileMode.CLAMP
            ));
            rimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{rimHighlight, rimShadow},
                    null,
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rebuild(b.width(), b.height());
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) * 0.5f - 1f * density;
            canvas.drawCircle(cx, cy, r, outerRingPaint);
            float discR = r - 2.2f * density;
            canvas.drawCircle(cx, cy, discR, facePaint);
            canvas.drawCircle(cx, cy, discR, rimPaint);
        }

        @Override public void setAlpha(int alpha) { facePaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { facePaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Heavy machined bronze bezel + glowing amber glass dome for the centerpiece PLAY button. */
    private static final class AmberPlayDomeDrawable extends Drawable {
        private final float density;
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint bezelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint domePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1, lastH = -1;

        AmberPlayDomeDrawable(float density) {
            this.density = density;
            haloPaint.setStyle(Paint.Style.FILL);
            bezelPaint.setStyle(Paint.Style.FILL);
            domePaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(1.5f * density);
            rimPaint.setColor(0xFFFDE68A);
            specPaint.setStyle(Paint.Style.FILL);
            specPaint.setColor(0x55FFFFFF);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            rebuild(bounds.width(), bounds.height());
        }

        private void rebuild(int w, int h) {
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return;
            lastW = w;
            lastH = h;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            haloPaint.setShader(new RadialGradient(
                    cx, cy, r * 1.05f,
                    new int[]{0x99F59E0B, 0x33D97706, 0x00000000},
                    new float[]{0.5f, 0.8f, 1f},
                    Shader.TileMode.CLAMP
            ));
            bezelPaint.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[]{0xFF8A653A, 0xFF3A2814, 0xFF6B4E2B},
                    null,
                    Shader.TileMode.CLAMP
            ));
            domePaint.setShader(new RadialGradient(
                    cx, cy - r * 0.12f, r * 0.85f,
                    new int[]{0xFFFFF8DF, 0xFFFCD34D, 0xFFF59E0B, 0xFFB45309},
                    new float[]{0f, 0.35f, 0.72f, 1f},
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rebuild(b.width(), b.height());
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) * 0.5f;
            canvas.drawCircle(cx, cy, r, haloPaint);
            canvas.drawCircle(cx, cy, r - 1.5f * density, bezelPaint);
            float domeR = r - 5.5f * density;
            canvas.drawCircle(cx, cy, domeR, domePaint);
            canvas.drawCircle(cx, cy, domeR, rimPaint);
            canvas.drawOval(cx - domeR * 0.52f, cy - domeR * 0.72f,
                    cx + domeR * 0.52f, cy - domeR * 0.28f, specPaint);
        }

        @Override public void setAlpha(int alpha) { domePaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { domePaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Riveted bronze square frame surrounding the Album Art in Industrial Steel deck. */
    private static final class RivetedAlbumFrameDrawable extends Drawable {
        private final float density;
        private final Paint bezelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screwBody = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screwRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screwSlot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int lastW = -1, lastH = -1;

        RivetedAlbumFrameDrawable(float density) {
            this.density = density;
            bezelPaint.setStyle(Paint.Style.FILL);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(1.2f * density);
            borderPaint.setColor(0xFF8B7355);
            screwBody.setStyle(Paint.Style.FILL);
            screwRim.setStyle(Paint.Style.STROKE);
            screwRim.setStrokeWidth(0.7f * density);
            screwSlot.setStyle(Paint.Style.STROKE);
            screwSlot.setStrokeWidth(0.9f * density);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            if (bounds.width() != lastW || bounds.height() != lastH) {
                lastW = bounds.width();
                lastH = bounds.height();
                bezelPaint.setShader(new LinearGradient(
                        0f, 0f, lastW, lastH,
                        new int[]{0xFF6B553B, 0xFF3E301F, 0xFF59452D},
                        null,
                        Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rect.set(b.left, b.top, b.right, b.bottom);
            float corner = 10f * density;
            canvas.drawRoundRect(rect, corner, corner, bezelPaint);
            canvas.drawRoundRect(rect, corner, corner, borderPaint);

            float r = 2.1f * density;
            float inset = 4.2f * density;
            drawScrew(canvas, rect.left + inset, rect.top + inset, r, 45f, screwBody, screwRim, screwSlot);
            drawScrew(canvas, rect.right - inset, rect.top + inset, r, -45f, screwBody, screwRim, screwSlot);
            drawScrew(canvas, rect.left + inset, rect.bottom - inset, r, 135f, screwBody, screwRim, screwSlot);
            drawScrew(canvas, rect.right - inset, rect.bottom - inset, r, 25f, screwBody, screwRim, screwSlot);
        }

        @Override public void setAlpha(int alpha) { bezelPaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { bezelPaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Dark recessed LED readout window with warm amber-bronze hairline bezel. */
    private static final class RecessedSlotDrawable extends Drawable {
        private final float cornerPx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        RecessedSlotDrawable(float density, float cornerDp) {
            this.cornerPx = cornerDp * density;
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(0xEE0B0A08);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1f, 1.0f * density));
            strokePaint.setColor(0xCC7B5E3C);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rect.set(b.left + 0.5f, b.top + 0.5f, b.right - 0.5f, b.bottom - 0.5f);
            canvas.drawRoundRect(rect, cornerPx, cornerPx, fillPaint);
            canvas.drawRoundRect(rect, cornerPx, cornerPx, strokePaint);
        }

        @Override public void setAlpha(int alpha) { fillPaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { fillPaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Glowing sapphire blue hardware LED jewel indicator (for Meters: ON). */
    private static final class LedJewelDrawable extends Drawable {
        private final boolean lit;
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LedJewelDrawable(float density, boolean lit) {
            this.lit = lit;
            haloPaint.setStyle(Paint.Style.FILL);
            corePaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(1.0f * density);
            rimPaint.setColor(0xFF94A3B8);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) * 0.45f;
            if (lit) {
                haloPaint.setColor(0x6638BDF8);
                canvas.drawCircle(cx, cy, r * 1.15f, haloPaint);
                corePaint.setColor(0xFF0284C7);
                canvas.drawCircle(cx, cy, r * 0.72f, corePaint);
                corePaint.setColor(0xFFBAE6FD);
                canvas.drawCircle(cx - r * 0.14f, cy - r * 0.14f, r * 0.34f, corePaint);
            } else {
                corePaint.setColor(0xFF1E293B);
                canvas.drawCircle(cx, cy, r * 0.72f, corePaint);
            }
            canvas.drawCircle(cx, cy, r * 0.75f, rimPaint);
        }

        @Override public void setAlpha(int alpha) { corePaint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { corePaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
