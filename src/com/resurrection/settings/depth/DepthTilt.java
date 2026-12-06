/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;

/**
 * The phone's tilt for the stage, filtered the way the lock screen's clock plane filters it: a
 * 90 ms low-pass, a recentre after 1.2 s held still, a small dead zone, and full tilt at 18
 * degrees. Reports -1 to 1 across, and 0.6 of that up and down. Frames run only while the
 * offset is still moving.
 */
final class DepthTilt implements SensorEventListener, Choreographer.FrameCallback {
    interface Listener {
        void onTilt(float x, float y);
    }

    private static final float LOW_PASS_MS = 90f;
    private static final float STILL_DEGREES_PER_S = 6f;
    private static final long STILL_NS = 1_200_000_000L;
    private static final float RECENTRE_MS = 400f;
    private static final float FOLLOW_MS = 60f;
    private static final float MAX_FRAME_MS = 50f;
    private static final float DEAD_ZONE_DEGREES = 0.4f;
    private static final float MAX_TILT_DEGREES = 18f;
    private static final float Y_RATIO = 0.6f;
    private static final float SETTLED = 0.002f;

    private final SensorManager mSensors;
    private final Sensor mSensor;
    private final Context mContext;
    private final Listener mListener;
    private final float[] mRotation = new float[9];
    private final float[] mOrientation = new float[3];
    private boolean mRunning;
    private boolean mFirst;
    private boolean mFrameScheduled;
    private int mDisplayRotation;
    private long mLastSampleNs;
    private long mStillSinceNs;
    private long mLastFrameNs;
    private float mFilteredX;
    private float mFilteredY;
    private float mReferenceX;
    private float mReferenceY;
    private float mTargetX;
    private float mTargetY;
    private float mX;
    private float mY;

    DepthTilt(Context context, Listener listener) {
        mContext = context;
        mListener = listener;
        mSensors = context.getSystemService(SensorManager.class);
        mSensor = mSensors != null
                ? mSensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) : null;
    }

    boolean isAvailable() {
        return mSensor != null;
    }

    boolean isRunning() {
        return mRunning;
    }

    void start() {
        if (mRunning || mSensor == null) {
            return;
        }
        mDisplayRotation = Surface.ROTATION_0;
        try {
            final Display display = mContext.getDisplay();
            if (display != null) {
                mDisplayRotation = display.getRotation();
            }
        } catch (UnsupportedOperationException e) {
            // Not a visual context: upright.
        }
        mFirst = true;
        mRunning = mSensors.registerListener(this, mSensor, SensorManager.SENSOR_DELAY_GAME);
    }

    /** Stops the sensor and puts the clock back in the middle. */
    void stop() {
        if (mRunning) {
            mSensors.unregisterListener(this);
            mRunning = false;
        }
        if (mFrameScheduled) {
            Choreographer.getInstance().removeFrameCallback(this);
            mFrameScheduled = false;
        }
        mTargetX = mTargetY = mX = mY = 0f;
        mLastFrameNs = 0;
        mListener.onTilt(0f, 0f);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!mRunning) {
            return;
        }
        SensorManager.getRotationMatrixFromVector(mRotation, event.values);
        SensorManager.getOrientation(mRotation, mOrientation);
        final float pitch = (float) Math.toDegrees(mOrientation[1]);
        final float roll = (float) Math.toDegrees(mOrientation[2]);
        float rawX = roll;
        float rawY = pitch;
        if (mDisplayRotation == Surface.ROTATION_90) {
            rawX = -pitch;
            rawY = roll;
        } else if (mDisplayRotation == Surface.ROTATION_180) {
            rawX = -roll;
            rawY = -pitch;
        } else if (mDisplayRotation == Surface.ROTATION_270) {
            rawX = pitch;
            rawY = -roll;
        }
        final long now = event.timestamp;
        if (mFirst) {
            mFilteredX = mReferenceX = rawX;
            mFilteredY = mReferenceY = rawY;
            mLastSampleNs = mStillSinceNs = now;
            mFirst = false;
            return;
        }
        final float dtMs = (now - mLastSampleNs) / 1_000_000f;
        mLastSampleNs = now;
        if (dtMs <= 0f) {
            return;
        }
        final float lowPass = 1f - (float) Math.exp(-dtMs / LOW_PASS_MS);
        final float stepX = lowPass * (rawX - mFilteredX);
        final float stepY = lowPass * (rawY - mFilteredY);
        mFilteredX += stepX;
        mFilteredY += stepY;
        final float speed = (float) Math.hypot(stepX, stepY) * 1000f / dtMs;
        if (speed > STILL_DEGREES_PER_S) {
            mStillSinceNs = now;
        } else if (now - mStillSinceNs >= STILL_NS) {
            final float recentre = 1f - (float) Math.exp(-dtMs / RECENTRE_MS);
            mReferenceX += recentre * (mFilteredX - mReferenceX);
            mReferenceY += recentre * (mFilteredY - mReferenceY);
        }
        mTargetX = -clamp(deadZone(mFilteredX - mReferenceX) / MAX_TILT_DEGREES);
        mTargetY = -clamp(deadZone(mFilteredY - mReferenceY) / MAX_TILT_DEGREES) * Y_RATIO;
        if (!settled() && !mFrameScheduled) {
            mFrameScheduled = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        mFrameScheduled = false;
        if (!mRunning) {
            return;
        }
        final float dtMs = mLastFrameNs == 0 ? 16f
                : Math.min(MAX_FRAME_MS, Math.max(0f, (frameTimeNanos - mLastFrameNs) / 1e6f));
        mLastFrameNs = frameTimeNanos;
        final float follow = 1f - (float) Math.exp(-dtMs / FOLLOW_MS);
        mX += (mTargetX - mX) * follow;
        mY += (mTargetY - mY) * follow;
        final boolean settled = settled();
        if (settled) {
            mX = mTargetX;
            mY = mTargetY;
            mLastFrameNs = 0;
        }
        mListener.onTilt(mX, mY);
        if (!settled) {
            mFrameScheduled = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private boolean settled() {
        return Math.abs(mTargetX - mX) <= SETTLED && Math.abs(mTargetY - mY) <= SETTLED;
    }

    private static float deadZone(float delta) {
        return Math.abs(delta) < DEAD_ZONE_DEGREES ? 0f
                : delta - Math.signum(delta) * DEAD_ZONE_DEGREES;
    }

    private static float clamp(float value) {
        return Math.max(-1f, Math.min(1f, value));
    }
}
