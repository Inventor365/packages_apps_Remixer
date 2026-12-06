/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.view.ViewCompat;

import com.android.internal.policy.SystemBarUtils;
import com.android.settings.R;
import com.android.systemui.rr.depth.render.DepthClockAdjust;
import com.android.systemui.rr.depth.render.DepthClockFace;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.android.systemui.rr.depth.render.DepthStageDrawer;

/**
 * Adjust clock's canvas: the lock screen at full size, drawn by the shared renderer, with the
 * clock in a box. Dragging inside the box moves the clock; the round knob at its corner resizes
 * it about its centre. The subject stays put.
 */
public class DepthClockEditView extends View {
    interface Listener {
        /** The user moved or resized the clock. */
        void onAdjusted(int size, int x, int y);
    }

    private static final int NONE = 0;
    private static final int MOVE = 1;
    private static final int RESIZE = 2;
    /** How far one accessibility step moves the clock, in thousandths of the width. */
    private static final int STEP = 20;

    private final DepthUi mUi;
    private final DepthStageDrawer mDrawer = new DepthStageDrawer();
    private final Paint mBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mKnob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mKnobRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabelText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix mMatrix = new Matrix();
    private final RectF mNatural = new RectF();
    private final RectF mShown = new RectF();
    private final RectF mLabelBox = new RectF();
    private final int mStatusBar;
    private Listener mListener;
    private DepthClockView mClock;
    private DepthFaces.Art mFace;
    private int mFraming = DepthClockFace.FRAMING_BEHIND;
    private CharSequence mName = "";
    private int mSize = DepthClockAdjust.DEFAULT_SIZE;
    private int mX;
    private int mY;
    private boolean mNaturalDirty = true;
    private int mMode = NONE;
    private float mDownX;
    private float mDownY;
    private float mDownDistance;
    private float mCentreX;
    private float mCentreY;
    private int mStartSize;
    private int mStartX;
    private int mStartY;

    public DepthClockEditView(Context context) {
        this(context, null);
    }

