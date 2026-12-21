package com.powermusic.util;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Coordinates interactive Touch & Edge Gestures on the player hero card plus lifecycle-safe
 * Accelerometer / Proximity sensor gestures (Shake -> Harmonic Next, Flip Face-Down -> Pause,
 * Flat Desk -> Smart Desk Low-Power Dim Mode, Proximity Wave -> Skip Next).
 */
public class GestureControlHelper implements SensorEventListener {

    public enum MotionEventKind {
        NONE,
        SHAKE_IMPULSE,
        FLIP_FACE_DOWN,
        SMART_DESK_FLAT_ENTER,
        SMART_DESK_FLAT_EXIT
    }

    public interface Callbacks {
        void onSwipeNext();
        void onSwipePrevious();
        void onDoubleTapPlayPause();
        void onSeekRelativeMs(long deltaMs);
        void onAdjustGlowPercent(int deltaPercent);
        void onAdjustVolumeSteps(int deltaSteps);
        void onTwoFingerTapToggleMeters();
        void onShakeHarmonicNext();
        void onFlipFaceDownPause();
        void onProximityWaveNext();
        void onSmartDeskDimChanged(boolean dimmed);
    }

    /**
     * Stateful pure detector for accelerometer motion events (unit-testable without real Android sensors).
     */
    public static final class MotionClassifier {
        private static final float SHAKE_DELTA_THRESHOLD = 14.5f;
        private static final long SHAKE_COOLDOWN_MS = 1800L;
        private static final long FLIP_HOLD_MS = 450L;
        private static final long DESK_HOLD_MS = 5500L;

        private long lastShakeAtMs = 0L;
        private long faceDownSinceMs = 0L;
        private boolean flipTriggered = false;
        private long flatSinceMs = 0L;
        private boolean smartDeskActive = false;

        public void reset() {
            lastShakeAtMs = 0L;
            faceDownSinceMs = 0L;
            flipTriggered = false;
            flatSinceMs = 0L;
            smartDeskActive = false;
        }

        public boolean isSmartDeskActive() {
            return smartDeskActive;
        }

        @NonNull
        public MotionEventKind evaluate(
                float ax,
                float ay,
                float az,
                long nowMs,
                boolean shakeEnabled,
                boolean flipEnabled,
                boolean smartDeskEnabled) {
            float mag = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            float linAccel = Math.abs(mag - SensorManager.GRAVITY_EARTH);

            if (shakeEnabled && linAccel > SHAKE_DELTA_THRESHOLD && (nowMs - lastShakeAtMs) > SHAKE_COOLDOWN_MS) {
                lastShakeAtMs = nowMs;
                flatSinceMs = 0L;
                return MotionEventKind.SHAKE_IMPULSE;
            }

            if (flipEnabled) {
                boolean upsideDown = az < -7.4f && Math.abs(ax) < 4.5f && Math.abs(ay) < 4.5f;
                if (upsideDown) {
                    if (faceDownSinceMs == 0L) {
                        faceDownSinceMs = nowMs;
                    } else if (!flipTriggered && (nowMs - faceDownSinceMs) >= FLIP_HOLD_MS) {
                        flipTriggered = true;
                        return MotionEventKind.FLIP_FACE_DOWN;
                    }
                } else {
                    faceDownSinceMs = 0L;
                    flipTriggered = false;
                }
            } else {
                faceDownSinceMs = 0L;
                flipTriggered = false;
            }

            if (smartDeskEnabled) {
                boolean isFlatUp = Math.abs(ax) < 1.3f && Math.abs(ay) < 1.3f && az > 8.7f && linAccel < 0.7f;
                if (isFlatUp) {
                    if (flatSinceMs == 0L) {
                        flatSinceMs = nowMs;
                    } else if (!smartDeskActive && (nowMs - flatSinceMs) >= DESK_HOLD_MS) {
                        smartDeskActive = true;
                        return MotionEventKind.SMART_DESK_FLAT_ENTER;
                    }
                } else {
                    flatSinceMs = 0L;
                    if (smartDeskActive) {
                        smartDeskActive = false;
                        return MotionEventKind.SMART_DESK_FLAT_EXIT;
                    }
                }
            } else if (smartDeskActive) {
                smartDeskActive = false;
                flatSinceMs = 0L;
                return MotionEventKind.SMART_DESK_FLAT_EXIT;
            }

            return MotionEventKind.NONE;
        }
    }

