package com.powermusic.util;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Battery-aware Haptic Bass Sync: translates sharp sub-bass beat onsets
 * into subtle micro-vibration pulses offloaded onto a single background worker.
 */
public final class HapticBassSync {
    private static final long MIN_BEAT_INTERVAL_MS = 125L;

    private final Vibrator vibrator;
    private final AtomicBoolean pulsePending = new AtomicBoolean(false);
    private final AtomicBoolean shutDown = new AtomicBoolean(false);
    private final ExecutorService hapticExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NeonHapticWorker");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private float smoothedBass = 0f;
    private long lastPulseMs = 0L;

    public HapticBassSync(Context context) {
        Vibrator resolved = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) resolved = vm.getDefaultVibrator();
            } else {
                resolved = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            }
        } catch (Throwable ignored) {}
        this.vibrator = resolved;
    }

    public boolean isHardwareAvailable() {
        try {
            return vibrator != null && vibrator.hasVibrator();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Permanently stops this instance: rejects further pulses, cancels any
     * ongoing vibration and terminates the worker thread. Idempotent and
     * safe to call from any thread; a shut-down instance cannot be reused.
     */
    public void shutdown() {
        if (!shutDown.compareAndSet(false, true)) return;
        pulsePending.set(false);
        try {
            hapticExecutor.shutdownNow();
        } catch (Throwable ignored) {}
        try {
            if (vibrator != null) vibrator.cancel();
        } catch (Throwable ignored) {}
    }

    public boolean isShutdown() {
        return shutDown.get();
    }

    public void onBassSample(float bassEnergy, boolean enabled, boolean allowedByPowerTier) {
        if (shutDown.get() || !enabled || !allowedByPowerTier || vibrator == null || !Float.isFinite(bassEnergy)) {
            smoothedBass *= 0.85f;
            return;
        }
        long now = SystemClock.uptimeMillis();
        float delta = bassEnergy - smoothedBass;
        smoothedBass = smoothedBass * 0.78f + bassEnergy * 0.22f;

        if (bassEnergy > 0.58f && delta > 0.13f && (now - lastPulseMs) >= MIN_BEAT_INTERVAL_MS) {
            lastPulseMs = now;
            final int amp = Math.max(35, Math.min(185, Math.round(bassEnergy * 180f)));
            if (pulsePending.compareAndSet(false, true)) {
                try {
                    hapticExecutor.execute(() -> {
                        try {
                            if (shutDown.get()) return;
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                vibrator.vibrate(VibrationEffect.createOneShot(18L, amp));
                            } else {
                                vibrator.vibrate(18L);
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            pulsePending.set(false);
                        }
                    });
                } catch (Throwable ignored) {
                    pulsePending.set(false);
                }
            }
        }
    }
}
