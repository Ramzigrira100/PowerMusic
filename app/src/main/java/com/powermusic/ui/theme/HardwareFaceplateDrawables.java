package com.powermusic.ui.theme;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Lightweight procedural hardware faceplate textures for the 3 new studio skins:
 * - Woven chevron graphite faceplate (05 Magenta Big-Knob Deck)
 * - Brushed horizontal dark steel faceplate with double-hairline bevel (06 Magma Tube Rack)
 * - Satin matte obsidian chassis (04 Amber Ember Console)
 */
public final class HardwareFaceplateDrawables {

    private HardwareFaceplateDrawables() {}

    public static Drawable createWovenGraphitePlate(float density) {
        int tilePx = Math.max(18, Math.round(22f * density));
        Bitmap tile = Bitmap.createBitmap(tilePx, tilePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tile);
        c.drawColor(0xFF212024);

        Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
        dark.setColor(0xFF17161A);
        dark.setStrokeWidth(Math.max(1f, 1.4f * density));

        Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
        light.setColor(0xFF323037);
        light.setStrokeWidth(Math.max(1f, 1.1f * density));

        float half = tilePx * 0.5f;
        // Subtle woven diagonal herringbone/chevron pattern
        for (int i = -tilePx; i <= tilePx * 2; i += Math.max(4, Math.round(5f * density))) {
            c.drawLine(0f, i, half, i - half, dark);
            c.drawLine(0f, i + 1.5f * density, half, i - half + 1.5f * density, light);
            c.drawLine(half, i - half, tilePx, i, dark);
            c.drawLine(half, i - half + 1.5f * density, tilePx, i + 1.5f * density, light);
        }

        final BitmapShader shader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        final float radius = 14f * density;
        final float strokeW = Math.max(1f, 1.4f * density);
        final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setShader(shader);
        fillPaint.setAlpha(196);
        final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(strokeW);
        borderPaint.setColor(0x77E62EE6);
        final RectF rect = new RectF();

        return new Drawable() {
            @Override
            public void draw(@NonNull Canvas canvas) {
                rect.set(getBounds());
                rect.inset(strokeW * 0.5f, strokeW * 0.5f);
                canvas.drawRoundRect(rect, radius, radius, fillPaint);
                canvas.drawRoundRect(rect, radius, radius, borderPaint);
            }

            // Scale the built-in 196 fill alpha so 255 = as designed.
            @Override public void setAlpha(int alpha) { fillPaint.setAlpha(alpha * 196 / 255); }
            @Override public void setColorFilter(@Nullable android.graphics.ColorFilter colorFilter) { fillPaint.setColorFilter(colorFilter); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    public static Drawable createBrushedMagmaSteelPlate(float density) {
        int tileW = Math.max(32, Math.round(48f * density));
        int tileH = Math.max(24, Math.round(32f * density));
        Bitmap tile = Bitmap.createBitmap(tileW, tileH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tile);
        c.drawColor(0xFF151921);

        Paint grain = new Paint();
        grain.setStrokeWidth(1f);
        for (int y = 0; y < tileH; y++) {
            int delta = ((y * 37) % 15) - 7;
            int r = Math.max(12, Math.min(44, 21 + delta));
            int g = Math.max(15, Math.min(48, 25 + delta));
            int b = Math.max(22, Math.min(58, 33 + delta));
            grain.setColor(0xFF000000 | (r << 16) | (g << 8) | b);
            c.drawLine(0f, y, tileW, y, grain);
        }

        final BitmapShader shader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        final float radius = 12f * density;
        final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setShader(shader);
        fillPaint.setAlpha(196);
        final Paint rimOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
        rimOuter.setStyle(Paint.Style.STROKE);
        rimOuter.setStrokeWidth(Math.max(1.2f, 1.8f * density));
        rimOuter.setColor(0xFF5D6673);
        final Paint rimInner = new Paint(Paint.ANTI_ALIAS_FLAG);
        rimInner.setStyle(Paint.Style.STROKE);
        rimInner.setStrokeWidth(Math.max(0.8f, 1.0f * density));
        rimInner.setColor(0x66CBD5E1);
        final RectF rect = new RectF();
        final Paint vignette = new Paint(Paint.ANTI_ALIAS_FLAG);

        return new Drawable() {
            @Override
            public void draw(@NonNull Canvas canvas) {
                rect.set(getBounds());
                float pad = 1.2f * density;
                rect.inset(pad, pad);
                canvas.drawRoundRect(rect, radius, radius, fillPaint);

                if (vignette.getShader() == null && rect.height() > 0f) {
                    vignette.setShader(new LinearGradient(
                            0f, rect.top, 0f, rect.bottom,
                            new int[]{0x3894A3B8, 0x00000000, 0x44000000},
                            new float[]{0f, 0.25f, 1f},
                            Shader.TileMode.CLAMP));
                }
                canvas.drawRoundRect(rect, radius, radius, vignette);
                canvas.drawRoundRect(rect, radius, radius, rimOuter);
                rect.inset(4f * density, 4f * density);
                canvas.drawRoundRect(rect, Math.max(4f, radius - 3f * density), Math.max(4f, radius - 3f * density), rimInner);
            }

            // Scale the built-in 196 fill alpha so 255 = as designed.
            @Override public void setAlpha(int alpha) { fillPaint.setAlpha(alpha * 196 / 255); }
            @Override public void setColorFilter(@Nullable android.graphics.ColorFilter colorFilter) { fillPaint.setColorFilter(colorFilter); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    public static Drawable createAmberChassisPlate(float density) {
        GradientDrawable outer = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xC8282C33, 0xBE14161B, 0xCA0C0E12});
        outer.setCornerRadius(16f * density);
        outer.setStroke(Math.max(1, Math.round(1.2f * density)), 0x66FF6A1A);

        GradientDrawable inner = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xBA181B21, 0xB2111318, 0xC20A0C10});
        inner.setCornerRadius(14.5f * density);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{outer, inner});
        int inset = Math.max(1, Math.round(1.5f * density));
        ld.setLayerInset(1, inset, inset, inset, inset);
        return ld;
    }
}