    private final Context appContext;
    private final Callbacks callbacks;
    private final MotionClassifier motionClassifier = new MotionClassifier();
    private final float density;

    private SensorManager sensorManager;
    private Sensor accelSensor;
    private Sensor proximitySensor;
    private boolean sensorsRegistered = false;

    private boolean touchGesturesEnabled = true;
    private boolean edgeSwipesEnabled = true;
    private boolean shakeNextEnabled = false;
    private boolean flipPauseEnabled = true;
    private boolean proximityWaveEnabled = false;
    private boolean smartDeskModeEnabled = true;

    private long proxNearMs = 0L;
    private long lastProxWaveAtMs = 0L;

    public GestureControlHelper(@NonNull Context context, @NonNull Callbacks callbacks) {
        this.appContext = context.getApplicationContext();
        this.callbacks = callbacks;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    public void updateSettings(
            boolean touchGestures,
            boolean edgeSwipes,
            boolean shakeNext,
            boolean flipPause,
            boolean proximityWave,
            boolean smartDeskMode) {
        this.touchGesturesEnabled = touchGestures;
        this.edgeSwipesEnabled = edgeSwipes;
        this.shakeNextEnabled = shakeNext;
        this.flipPauseEnabled = flipPause;
        this.proximityWaveEnabled = proximityWave;
        this.smartDeskModeEnabled = smartDeskMode;
        if (!smartDeskMode && motionClassifier.isSmartDeskActive()) {
            motionClassifier.reset();
            callbacks.onSmartDeskDimChanged(false);
        }
    }

    public void attachTouchSurface(@Nullable View heroCard) {
        if (heroCard == null) return;
        final GestureDetector detector = new GestureDetector(appContext, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(@NonNull MotionEvent e) {
                return false;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (!touchGesturesEnabled) return false;
                int w = Math.max(1, heroCard.getWidth());
                float frac = e.getX() / w;
                if (frac < 0.30f) {
                    callbacks.onSeekRelativeMs(-10_000L);
                } else if (frac > 0.70f) {
                    callbacks.onSeekRelativeMs(10_000L);
                } else {
                    callbacks.onDoubleTapPlayPause();
                }
                return true;
            }

            @Override
            public boolean onFling(@Nullable MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY) {
                if (!touchGesturesEnabled || e1 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                float minDist = 64f * density;
                if (Math.abs(dx) > minDist && Math.abs(dx) > Math.abs(dy) * 1.35f && Math.abs(velocityX) > 350f * density) {
                    if (dx < 0) {
                        callbacks.onSwipeNext();
                    } else {
                        callbacks.onSwipePrevious();
                    }
                    return true;
                }
                return false;
            }
        });

        heroCard.setOnTouchListener(new View.OnTouchListener() {
            private float edgeStartX = 0f;
            private float edgeStartY = 0f;
            private float edgeAccumY = 0f;
            private int activeEdgeMode = 0; // 0=none, 1=left glow, 2=right volume
            private long twoFingerDownMs = 0L;
            private boolean twoFingerCandidate = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                boolean handled = detector.onTouchEvent(event);
                int action = event.getActionMasked();

                if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2 && touchGesturesEnabled) {
                    twoFingerCandidate = true;
                    twoFingerDownMs = SystemClock.uptimeMillis();
                } else if (action == MotionEvent.ACTION_POINTER_UP && twoFingerCandidate) {
                    if (SystemClock.uptimeMillis() - twoFingerDownMs <= 300L) {
                        callbacks.onTwoFingerTapToggleMeters();
                        twoFingerCandidate = false;
                        return true;
                    }
                    twoFingerCandidate = false;
                }

                if (!edgeSwipesEnabled) {
                    return handled;
                }

                int w = Math.max(1, v.getWidth());
                switch (action) {
                    case MotionEvent.ACTION_DOWN:
                        edgeStartX = event.getX();
                        edgeStartY = event.getY();
                        edgeAccumY = 0f;
                        activeEdgeMode = 0;
                        twoFingerCandidate = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (event.getPointerCount() == 1) {
                            float dx = event.getX() - edgeStartX;
                            float dy = event.getY() - edgeStartY;
                            if (activeEdgeMode == 0 && Math.abs(dy) > 18f * density && Math.abs(dy) > Math.abs(dx) * 1.4f) {
                                float xFrac = edgeStartX / w;
                                if (xFrac < 0.16f) {
                                    activeEdgeMode = 1;
                                } else if (xFrac > 0.84f) {
                                    activeEdgeMode = 2;
                                }
                                if (activeEdgeMode != 0) {
                                    ViewParent parent = v.getParent();
                                    if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                                    edgeStartY = event.getY();
                                }
                            }
                            if (activeEdgeMode != 0) {
                                float deltaY = edgeStartY - event.getY(); // up = positive
                                edgeStartY = event.getY();
                                edgeAccumY += deltaY;
                                float stepPx = (activeEdgeMode == 1 ? 8f : 18f) * density;
                                int steps = (int) (edgeAccumY / stepPx);
                                if (steps != 0) {
                                    edgeAccumY -= steps * stepPx;
                                    if (activeEdgeMode == 1) {
                                        callbacks.onAdjustGlowPercent(steps * 4);
                                    } else {
                                        callbacks.onAdjustVolumeSteps(steps);
                                    }
                                }
                                return true;
                            }
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (activeEdgeMode != 0) {
                            ViewParent parent = v.getParent();
                            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
                            activeEdgeMode = 0;
                            return true;
                        }
                        break;
                    default:
                        break;
                }
                return handled;
            }
        });
    }

