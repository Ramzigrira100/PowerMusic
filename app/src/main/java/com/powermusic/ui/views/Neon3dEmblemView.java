package com.powermusic.ui.views;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.R;

/**
 * Interactive 3D Neon Obsidian Emblem View.
 * Renders the PowerMusic 3D medallion with real perspective Camera tilt/spin,
 * holographic glass sheen, audio-reactive perimeter glow when playing,
 * and an elastic 360-degree 3D burst animation on tap (0% CPU when idle).
 */
public class Neon3dEmblemView extends View {

    private static final long TAP_ANIM_DURATION_MS = 960L;
    private static final long AMBIENT_PERIOD_MS = 3600L;

    private final Camera camera3d = new Camera();
    private final Matrix matrix3d = new Matrix();
    private final Matrix shaderMatrix = new Matrix();

    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint rimGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockwavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF discRect = new RectF();
    private final Path clipCirclePath = new Path();

    @Nullable
    private Bitmap scaledDiscBitmap;
    @Nullable
    private Shader rimSweepShader;
    @Nullable
    private Shader sheenLinearShader;

    private float viewSizePx = 0f;
    private float centerX = 0f;
    private float centerY = 0f;
    private float discRadius = 0f;

    private int primaryNeon = 0xFF00F5FF;
    private int secondaryNeon = 0xFF8B5CF6;
    private int tertiaryNeon = 0xFFFF4FD8;
    private boolean lightThemeMode = false;

    private boolean playing = false;
    private float smoothedBass = 0f;
    private float tapProgress = 0f;
    private boolean tapAnimating = false;
    private float pressScale = 1f;
    private float ambientPhase = 0f;
    private long lastBassUpdateMs = 0L;

    @Nullable
    private ValueAnimator tapAnimator;
    @Nullable
    private ValueAnimator ambientAnimator;

    public Neon3dEmblemView(Context context) {
        super(context);
        init();
    }

    public Neon3dEmblemView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public Neon3dEmblemView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(true);
        setFocusable(true);

        rimGlowPaint.setStyle(Paint.Style.STROKE);
        rimGlowPaint.setStrokeCap(Paint.Cap.ROUND);

