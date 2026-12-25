package com.powermusic.util;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import com.powermusic.model.Track;
import com.powermusic.ui.theme.NeonPalette;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Generates an animated 720x1280 H.264 MP4 Story/Reel video synced with the track's neon palette,
 * rotating vinyl artwork, 42-band spectrum bars, and True Lossless badge, then launches Share Sheet.
 */
public final class NeonReelExporter {
    public static final int REEL_WIDTH = 720;
    public static final int REEL_HEIGHT = 1280;
    private static final int FPS = 30;
    private static final int TOTAL_FRAMES = 150; // 5.0 seconds
    private static final int BIT_RATE = 3_400_000;

    public interface ExportCallback {
        void onComplete(boolean success, @Nullable String message);
    }

    private NeonReelExporter() {}

    public static void exportAndShareReelAsync(
            @NonNull Context context,
            @NonNull Track track,
            @Nullable Bitmap albumArt,
            @NonNull NeonPalette palette,
            @Nullable float[] spectrum,
            int glowPercent,
            @NonNull String presetName,
            @NonNull String losslessBadge,
            @NonNull ExecutorService executor,
            @Nullable ExportCallback callback) {
        final Context appCtx = context.getApplicationContext();
        Bitmap artCopy = null;
        if (albumArt != null && !albumArt.isRecycled()) {
            try {
                artCopy = albumArt.copy(Bitmap.Config.ARGB_8888, false);
            } catch (OutOfMemoryError oom) {
                artCopy = null; // render with placeholder instead of crashing
            }
        }
        final Bitmap safeArtCopy = artCopy;
        final float[] spectrumCopy = spectrum != null ? spectrum.clone() : null;
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            Uri sharedUri = null;
            String errMsg = null;
            try {
                sharedUri = encodeReelToCache(
                        appCtx,
                        track,
                        safeArtCopy,
                        palette,
                        spectrumCopy,
                        glowPercent,
                        presetName,
                        losslessBadge
                );
            } catch (Throwable t) {
                errMsg = t.getMessage();
            } finally {
                if (safeArtCopy != null && !safeArtCopy.isRecycled()) {
                    safeArtCopy.recycle();
                }
            }

            final Uri finalUri = sharedUri;
            final String finalErr = errMsg;
            mainHandler.post(() -> {
                boolean shared = finalUri != null && launchVideoShareIntent(context, track, finalUri);
                if (callback != null) {
                    callback.onComplete(shared, finalErr);
                }
            });
        });
    }

    @Nullable
    private static Uri encodeReelToCache(
            @NonNull Context context,
            @NonNull Track track,
            @Nullable Bitmap albumArt,
            @NonNull NeonPalette palette,
            @Nullable float[] spectrum,
            int glowPercent,
            @NonNull String presetName,
            @NonNull String losslessBadge) throws Exception {
        File outDir = new File(context.getCacheDir(), "shared_reels");
        if (!outDir.exists() && !outDir.mkdirs()) {
            return null;
        }
        // Unique name per export so a new reel never overwrites/deletes a
        // file a previous share target may still be reading; prune only
        // stale reels (older than 1 h) to bound cache growth.
        pruneStaleFiles(outDir, ".mp4");
        File outFile = new File(outDir,
                "powermusic_reel_" + System.currentTimeMillis() + ".mp4");

        MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, REEL_WIDTH, REEL_HEIGHT);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        MediaCodec codec = null;
        MediaMuxer muxer = null;
        Surface inputSurface = null;
        boolean muxerStarted = false;
        boolean[] eosReached = {false};

        try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            inputSurface = codec.createInputSurface();
            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            codec.start();

            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
            int videoTrackIndex = -1;

            for (int frame = 0; frame < TOTAL_FRAMES; frame++) {
                float progress = frame / (float) Math.max(1, TOTAL_FRAMES - 1);
                Canvas canvas = inputSurface.lockCanvas(null);
                try {
                    renderReelFrame(
                            canvas,
                            REEL_WIDTH,
                            REEL_HEIGHT,
                            track,
                            albumArt,
                            palette,
                            progress,
                            spectrum,
                            glowPercent,
                            presetName,
                            losslessBadge
                    );
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas);
                }
                muxerStarted = drainEncoder(codec, muxer, bufferInfo, false, new int[]{videoTrackIndex}, muxerStarted, eosReached);
                if (videoTrackIndex < 0 && muxerStarted) {
                    videoTrackIndex = 0;
                }
            }

            codec.signalEndOfInputStream();
            muxerStarted = drainEncoder(codec, muxer, bufferInfo, true, new int[]{videoTrackIndex}, muxerStarted, eosReached);
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Throwable ignored) {}
                try { codec.release(); } catch (Throwable ignored) {}
            }
            if (inputSurface != null) {
                try { inputSurface.release(); } catch (Throwable ignored) {}
            }
            if (muxer != null) {
                if (muxerStarted) {
                    try { muxer.stop(); } catch (Throwable ignored) {}
                }
                try { muxer.release(); } catch (Throwable ignored) {}
            }
        }

        if (!eosReached[0]) {
            // Encoder never delivered EOS (deadline hit): the MP4 is
            // incomplete, so do not hand it to the share sheet.
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
            return null;
        }
        if (!outFile.exists() || outFile.length() <= 0L) {
            return null;
        }
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", outFile);
    }

    private static boolean drainEncoder(
            MediaCodec codec,
            MediaMuxer muxer,
            MediaCodec.BufferInfo bufferInfo,
            boolean endOfStream,
            int[] trackIdxRef,
            boolean muxerStarted,
            boolean[] eosReached) {
        final int timeoutUs = endOfStream ? 10_000 : 2_000;
        // Hard deadline: a wedged encoder must not spin this loop (and
        // pin the export executor) forever waiting for EOS.
        final long deadlineMs = System.currentTimeMillis() + (endOfStream ? 5_000L : 2_000L);
        while (true) {
            if (System.currentTimeMillis() >= deadlineMs) break;
            int outIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs);
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break;
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    MediaFormat newFormat = codec.getOutputFormat();
                    trackIdxRef[0] = muxer.addTrack(newFormat);
                    muxer.start();
                    muxerStarted = true;
                }
            } else if (outIndex >= 0) {
                ByteBuffer encoded = codec.getOutputBuffer(outIndex);
                if (encoded != null) {
                    if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0;
                    }
                    if (bufferInfo.size > 0 && muxerStarted) {
                        encoded.position(bufferInfo.offset);
                        encoded.limit(bufferInfo.offset + bufferInfo.size);
                        muxer.writeSampleData(Math.max(0, trackIdxRef[0]), encoded, bufferInfo);
                    }
                }
                codec.releaseOutputBuffer(outIndex, false);
                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    eosReached[0] = true;
                    break;
                }
            }
        }
        return muxerStarted;
    }

    /**
     * Pure Canvas renderer for a single vertical Reel frame (also used directly in unit tests).
     */
    public static void renderReelFrame(
            @NonNull Canvas canvas,
            int width,
            int height,
            @NonNull Track track,
            @Nullable Bitmap albumArt,
            @NonNull NeonPalette palette,
            float progress,
            @Nullable float[] spectrum,
            int glowPercent,
            @NonNull String presetName,
            @NonNull String losslessBadge) {
        float t = Math.max(0f, Math.min(1f, progress));
        float glowScale = Math.max(0.25f, Math.min(1.50f, glowPercent / 100f));

        // 1. Background canvas gradient
        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        bgPaint.setShader(new LinearGradient(
                0f, 0f, width, height,
                new int[]{palette.canvasStart, palette.canvasCenter, palette.canvasEnd},
                null, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, bgPaint);

        // 2. Pulsing neon ambient aura
        float pulse = 0.85f + 0.15f * (float) Math.sin(t * Math.PI * 6.0);
        Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        int orbAlpha = Math.max(24, Math.min(190, Math.round(78 * pulse * glowScale)));
        orbPaint.setShader(new RadialGradient(
                width * 0.5f, height * 0.36f, width * 0.62f,
                new int[]{NeonPalette.withAlpha(palette.primaryNeon, orbAlpha),
                        NeonPalette.withAlpha(palette.secondaryNeon, Math.round(orbAlpha * 0.45f)),
                        0x00000000},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(width * 0.5f, height * 0.36f, width * 0.62f, orbPaint);

        // 3. Outer glass bezel
        RectF cardRect = new RectF(40f, 64f, width - 40f, height - 64f);
        Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        cardPaint.setColor(NeonPalette.withAlpha(palette.cardGlassCenter, 0xCC));
        canvas.drawRoundRect(cardRect, 40f, 40f, cardPaint);

        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(3.2f);
        borderPaint.setShader(new LinearGradient(
                cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                palette.primaryNeon, palette.secondaryNeon, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(cardRect, 40f, 40f, borderPaint);

        // 4. Spinning circular album vinyl disc
        float discCx = width * 0.5f;
        float discCy = height * 0.34f;
        float discR = width * 0.27f;

        Paint vinylRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        vinylRim.setColor(0xFF12101B);
        canvas.drawCircle(discCx, discCy, discR + 18f, vinylRim);

        Paint discRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        discRing.setStyle(Paint.Style.STROKE);
        discRing.setStrokeWidth(4f);
        discRing.setColor(NeonPalette.withAlpha(palette.secondaryNeon, 0xCC));
        canvas.drawCircle(discCx, discCy, discR + 18f, discRing);

        canvas.save();
        canvas.rotate(t * 360f, discCx, discCy);
        Path clip = new Path();
        clip.addCircle(discCx, discCy, discR, Path.Direction.CW);
        canvas.clipPath(clip);
        RectF artRect = new RectF(discCx - discR, discCy - discR, discCx + discR, discCy + discR);
        if (albumArt != null && !albumArt.isRecycled()) {
            canvas.drawBitmap(albumArt, null, artRect, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        } else {
            Paint placeholder = new Paint(Paint.ANTI_ALIAS_FLAG);
            placeholder.setShader(new LinearGradient(
                    artRect.left, artRect.top, artRect.right, artRect.bottom,
                    palette.primaryNeon, palette.tertiaryGlow, Shader.TileMode.CLAMP));
            canvas.drawRect(artRect, placeholder);
        }
        canvas.restore();

        // Center spindle cap
        Paint spindlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        spindlePaint.setColor(palette.canvasStart);
        canvas.drawCircle(discCx, discCy, 18f, spindlePaint);
        spindlePaint.setColor(palette.secondaryNeon);
        canvas.drawCircle(discCx, discCy, 7f, spindlePaint);

        // 5. Title & Artist
        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setColor(0xFFF8FAFC);
        titlePaint.setTextSize(42f);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        canvas.drawText(ellipsize(track.getTitle(), 24), discCx, height * 0.59f, titlePaint);

        Paint artistPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        artistPaint.setColor(0xFFCBD5E1);
        artistPaint.setTextSize(28f);
        artistPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(ellipsize(track.getArtist(), 30), discCx, height * 0.635f, artistPaint);

        // 6. Animated 42-band neon spectrum
        int barCount = 42;
        float specLeft = 86f;
        float specRight = width - 86f;
        float specBaseY = height * 0.78f;
        float slot = (specRight - specLeft) / barCount;
        Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        barPaint.setShader(new LinearGradient(
                specLeft, 0f, specRight, 0f,
                palette.primaryNeon, palette.secondaryNeon, Shader.TileMode.CLAMP));
        for (int i = 0; i < barCount; i++) {
            float baseLvl = (spectrum != null && spectrum.length > 0)
                    ? spectrum[Math.min(spectrum.length - 1, (i * spectrum.length) / barCount)]
                    : 0.45f;
            float anim = 0.45f + 0.55f * Math.abs((float) Math.sin(t * Math.PI * 8.0 + i * 0.35));
            float barH = 18f + 130f * Math.max(0.12f, Math.min(1f, baseLvl * 0.75f + anim * 0.45f));
            float cx = specLeft + i * slot + slot * 0.5f;
            canvas.drawRoundRect(
                    new RectF(cx - slot * 0.28f, specBaseY - barH, cx + slot * 0.28f, specBaseY),
                    5f, 5f, barPaint);
        }

        // 7. Animated progress line
        Paint trackLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        trackLinePaint.setColor(0x33FFFFFF);
        canvas.drawRoundRect(new RectF(90f, height * 0.825f, width - 90f, height * 0.831f), 4f, 4f, trackLinePaint);
        trackLinePaint.setColor(palette.secondaryNeon);
        canvas.drawRoundRect(
                new RectF(90f, height * 0.825f, 90f + (width - 180f) * t, height * 0.831f),
                4f, 4f, trackLinePaint);

        // 8. Source-container verdict + Preset badge (no purity claim)
        Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        badgeBg.setColor(NeonPalette.withAlpha(palette.primaryNeon, 0x3D));
        RectF badgeRect = new RectF(88f, height * 0.855f, width - 88f, height * 0.905f);
        canvas.drawRoundRect(badgeRect, 30f, 30f, badgeBg);

        Paint badgeTxt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        badgeTxt.setColor(0xFFFFFFFF);
        badgeTxt.setTextSize(20f);
        badgeTxt.setTextAlign(Paint.Align.CENTER);
        badgeTxt.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        String badge = String.format(Locale.US, "%s • %s • EQ %s",
                losslessBadge, track.getQualityBadgeText(), presetName.toUpperCase(Locale.US));
        canvas.drawText(ellipsize(badge, 46), discCx, badgeRect.centerY() + 7f, badgeTxt);

        // 9. Footer watermark
        Paint footerPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        footerPaint.setColor(palette.secondaryNeon);
        footerPaint.setTextSize(20f);
        footerPaint.setTextAlign(Paint.Align.CENTER);
        footerPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        canvas.drawText("POWERMUSIC • 4K AUDIO ENGINE", discCx, height - 88f, footerPaint);
    }

    private static boolean launchVideoShareIntent(@NonNull Context context, @NonNull Track track, @NonNull Uri uri) {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("video/mp4");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_TEXT, track.getTitle() + " - " + track.getArtist() + " #PowerMusic");
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(share, "Share Neon Reel Video");
            if (!(context instanceof android.app.Activity)) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(chooser);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void pruneStaleFiles(File dir, String suffix) {
        try {
            long staleBeforeMs = System.currentTimeMillis() - 3_600_000L;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(suffix)
                        && f.lastModified() < staleBeforeMs) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String ellipsize(@Nullable String s, int max) {
        if (s == null) return "";
        String trimmed = s.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, Math.max(1, max - 1)) + "…";
    }
}