    public void startSensors() {
        boolean needAccel = shakeNextEnabled || flipPauseEnabled || smartDeskModeEnabled;
        boolean needProx = proximityWaveEnabled;
        if (!needAccel && !needProx) {
            stopSensors();
            return;
        }
        if (sensorManager == null) {
            sensorManager = (SensorManager) appContext.getSystemService(Context.SENSOR_SERVICE);
        }
        if (sensorManager == null) return;
        stopSensors();
        boolean reg = false;
        if (needAccel) {
            accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (accelSensor != null) {
                reg |= sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI);
            }
        }
        if (needProx) {
            proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
            if (proximitySensor != null) {
                reg |= sensorManager.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_UI);
            }
        }
        sensorsRegistered = reg;
    }

    public void stopSensors() {
        if (sensorManager != null && sensorsRegistered) {
            try {
                sensorManager.unregisterListener(this);
            } catch (Throwable ignored) {}
        }
        sensorsRegistered = false;
        motionClassifier.reset();
        proxNearMs = 0L;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null || event.values == null) return;
        long now = SystemClock.uptimeMillis();
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_ACCELEROMETER && event.values.length >= 3) {
            MotionEventKind kind = motionClassifier.evaluate(
                    event.values[0], event.values[1], event.values[2],
                    now, shakeNextEnabled, flipPauseEnabled, smartDeskModeEnabled);
            switch (kind) {
                case SHAKE_IMPULSE:
                    callbacks.onShakeHarmonicNext();
                    break;
                case FLIP_FACE_DOWN:
                    callbacks.onFlipFaceDownPause();
                    break;
                case SMART_DESK_FLAT_ENTER:
                    callbacks.onSmartDeskDimChanged(true);
                    break;
                case SMART_DESK_FLAT_EXIT:
                    callbacks.onSmartDeskDimChanged(false);
                    break;
                case NONE:
                default:
                    break;
            }
        } else if (type == Sensor.TYPE_PROXIMITY && event.values.length >= 1 && proximityWaveEnabled) {
            float maxRange = event.sensor.getMaximumRange();
            boolean isNear = event.values[0] < Math.min(2.5f, Math.max(1.0f, maxRange * 0.5f));
            if (isNear) {
                proxNearMs = now;
            } else if (proxNearMs > 0L) {
                long hold = now - proxNearMs;
                proxNearMs = 0L;
                if (hold <= 900L && (now - lastProxWaveAtMs) > 2200L) {
                    lastProxWaveAtMs = now;
                    callbacks.onProximityWaveNext();
                }
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // No action required
    }
}