        shockwavePaint.setStyle(Paint.Style.STROKE);
        sheenPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x66000000);
    }

    public void setPaletteColors(int primary, int secondary, int tertiary, boolean isLightTheme) {
        if (this.primaryNeon == primary
                && this.secondaryNeon == secondary
                && this.tertiaryNeon == tertiary
                && this.lightThemeMode == isLightTheme) {
            return;
        }
        this.primaryNeon = primary;
        this.secondaryNeon = secondary;
        this.tertiaryNeon = tertiary;
        this.lightThemeMode = isLightTheme;
        shadowPaint.setColor(isLightTheme ? 0x3D0F172A : 0x66000000);
        rebuildRimSweepShader();
        invalidate();
    }

    public void setPlaying(boolean isPlaying) {
        if (this.playing == isPlaying) {
            return;
        }
        this.playing = isPlaying;
        if (!isPlaying) {
            smoothedBass = 0f;
        }
        syncAmbientAnimator();
        invalidate();
    }

    public void setBassEnergy(float bassEnergy) {
        float clamped = Math.max(0f, Math.min(1f, bassEnergy));
        float bassAlpha = clamped > smoothedBass ? 0.55f : 0.18f;
        smoothedBass += (clamped - smoothedBass) * bassAlpha;
        long now = SystemClock.uptimeMillis();
        if (playing && isShown() && now - lastBassUpdateMs >= 16L) {
            lastBassUpdateMs = now;
            invalidate();
        }
    }

    public void triggerTap3dBurst() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (tapAnimator != null) {
            tapAnimator.cancel();
        }
        tapAnimating = true;
        tapProgress = 0f;

        tapAnimator = ValueAnimator.ofFloat(0f, 1f);
        tapAnimator.setDuration(TAP_ANIM_DURATION_MS);
        tapAnimator.setInterpolator(new DecelerateInterpolator(1.35f));
        tapAnimator.addUpdateListener(anim -> {
            tapProgress = (float) anim.getAnimatedValue();
            invalidate();
        });
        tapAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                tapAnimating = false;
                tapProgress = 0f;
                invalidate();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                tapAnimating = false;
                tapProgress = 0f;
            }
        });
        tapAnimator.start();
    }

    private void syncAmbientAnimator() {
        boolean shouldAnimate = playing && isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE && getVisibility() == VISIBLE;
        if (shouldAnimate) {
            if (ambientAnimator == null) {
                ambientAnimator = ValueAnimator.ofFloat(0f, 1f);
                ambientAnimator.setDuration(AMBIENT_PERIOD_MS);
                ambientAnimator.setRepeatCount(ValueAnimator.INFINITE);
                ambientAnimator.setRepeatMode(ValueAnimator.RESTART);
                ambientAnimator.setInterpolator(new LinearInterpolator());
                ambientAnimator.addUpdateListener(anim -> {
                    ambientPhase = (float) anim.getAnimatedValue();
                    invalidate();
                });
            }
            if (!ambientAnimator.isRunning()) {
                ambientAnimator.start();
            }
        } else {
            if (ambientAnimator != null && ambientAnimator.isRunning()) {
                ambientAnimator.cancel();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAmbientAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (ambientAnimator != null) {
            ambientAnimator.cancel();
        }
        if (tapAnimator != null) {
            tapAnimator.cancel();
        }
        tapAnimating = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncAmbientAnimator();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncAmbientAnimator();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        int availW = Math.max(1, w - getPaddingLeft() - getPaddingRight());
        int availH = Math.max(1, h - getPaddingTop() - getPaddingBottom());
        viewSizePx = Math.min(availW, availH);
        centerX = getPaddingLeft() + availW * 0.5f;
        centerY = getPaddingTop() + availH * 0.5f;
        discRadius = viewSizePx * 0.41f;

        discRect.set(
                centerX - discRadius,
                centerY - discRadius,
                centerX + discRadius,
                centerY + discRadius
        );

        clipCirclePath.reset();
        clipCirclePath.addCircle(centerX, centerY, discRadius, Path.Direction.CW);

        rebuildRimSweepShader();
        rimGlowPaint.setStrokeWidth(Math.max(2f, discRadius * 0.11f));

        float bandHalf = discRadius * 0.55f;
        sheenLinearShader = new LinearGradient(
                -bandHalf, -bandHalf, bandHalf, bandHalf,
                new int[] { 0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF },
                new float[] { 0f, 0.5f, 1f },
                Shader.TileMode.CLAMP
        );
        sheenPaint.setShader(sheenLinearShader);

        rebuildScaledArtworkBitmap();
    }

    private void rebuildRimSweepShader() {
        if (discRadius <= 1f) return;
        int[] sweepColors = new int[] {
                primaryNeon,
                secondaryNeon,
                tertiaryNeon,
                primaryNeon
        };
        rimSweepShader = new SweepGradient(centerX, centerY, sweepColors, new float[] { 0f, 0.36f, 0.72f, 1f });
        rimGlowPaint.setShader(rimSweepShader);
    }

    private void rebuildScaledArtworkBitmap() {
        int targetDiameter = Math.max(48, Math.round(discRadius * 2.38f));
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(getResources(), R.drawable.ic_launcher_art, bounds);

        int inSample = 1;
        while ((bounds.outWidth / inSample) >= targetDiameter * 2
                && (bounds.outHeight / inSample) >= targetDiameter * 2) {
            inSample *= 2;
        }

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = inSample;
        decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded = BitmapFactory.decodeResource(getResources(), R.drawable.ic_launcher_art, decodeOpts);
        if (decoded == null) {
            return;
        }

        Bitmap cropped = decoded;
        // Frame the full sculpted 3D bezel (~93% of ic_launcher_art) cleanly inside the rotating disc
        int srcW = decoded.getWidth();
        int srcH = decoded.getHeight();
        int cropSize = Math.max(16, Math.round(Math.min(srcW, srcH) * 0.93f));
        int cropX = Math.max(0, (srcW - cropSize) / 2);
        int cropY = Math.max(0, (srcH - cropSize) / 2);
        if (cropX + cropSize <= srcW && cropY + cropSize <= srcH) {
            cropped = Bitmap.createBitmap(decoded, cropX, cropY, cropSize, cropSize);
            if (cropped != decoded) {
                decoded.recycle();
            }
        }

        Bitmap old = scaledDiscBitmap;
        scaledDiscBitmap = Bitmap.createScaledBitmap(cropped, targetDiameter, targetDiameter, true);
        if (cropped != scaledDiscBitmap) {
            cropped.recycle();
        }
        if (old != null && old != scaledDiscBitmap) {
            old.recycle();
        }

        if (scaledDiscBitmap != null) {
            BitmapShader bs = new BitmapShader(scaledDiscBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix bm = new Matrix();
            float scale = (discRadius * 2.02f) / scaledDiscBitmap.getWidth();
            bm.setScale(scale, scale);
            bm.postTranslate(centerX - discRadius * 1.01f, centerY - discRadius * 1.01f);
            bs.setLocalMatrix(bm);
            artPaint.setShader(bs);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressScale = 0.91f;
            invalidate();
        } else if (action == MotionEvent.ACTION_UP) {
            pressScale = 1f;
            invalidate();
        } else if (action == MotionEvent.ACTION_CANCEL) {
            pressScale = 1f;
            invalidate();
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        triggerTap3dBurst();
        return super.performClick();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (discRadius <= 1f) {
            return;
        }

        float bassBoost = playing ? smoothedBass : 0f;
        float ambientRad = (float) (ambientPhase * Math.PI * 2.0);

        // Compute 3D perspective angles and elastic scale
        float rotY = 0f;
        float rotX = 0f;
        float rotZ = 0f;
        float animScale = pressScale;

        if (playing) {
            rotY += (float) (Math.sin(ambientRad) * 8.5f);
            rotX += (float) (Math.cos(ambientRad * 2f) * 5.0f);
            animScale *= (1f + bassBoost * 0.065f + (float) Math.sin(ambientRad * 2f) * 0.015f);
        }

        if (tapAnimating) {
            float t = tapProgress;
            // Full 360° 3D spin with expressive X-tilt and elastic bounce
            rotY += t * 360f;
            rotX += (float) (Math.sin(t * Math.PI * 2.0) * 16f);
            rotZ += (float) (Math.sin(t * Math.PI) * 8f);
            float bounce = (float) Math.sin(t * Math.PI);
            float settle = t > 0.72f ? (float) Math.sin((t - 0.72f) / 0.28f * Math.PI) * -0.05f : 0f;
            animScale *= (1f + bounce * 0.16f + settle);

            // Expanding neon shockwave ring burst on click
            float waveRadius = discRadius * (1.02f + t * 0.34f);
            int waveAlpha = Math.max(0, Math.min(255, Math.round((1f - t) * 210f)));
            shockwavePaint.setStrokeWidth(Math.max(1.5f, discRadius * 0.085f * (1f - t * 0.55f)));
            shockwavePaint.setColor((waveAlpha << 24) | (primaryNeon & 0x00FFFFFF));
            canvas.drawCircle(centerX, centerY, waveRadius, shockwavePaint);

            if (t > 0.12f) {
                float t2 = (t - 0.12f) / 0.88f;
                int wave2Alpha = Math.max(0, Math.min(255, Math.round((1f - t2) * 155f)));
                shockwavePaint.setStrokeWidth(Math.max(1f, discRadius * 0.055f * (1f - t2 * 0.5f)));
                shockwavePaint.setColor((wave2Alpha << 24) | (tertiaryNeon & 0x00FFFFFF));
                canvas.drawCircle(centerX, centerY, discRadius * (0.98f + t2 * 0.28f), shockwavePaint);
            }
        }

        // Outer neon perimeter glow when playing or spinning
        float haloStrength = tapAnimating
                ? 0.85f * (1f - tapProgress * 0.5f)
                : (playing ? (0.35f + bassBoost * 0.55f) : 0.14f);
        if (rimSweepShader != null) {
            shaderMatrix.reset();
            shaderMatrix.setRotate(ambientPhase * 360f + tapProgress * 540f, centerX, centerY);
            rimSweepShader.setLocalMatrix(shaderMatrix);
            rimGlowPaint.setAlpha(Math.max(24, Math.min(240, Math.round(haloStrength * 255f))));
            canvas.drawCircle(centerX, centerY, discRadius * 1.07f, rimGlowPaint);
        }

        // Subtle grounded drop shadow beneath 3D medallion
        canvas.drawCircle(centerX, centerY + discRadius * 0.09f, discRadius * 0.96f * animScale, shadowPaint);

        // Build 3D Camera projection matrix centered on view
        camera3d.save();
        camera3d.setLocation(0f, 0f, -12f);
        camera3d.rotateX(rotX);
        camera3d.rotateY(rotY);
        camera3d.rotateZ(rotZ);
        camera3d.getMatrix(matrix3d);
        camera3d.restore();

        matrix3d.preTranslate(-centerX, -centerY);
        matrix3d.postScale(animScale, animScale, centerX, centerY);
        matrix3d.postTranslate(centerX, centerY);

        int saveCount = canvas.save();
        canvas.concat(matrix3d);
        canvas.clipPath(clipCirclePath);

        if (scaledDiscBitmap != null) {
            canvas.drawCircle(centerX, centerY, discRadius, artPaint);
        } else {
            artPaint.setColor(0xFF0A1124);
            canvas.drawCircle(centerX, centerY, discRadius, artPaint);
        }

        // Diagonal holographic specular sheen sweep during click burst or playback tilt
        if (tapAnimating || playing) {
            float sweepOffset = tapAnimating
                    ? (-discRadius * 1.6f + tapProgress * discRadius * 3.2f)
                    : (float) (Math.sin(ambientRad) * discRadius * 0.7f);
            int sheenAlpha = tapAnimating
                    ? Math.round((float) Math.sin(tapProgress * Math.PI) * 185f)
                    : Math.round((0.18f + bassBoost * 0.25f) * 140f);
            if (sheenAlpha > 4) {
                canvas.save();
                canvas.translate(centerX + sweepOffset, centerY + sweepOffset * 0.35f);
                sheenPaint.setAlpha(Math.max(0, Math.min(255, sheenAlpha)));
                canvas.drawCircle(0f, 0f, discRadius * 1.1f, sheenPaint);
                canvas.restore();
            }
        }

        canvas.restoreToCount(saveCount);
    }
}