    public DepthClockEditView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mUi = new DepthUi(context);
        final float d = mUi.density;
        mBox.setStyle(Paint.Style.STROKE);
        mBox.setStrokeWidth(2f * d);
        mBox.setColor(mUi.accent);
        mBox.setPathEffect(new DashPathEffect(new float[] {7f * d, 5f * d}, 0f));
        mKnob.setColor(mUi.accent);
        mKnobRing.setStyle(Paint.Style.STROKE);
        mKnobRing.setStrokeWidth(2.5f * d);
        mKnobRing.setColor(Color.WHITE);
        mLabel.setColor(mUi.accent);
        mLabelText.setColor(mUi.onAccent);
        mLabelText.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f,
                getResources().getDisplayMetrics()));
        mLabelText.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        mStatusBar = SystemBarUtils.getStatusBarHeight(context);
        setFocusable(true);
        setContentDescription(context.getString(R.string.depth_adjust_canvas));
        final int[] labels = {R.string.depth_adjust_move_up, R.string.depth_adjust_move_down,
                R.string.depth_adjust_move_left, R.string.depth_adjust_move_right};
        for (int i = 0; i < labels.length; i++) {
            final int dx = i == 2 ? -STEP : i == 3 ? STEP : 0;
            final int dy = i == 0 ? -STEP : i == 1 ? STEP : 0;
            ViewCompat.addAccessibilityAction(this, context.getString(labels[i]),
                    (view, arguments) -> {
                        setAdjust(mSize, DepthClockAdjust.clampX(mX + dx),
                                DepthClockAdjust.clampY(mY + dy));
                        notifyAdjusted();
                        return true;
                    });
        }
    }

    void setListener(Listener listener) {
        mListener = listener;
    }

    void setScene(Bitmap wallpaper, Bitmap subject, int fade, int opacity) {
        mDrawer.setWallpaper(wallpaper);
        mDrawer.setSubject(subject);
        mDrawer.setFade(fade);
        mDrawer.setOpacity(opacity);
        invalidate();
    }

    /** The clock the depth layouts draw, and the stand-in for the system clock. */
    void setClock(DepthClockView clock) {
        mClock = clock;
        mNaturalDirty = true;
        invalidate();
    }

    /** The user's own face as System UI draws it; null for the system clock. */
    void setFace(DepthFaces.Art face) {
        mFace = face;
        mNaturalDirty = true;
        invalidate();
    }

    void setFraming(int framing) {
        if (framing != mFraming) {
            mFraming = framing;
            mDrawer.setFraming(framing);
            mNaturalDirty = true;
            invalidate();
        }
    }

    void setName(CharSequence name) {
        mName = name;
        invalidate();
    }

    void setAdjust(int size, int x, int y) {
        mSize = size;
        mX = x;
        mY = y;
        invalidate();
    }

    /** The clock's own box on this canvas, before the user's size and place. */
    RectF naturalBounds() {
        if (mNaturalDirty && getWidth() > 0) {
            mNaturalDirty = false;
            mNatural.setEmpty();
            final DepthFaces.Art art = face();
            if (art != null) {
                final float scale = getWidth() / (float) art.frameWidth;
                mNatural.set(art.bounds.left * scale, art.bounds.top * scale,
                        art.bounds.right * scale, art.bounds.bottom * scale);
            } else if (mClock != null) {
                mClock.getFace().setTopInset(mStatusBar);
                mNatural.set(DepthClockFit.clockBounds(mClock.getFace(), mFraming, getWidth(),
                        getHeight()));
            }
        }
        return mNatural;
    }

    /** The user's face, unless a depth layout draws its own clock. */
    private DepthFaces.Art face() {
        return mFraming == DepthClockFace.FRAMING_STACKED
                || mFraming == DepthClockFace.FRAMING_FRAMED ? null : mFace;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        mNaturalDirty = true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        canvas.drawColor(Color.BLACK);
        final DepthFaces.Art art = face();
        if (art != null) {
            mDrawer.setClock(null);
            mDrawer.setClockFace(art.bitmap, art.bounds.left, art.bounds.top, art.frameWidth);
        } else {
            mDrawer.setClock(mClock);
            mDrawer.setClockFace(null, 0f, 0f, 0f);
            if (mClock != null) {
                mClock.getFace().setTopInset(mStatusBar);
            }
        }
        mDrawer.setClockAdjust(mSize, mX, mY);
        mDrawer.draw(canvas, w, h);

        if (!shownBounds()) {
            return;
        }
        final float d = mUi.density;
        canvas.drawRoundRect(mShown, 10 * d, 10 * d, mBox);
        final float knob = 12 * d;
        canvas.drawCircle(mShown.right, mShown.bottom, knob, mKnob);
        canvas.drawCircle(mShown.right, mShown.bottom, knob, mKnobRing);
        final String label = getContext().getString(R.string.depth_adjust_label, mName, mSize);
        final float pad = 10 * d;
        final float labelHeight = 24 * d;
        final float labelWidth = mLabelText.measureText(label) + 2 * pad;
        float left = Math.max(8 * d, Math.min(mShown.left, w - 8 * d - labelWidth));
        float top = mShown.bottom + 8 * d;
        if (top + labelHeight > h - 8 * d) {
            top = mShown.top - 8 * d - labelHeight;
        }
        mLabelBox.set(left, top, left + labelWidth, top + labelHeight);
        canvas.drawRoundRect(mLabelBox, labelHeight / 2f, labelHeight / 2f, mLabel);
        final Paint.FontMetrics metrics = mLabelText.getFontMetrics();
        canvas.drawText(label, left + pad,
                mLabelBox.centerY() - (metrics.ascent + metrics.descent) / 2f, mLabelText);
    }

    /** The box around the clock as shown; false when there's no clock to box. */
    private boolean shownBounds() {
        final RectF natural = naturalBounds();
        if (natural.isEmpty()) {
            return false;
        }
        DepthClockAdjust.matrix(mSize, mX, mY, getWidth(), mMatrix);
        mMatrix.mapRect(mShown, natural);
        final float pad = 6 * mUi.density;
        mShown.inset(-pad, -pad);
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final float w = getWidth();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                mMode = NONE;
                if (!shownBounds()) {
                    return false;
                }
                final float d = mUi.density;
                final float ex = event.getX();
                final float ey = event.getY();
                if (Math.hypot(ex - mShown.right, ey - mShown.bottom) <= 28 * d) {
                    mMode = RESIZE;
                } else if (ex >= mShown.left - 16 * d && ex <= mShown.right + 16 * d
                        && ey >= mShown.top - 16 * d && ey <= mShown.bottom + 16 * d) {
                    mMode = MOVE;
                } else {
                    return false;
                }
                mDownX = ex;
                mDownY = ey;
                // A resize keeps the box's centre still, so it is measured from there.
                mCentreX = mShown.centerX();
                mCentreY = mShown.centerY();
                mDownDistance = Math.max(20 * d, (float) Math.hypot(ex - mCentreX,
                        ey - mCentreY));
                mStartSize = mSize;
                mStartX = mX;
                mStartY = mY;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (mMode == MOVE) {
                    setAdjust(mSize,
                            DepthClockAdjust.clampX(mStartX
                                    + Math.round((event.getX() - mDownX) / w * 1000f)),
                            DepthClockAdjust.clampY(mStartY
                                    + Math.round((event.getY() - mDownY) / w * 1000f)));
                    notifyAdjusted();
                } else if (mMode == RESIZE) {
                    final float distance = (float) Math.hypot(event.getX() - mCentreX,
                            event.getY() - mCentreY);
                    resizeTo(Math.round(mStartSize * distance / mDownDistance), mStartSize,
                            mStartX, mStartY);
                }
                return mMode != NONE;
            }
            case MotionEvent.ACTION_UP -> {
                if (mMode != NONE) {
                    performClick();
                }
                mMode = NONE;
                return true;
            }
            case MotionEvent.ACTION_CANCEL -> {
                mMode = NONE;
                return true;
            }
            default -> {
                return mMode != NONE;
            }
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** Resizes about the clock's centre, from a size and place the resize started at. */
    void resizeTo(int size, int fromSize, int fromX, int fromY) {
        final int to = DepthClockAdjust.clampSize(size);
        final RectF natural = naturalBounds();
        if (natural.isEmpty()) {
            setAdjust(to, fromX, fromY);
        } else {
            final int[] place = DepthClockFit.resize(fromSize, to, fromX, fromY,
                    natural.centerX(), natural.centerY(), getWidth());
            setAdjust(to, place[0], place[1]);
        }
        notifyAdjusted();
    }

    private void notifyAdjusted() {
        if (mListener != null) {
            mListener.onAdjusted(mSize, mX, mY);
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setStateDescription(getContext().getString(R.string.depth_adjust_label, mName,
                mSize));
    }
}
