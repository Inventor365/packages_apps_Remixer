/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import com.android.internal.policy.SystemBarUtils;
import com.android.settings.R;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.android.systemui.rr.depth.render.DepthEdge;
import com.android.systemui.rr.depth.render.DepthStageDrawer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * The studio's canvas: the lock wallpaper with the cut-out on it. Left of the handle is Before,
 * the photo with the mask over it; right of it is After, the lock screen drawn by the same
 * renderer the Remixer page uses. The preview works at about a megapixel; the edit itself is
 * kept in display-frame px.
 */
public final class SubjectCanvasView extends View {
    static final int TOOL_MOVE = 0;
    static final int TOOL_ADD = 1;
    static final int TOOL_ERASE = 2;
    static final int TOOL_SOFT = 3;

    interface Listener {
        /** The edit, the undo stack or the tool changed. */
        void onEditChanged();
    }

    private static final int UNDO_STEPS = 10;
    private static final double PREVIEW_PIXELS = 1_200_000d;
    private static final float SNAP_DP = 4f;
    private static final float SCALE_SNAP = 0.015f;
    private static final float SPLIT_MIN = 0.04f;
    private static final float SPLIT_MAX = 0.96f;
    private static final float HANDLE_DP = 19f;
    private static final float GRAB_DP = 24f;
    private static final float CORNER_DP = 22f;
    private static final float EDGE_DP = 1.5f;
    private static final int DIM = 0x6B000000;
    private static final int SOURCE_ALPHA = 230;
    private static final int TINT_ALPHA = 77;

    private static final int DRAG_NONE = 0;
    private static final int DRAG_SPLIT = 1;
    private static final int DRAG_MOVE = 2;
    private static final int DRAG_PAINT = 3;
    private static final int DRAG_PINCH = 4;
    /** Fingers that no longer do anything until they all lift. */
    private static final int DRAG_IGNORE = 5;

    private final DepthUi mUi;
    private final float mDensity;
    private final ExecutorService mEdgeExecutor = Executors.newSingleThreadExecutor();
    private final ScaleGestureDetector mScaleDetector;
    private final DepthStageDrawer mAfter = new DepthStageDrawer();
    private final DepthClockView mClock;
    private final int mStatusBarPx;
    private final Paint mBitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mSourcePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mDstOut = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mTint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mEdgePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHandle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHandleRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCursor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTagFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTagText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = SubjectEdit.strokePaint();
    private final RectF mFrameRect = new RectF();
    private final RectF mScratch = new RectF();
    private final RectF mBounds = new RectF();
    private final Path mClip = new Path();
    private final Path mChevrons = new Path();
    private final Matrix mMatrix = new Matrix();
    private final String mBeforeLabel;
    private final String mAfterLabel;

    private Listener mListener;
    private float mViewScale;

    private int mFrameWidth;
    private int mFrameHeight;
    private Bitmap mWall;
    private Bitmap mSource;
    private final Rect mSourceBounds = new Rect();
    private Bitmap mMaskHard;
    private Bitmap mMaskSoft;
    private Bitmap mSubject;
    private Bitmap mShownMask;
    private DepthEdge mEdge;
    private int mEdgeGeneration;
    private boolean mEdgeBusy;
    private boolean mEdgePending;
    private boolean mReleased;

    private List<SubjectEdit.Stroke> mStrokes = new ArrayList<>();
    private float mOffsetX;
    private float mOffsetY;
    private float mScale = 1f;
    private float mSoftDp = SubjectEdit.DEFAULT_SOFT_DP;
    private float mBrushDp = SubjectEdit.DEFAULT_BRUSH_DP;
    private final ArrayDeque<SubjectEdit.State> mUndo = new ArrayDeque<>();
    private int mTool = TOOL_MOVE;
    private float mSplit = 0.5f;

    private int mDrag = DRAG_NONE;
    private float mDownX;
    private float mDownY;
    private float mStartOffsetX;
    private float mStartOffsetY;
    private float mRawScale = 1f;
    private boolean mSnappedX;
    private boolean mSnappedY;
    private boolean mSnappedScale;
    private SubjectEdit.State mBefore;
    private SubjectEdit.Stroke mStroke;
    private float mCursorX = -1f;
    private float mCursorY = -1f;

    private boolean mRebuildPosted;
    private boolean mRebuildMask;
    private final Runnable mRebuild = this::rebuild;

    public SubjectCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mUi = new DepthUi(context);
        mDensity = mUi.density;
        mScaleDetector = new ScaleGestureDetector(context, new ScaleListener());
        mScaleDetector.setQuickScaleEnabled(false);
        mSourcePaint.setAlpha(SOURCE_ALPHA);
        mDstOut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        mTint.setColor(ColorUtils.setAlphaComponent(mUi.sceneAccent, TINT_ALPHA));
        mEdgePaint.setColor(Color.WHITE);
        mLine.setColor(0xE6FFFFFF);
        mLine.setStrokeWidth(2f * mDensity);
        mLine.setStrokeCap(Paint.Cap.ROUND);
        mLine.setStyle(Paint.Style.STROKE);
        mHandle.setColor(0x47FFFFFF);
        mHandleRing.setStyle(Paint.Style.STROKE);
        mHandleRing.setStrokeWidth(mDensity);
        mHandleRing.setColor(0x80FFFFFF);
        mCursor.setStyle(Paint.Style.STROKE);
        mCursor.setStrokeWidth(1.5f * mDensity);
        mCursor.setColor(Color.WHITE);
        mTagFill.setColor(0x66000000);
        mTagText.setColor(Color.WHITE);
        mTagText.setTextSize(12f * getResources().getDisplayMetrics().scaledDensity);
        mTagText.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mBeforeLabel = context.getString(R.string.depth_before);
        mAfterLabel = context.getString(R.string.depth_after);
        mStatusBarPx = SystemBarUtils.getStatusBarHeight(context);
        mClock = new DepthClockView(context);
        mClock.setAccent(mUi.sceneAccent);
        mAfter.setClock(mClock);
        setContentDescription(context.getString(R.string.depth_studio_canvas));
    }

    /** The preview's size for a frame: the frame itself, scaled to about a megapixel. */
    static Point previewSize(int frameWidth, int frameHeight) {
        final double scale = Math.min(1d,
                Math.sqrt(PREVIEW_PIXELS / ((double) frameWidth * frameHeight)));
        return new Point(Math.max(1, (int) Math.round(frameWidth * scale)),
                Math.max(1, (int) Math.round(frameHeight * scale)));
    }

    void setListener(Listener listener) {
        mListener = listener;
    }

    /** The lock screen's own look on the After side. */
    void setLook(int framing, int fade, int opacity) {
        mAfter.setFraming(framing);
        mAfter.setFade(fade);
        mAfter.setOpacity(opacity);
        invalidate();
    }

    /** The lock wallpaper at preview size, for a frame of {@code width} x {@code height} px. */
    void setFrame(Bitmap wallpaper, int width, int height) {
        final Bitmap oldWall = mWall;
        final Bitmap oldHard = mMaskHard;
        final Bitmap oldSoft = mMaskSoft;
        final Bitmap oldSubject = mSubject;
        mFrameWidth = width;
        mFrameHeight = height;
        mWall = wallpaper;
        final int w = wallpaper.getWidth();
        final int h = wallpaper.getHeight();
        mMaskHard = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        mMaskSoft = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        mSubject = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        mShownMask = null;
        mAfter.setWallpaper(mWall);
        mAfter.setSubject(mSubject);
        recycle(oldWall);
        recycle(oldHard);
        recycle(oldSoft);
        recycle(oldSubject);
        mClock.refreshTime();
        layoutFrame();
        requestRebuild(true);
    }

    /**
     * A new cut-out, with the bounds of what it shows in its own px. Starts a fresh edit lined
     * up with the photo.
     */
    void setSource(Bitmap source, Rect bounds) {
        final Bitmap old = mSource;
        mSource = source;
        mSourceBounds.set(bounds);
        mStrokes = new ArrayList<>();
        mOffsetX = 0f;
        mOffsetY = 0f;
        mScale = 1f;
        mRawScale = 1f;
        mSoftDp = SubjectEdit.DEFAULT_SOFT_DP;
        mUndo.clear();
        if (mTool != TOOL_MOVE) {
            mTool = TOOL_MOVE;
        }
        recycle(old);
        requestRebuild(true);
        changed();
    }

    boolean isReady() {
        return mWall != null && !mReleased;
    }

    boolean hasSource() {
        return mSource != null;
    }

    /** Something to save: a cut-out or painted strokes. */
    boolean hasContent() {
        return mSource != null || !mStrokes.isEmpty();
    }

    Bitmap source() {
        return mSource;
    }

    SubjectEdit.State state() {
        return new SubjectEdit.State(mStrokes, mOffsetX, mOffsetY, mScale, mSoftDp);
    }

    int getTool() {
        return mTool;
    }

    void setTool(int tool) {
        mTool = tool;
        mCursorX = -1f;
        invalidate();
        changed();
    }

    float getBrushDp() {
        return mBrushDp;
    }

    void setBrushDp(float dp) {
        mBrushDp = Math.max(SubjectEdit.MIN_BRUSH_DP, Math.min(SubjectEdit.MAX_BRUSH_DP, dp));
    }

    float getSoftDp() {
        return mSoftDp;
    }

    /** A Softness drag starts: the whole drag is one undo step. */
    void beginSoftness() {
        mBefore = state();
    }

    void setSoftDp(float dp) {
        mSoftDp = Math.max(0f, Math.min(SubjectEdit.MAX_SOFT_DP, dp));
        requestRebuild(false);
    }

    void endSoftness() {
        commit(mBefore);
        mBefore = null;
    }

    float getScale() {
        return mScale;
    }

    /** The offset in lock screen dp, as the studio shows it. */
    int getOffsetXDp() {
        return Math.round(mOffsetX / mDensity);
    }

    int getOffsetYDp() {
        return Math.round(mOffsetY / mDensity);
    }

    boolean isLinedUp() {
        return mOffsetX == 0f && mOffsetY == 0f && mScale == 1f;
    }

    /** The stepper: one percent bigger or smaller, snapping to 100 %. */
    void stepScale(int direction) {
        if (mSource == null) {
            return;
        }
        final SubjectEdit.State before = state();
        float scale = Math.round(clampScale(mScale + direction * 0.01f) * 100f) / 100f;
        if (Math.abs(scale - 1f) < SCALE_SNAP) {
            scale = 1f;
        }
        if (scale == mScale) {
            return;
        }
        mScale = scale;
        mRawScale = scale;
        commit(before);
        requestRebuild(true);
    }

    boolean canUndo() {
        return !mUndo.isEmpty();
    }

    void undo() {
        if (mUndo.isEmpty() || mDrag != DRAG_NONE) {
            return;
        }
        restore(mUndo.pop());
        requestRebuild(true);
        changed();
    }

    /** Clears strokes, softness and the offset; Undo brings them back. */
    void reset() {
        if (mDrag != DRAG_NONE) {
            return;
        }
        final SubjectEdit.State before = state();
        mStrokes = new ArrayList<>();
        mOffsetX = 0f;
        mOffsetY = 0f;
        mScale = 1f;
        mRawScale = 1f;
        mSoftDp = SubjectEdit.DEFAULT_SOFT_DP;
        commit(before);
        requestRebuild(true);
    }

    /** Frees every bitmap; the view draws nothing after this. */
    void release() {
        mReleased = true;
        removeCallbacks(mRebuild);
        mEdgeExecutor.shutdownNow();
        mAfter.setWallpaper(null);
        mAfter.setSubject(null);
        mShownMask = null;
        recycle(mWall);
        recycle(mSource);
        recycle(mMaskHard);
        recycle(mMaskSoft);
        recycle(mSubject);
        mWall = null;
        mSource = null;
        mMaskHard = null;
        mMaskSoft = null;
        mSubject = null;
        if (mEdge != null) {
            mEdge.recycle();
            mEdge = null;
        }
    }

    private static void recycle(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    private void restore(SubjectEdit.State state) {
        mStrokes = new ArrayList<>(state.strokes);
        mOffsetX = state.offsetX;
        mOffsetY = state.offsetY;
        mScale = state.scale;
        mRawScale = state.scale;
        mSoftDp = state.softDp;
    }

    /** Keeps {@code before} for Undo when the edit moved on from it. */
    private void commit(SubjectEdit.State before) {
        if (before != null && !before.sameAs(state())) {
            mUndo.push(before);
            while (mUndo.size() > UNDO_STEPS) {
                mUndo.removeLast();
            }
        }
        changed();
    }

    private void changed() {
        if (mListener != null) {
            mListener.onEditChanged();
        }
    }

    private void requestRebuild(boolean mask) {
        mRebuildMask |= mask;
        if (!mRebuildPosted) {
            mRebuildPosted = true;
            postOnAnimation(mRebuild);
        }
    }

    /**
     * Brings the mask and the After subject up to date, once per frame at most. While a finger is
     * down the mask stays hard; the feather and the edge line follow when it lifts.
     */
    private void rebuild() {
        mRebuildPosted = false;
        if (mReleased || mMaskHard == null) {
            return;
        }
        if (mRebuildMask) {
            SubjectEdit.renderMask(mMaskHard, mSource, state(), mFrameWidth, mFrameHeight,
                    mStrokePaint);
            mRebuildMask = false;
        }
        Bitmap mask = mMaskHard;
        final boolean settled = mDrag == DRAG_NONE;
        if (settled) {
            final int radius = SubjectEdit.softRadius(mSoftDp, mDensity,
                    mMaskHard.getWidth() / (float) mFrameWidth);
            if (radius >= 1) {
                DepthImages.blurAlpha(mMaskHard, mMaskSoft, radius);
                mask = mMaskSoft;
            }
        }
        mSubject.eraseColor(Color.TRANSPARENT);
        new Canvas(mSubject).drawBitmap(mWall, 0f, 0f, null);
        SubjectEdit.cut(mSubject, mask);
        mShownMask = mask;
        if (settled) {
            buildEdge();
        }
        invalidate();
    }

    /**
     * The edge line over Before, traced from the subject in the background. One trace at a time:
     * changes that land meanwhile are traced once it is done.
     */
    private void buildEdge() {
        final int generation = ++mEdgeGeneration;
        if (mEdgeBusy) {
            mEdgePending = true;
            return;
        }
        final Bitmap copy = mSubject.copy(Bitmap.Config.ARGB_8888, false);
        if (copy == null) {
            return;
        }
        mEdgeBusy = true;
        final int w = copy.getWidth();
        final int h = copy.getHeight();
        final float onScreen = mFrameRect.width() > 0 ? mFrameRect.width() : w;
        final float width = Math.max(1f, Math.min(4f, EDGE_DP * mDensity * w / onScreen));
        try {
            mEdgeExecutor.execute(() -> {
                DepthEdge edge = null;
                try {
                    edge = DepthEdge.build(copy, new Rect(0, 0, w, h), new Point(w, h), width);
                } catch (RuntimeException | OutOfMemoryError ignored) {
                    // No line this time.
                }
                copy.recycle();
                final DepthEdge built = edge;
                post(() -> {
                    mEdgeBusy = false;
                    if (mReleased || generation != mEdgeGeneration) {
                        if (built != null) {
                            built.recycle();
                        }
                        if (!mReleased && mEdgePending) {
                            mEdgePending = false;
                            buildEdge();
                        }
                        return;
                    }
                    mEdgePending = false;
                    final DepthEdge old = mEdge;
                    mEdge = built;
                    invalidate();
                    if (old != null) {
                        old.recycle();
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            mEdgeBusy = false;
            copy.recycle();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mClock.refreshTime();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        layoutFrame();
    }

    private void layoutFrame() {
        final float availWidth = getWidth() - getPaddingLeft() - getPaddingRight();
        final float availHeight = getHeight() - getPaddingTop() - getPaddingBottom();
        if (availWidth <= 0 || availHeight <= 0) {
            mFrameRect.setEmpty();
            return;
        }
        final DisplayMetrics metrics = getResources().getDisplayMetrics();
        final float frameWidth = mFrameWidth > 0 ? mFrameWidth
                : Math.min(metrics.widthPixels, metrics.heightPixels);
        final float frameHeight = mFrameHeight > 0 ? mFrameHeight
                : Math.max(metrics.widthPixels, metrics.heightPixels);
        mViewScale = Math.min(availWidth / frameWidth, availHeight / frameHeight);
        final float width = frameWidth * mViewScale;
        final float height = frameHeight * mViewScale;
        final float left = getPaddingLeft() + (availWidth - width) / 2f;
        final float top = getPaddingTop() + (availHeight - height) / 2f;
        mFrameRect.set(left, top, left + width, top + height);
        mClip.reset();
        final float corner = CORNER_DP * mDensity;
        mClip.addRoundRect(mFrameRect, corner, corner, Path.Direction.CW);
        invalidate();
    }

    private float splitX() {
        return mFrameRect.left + mFrameRect.width() * mSplit;
    }

    private Matrix screenMatrix() {
        SubjectEdit.sourceMatrix(mSource.getWidth(), mSource.getHeight(), mFrameWidth,
                mFrameHeight, mOffsetX, mOffsetY, mScale, mMatrix);
        mMatrix.postScale(mViewScale, mViewScale);
        mMatrix.postTranslate(mFrameRect.left, mFrameRect.top);
        return mMatrix;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mFrameRect.isEmpty()) {
            return;
        }
        canvas.save();
        canvas.clipPath(mClip);
        if (mWall == null || mWall.isRecycled()) {
            canvas.drawColor(mUi.track);
            canvas.restore();
            return;
        }
        final float split = splitX();

        // After: the lock screen, as the page's stage draws it.
        canvas.save();
        canvas.clipRect(split, mFrameRect.top, mFrameRect.right, mFrameRect.bottom);
        canvas.translate(mFrameRect.left, mFrameRect.top);
        mClock.getFace().setTopInset(mStatusBarPx * mViewScale);
        mAfter.draw(canvas, Math.round(mFrameRect.width()), Math.round(mFrameRect.height()));
        canvas.restore();

        // Before: the photo, and the cut-out over it while moving, or the mask while painting.
        canvas.save();
        canvas.clipRect(mFrameRect.left, mFrameRect.top, split, mFrameRect.bottom);
        canvas.drawBitmap(mWall, null, mFrameRect, mBitmapPaint);
        if (mTool == TOOL_MOVE && mSource != null && !mSource.isRecycled()) {
            canvas.drawBitmap(mSource, screenMatrix(), mSourcePaint);
        } else if (mShownMask != null && !mShownMask.isRecycled()) {
            final int layer = canvas.saveLayer(mFrameRect, null);
            canvas.drawColor(DIM);
            canvas.drawBitmap(mShownMask, null, mFrameRect, mDstOut);
            canvas.restoreToCount(layer);
            canvas.drawBitmap(mShownMask, null, mFrameRect, mTint);
        }
        final DepthEdge edge = mEdge;
        if (edge != null && !edge.mask.isRecycled() && edge.frame.x > 0 && edge.frame.y > 0) {
            final float sx = mFrameRect.width() / edge.frame.x;
            final float sy = mFrameRect.height() / edge.frame.y;
            mScratch.set(mFrameRect.left + edge.bounds.left * sx,
                    mFrameRect.top + edge.bounds.top * sy,
                    mFrameRect.left + edge.bounds.right * sx,
                    mFrameRect.top + edge.bounds.bottom * sy);
            canvas.drawBitmap(edge.mask, null, mScratch, mEdgePaint);
        }
        canvas.restore();

        if (mCursorX >= 0f && (mTool == TOOL_ADD || mTool == TOOL_ERASE)) {
            canvas.drawCircle(mCursorX, mCursorY, mBrushDp * mDensity * mViewScale / 2f, mCursor);
        }
        drawTag(canvas, mBeforeLabel, mFrameRect.left + 10f * mDensity, false);
        drawTag(canvas, mAfterLabel, mFrameRect.right - 10f * mDensity, true);
        canvas.restore();

        drawHandle(canvas, split);
    }

    private void drawTag(Canvas canvas, String label, float edge, boolean alignEnd) {
        final float d = mDensity;
        final float width = mTagText.measureText(label) + 20f * d;
        final float left = alignEnd ? edge - width : edge;
        mScratch.set(left, mFrameRect.top + 10f * d, left + width, mFrameRect.top + 34f * d);
        canvas.drawRoundRect(mScratch, 12f * d, 12f * d, mTagFill);
        final Paint.FontMetrics metrics = mTagText.getFontMetrics();
        canvas.drawText(label, left + 10f * d,
                mScratch.centerY() - (metrics.ascent + metrics.descent) / 2f, mTagText);
    }

    private void drawHandle(Canvas canvas, float x) {
        final float d = mDensity;
        final float cy = mFrameRect.centerY();
        final float r = HANDLE_DP * d;
        canvas.drawLine(x, mFrameRect.top, x, cy - r, mLine);
        canvas.drawLine(x, cy + r, x, mFrameRect.bottom, mLine);
        canvas.drawCircle(x, cy, r, mHandle);
        canvas.drawCircle(x, cy, r, mHandleRing);
        mChevrons.reset();
        final float arm = 4f * d;
        mChevrons.moveTo(x - 3f * d, cy - arm);
        mChevrons.lineTo(x - 3f * d - arm, cy);
        mChevrons.lineTo(x - 3f * d, cy + arm);
        mChevrons.moveTo(x + 3f * d, cy - arm);
        mChevrons.lineTo(x + 3f * d + arm, cy);
        mChevrons.lineTo(x + 3f * d, cy + arm);
        canvas.drawPath(mChevrons, mLine);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isReady() || mFrameRect.isEmpty()) {
            return false;
        }
        if (!isEnabled()) {
            // Auto cut runs and replaces the edit: end a drag it caught, take no new one.
            if (mDrag == DRAG_PAINT) {
                cancelStroke();
            }
            if (mDrag != DRAG_NONE) {
                finishDrag();
            }
            return false;
        }
        if (mTool == TOOL_MOVE && mSource != null) {
            mScaleDetector.onTouchEvent(event);
        }
        final float x = event.getX();
        final float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                final boolean inFrame = mFrameRect.contains(x, y);
                if (inFrame && Math.abs(x - splitX()) <= GRAB_DP * mDensity) {
                    mDrag = DRAG_SPLIT;
                } else if (!inFrame) {
                    mDrag = DRAG_IGNORE;
                } else if (mTool == TOOL_MOVE && mSource != null) {
                    startMove(x, y);
                } else if (mTool == TOOL_ADD || mTool == TOOL_ERASE) {
                    startStroke(x, y);
                } else {
                    mDrag = DRAG_SPLIT;
                    moveSplit(x);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (mDrag == DRAG_PAINT) {
                    cancelStroke();
                } else if (mDrag != DRAG_MOVE && mDrag != DRAG_PINCH) {
                    mDrag = DRAG_IGNORE;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mDrag == DRAG_SPLIT) {
                    moveSplit(x);
                } else if (mDrag == DRAG_MOVE && event.getPointerCount() == 1) {
                    moveTo(x, y);
                } else if (mDrag == DRAG_PAINT) {
                    paintTo(event);
                }
                return true;
            case MotionEvent.ACTION_UP:
                finishDrag();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (mDrag == DRAG_PAINT) {
                    cancelStroke();
                }
                finishDrag();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_SCROLL && mTool == TOOL_MOVE
                && mSource != null && mDrag == DRAG_NONE && isEnabled()) {
            final float scroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (scroll != 0f) {
                stepScale(scroll > 0f ? 1 : -1);
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    private void moveSplit(float x) {
        mSplit = Math.max(SPLIT_MIN, Math.min(SPLIT_MAX,
                (x - mFrameRect.left) / Math.max(1f, mFrameRect.width())));
        invalidate();
    }

    private float toFrameX(float x) {
        return (x - mFrameRect.left) / mViewScale;
    }

    private float toFrameY(float y) {
        return (y - mFrameRect.top) / mViewScale;
    }

    private void startMove(float x, float y) {
        mBefore = state();
        mDownX = x;
        mDownY = y;
        mStartOffsetX = mOffsetX;
        mStartOffsetY = mOffsetY;
        mSnappedX = mOffsetX == 0f;
        mSnappedY = mOffsetY == 0f;
        mDrag = DRAG_MOVE;
    }

    private void moveTo(float x, float y) {
        final float rawX = mStartOffsetX + (x - mDownX) / mViewScale;
        final float rawY = mStartOffsetY + (y - mDownY) / mViewScale;
        final float snappedX = snap(rawX, true);
        final float snappedY = snap(rawY, false);
        final boolean onX = snappedX != rawX || rawX == 0f;
        final boolean onY = snappedY != rawY || rawY == 0f;
        if ((onX && !mSnappedX) || (onY && !mSnappedY)) {
            tick();
        }
        mSnappedX = onX;
        mSnappedY = onY;
        if (snappedX == mOffsetX && snappedY == mOffsetY) {
            return;
        }
        mOffsetX = snappedX;
        mOffsetY = snappedY;
        requestRebuild(true);
        changed();
    }

    /**
     * Snaps an offset within 4 dp: first to lined up with the photo, then the subject's edge or
     * centre to the frame's edge or centre.
     */
    private float snap(float raw, boolean horizontal) {
        final float threshold = SNAP_DP * mDensity / mViewScale;
        if (Math.abs(raw) <= threshold) {
            return 0f;
        }
        if (mSourceBounds.isEmpty()) {
            return raw;
        }
        SubjectEdit.sourceMatrix(mSource.getWidth(), mSource.getHeight(), mFrameWidth,
                mFrameHeight, 0f, 0f, mScale, mMatrix);
        mBounds.set(mSourceBounds);
        mMatrix.mapRect(mBounds);
        final float low = (horizontal ? mBounds.left : mBounds.top) + raw;
        final float high = (horizontal ? mBounds.right : mBounds.bottom) + raw;
        final float size = horizontal ? mFrameWidth : mFrameHeight;
        if (Math.abs(low) <= threshold) {
            return raw - low;
        }
        if (Math.abs(high - size) <= threshold) {
            return raw + size - high;
        }
        final float middle = (low + high) / 2f;
        if (Math.abs(middle - size / 2f) <= threshold) {
            return raw + size / 2f - middle;
        }
        return raw;
    }

    private void tick() {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private static float clampScale(float scale) {
        return Math.max(SubjectEdit.MIN_SCALE, Math.min(SubjectEdit.MAX_SCALE, scale));
    }

    private void startStroke(float x, float y) {
        mBefore = state();
        mStroke = new SubjectEdit.Stroke(
                mTool == TOOL_ERASE ? SubjectEdit.ERASE : SubjectEdit.ADD,
                mBrushDp * mDensity, toFrameX(x), toFrameY(y));
        final List<SubjectEdit.Stroke> strokes = new ArrayList<>(mStrokes);
        strokes.add(mStroke);
        mStrokes = strokes;
        mDrag = DRAG_PAINT;
        mCursorX = x;
        mCursorY = y;
        drawStroke();
    }

    private void paintTo(MotionEvent event) {
        for (int i = 0; i < event.getHistorySize(); i++) {
            mStroke.lineTo(toFrameX(event.getHistoricalX(i)), toFrameY(event.getHistoricalY(i)));
        }
        mStroke.lineTo(toFrameX(event.getX()), toFrameY(event.getY()));
        mCursorX = event.getX();
        mCursorY = event.getY();
        drawStroke();
    }

    /** Paints the stroke so far onto the hard mask; it is opaque, so repeating it is harmless. */
    private void drawStroke() {
        final Canvas canvas = new Canvas(mMaskHard);
        canvas.scale(mMaskHard.getWidth() / (float) mFrameWidth,
                mMaskHard.getHeight() / (float) mFrameHeight);
        mStroke.draw(canvas, mStrokePaint);
        requestRebuild(false);
    }

    /** A second finger came down mid-stroke: it was not a stroke. */
    private void cancelStroke() {
        if (mBefore != null) {
            restore(mBefore);
        }
        mBefore = null;
        mStroke = null;
        mCursorX = -1f;
        mDrag = DRAG_IGNORE;
        requestRebuild(true);
    }

    private void finishDrag() {
        final boolean edited = mDrag == DRAG_PAINT || mDrag == DRAG_MOVE || mDrag == DRAG_PINCH;
        if (edited) {
            commit(mBefore);
        }
        mBefore = null;
        mStroke = null;
        mDrag = DRAG_NONE;
        mCursorX = -1f;
        if (edited) {
            // The feather and the edge line come back now the finger is up.
            requestRebuild(false);
        }
        invalidate();
    }

    private final class ScaleListener extends ScaleGestureDetector.SimpleOnScaleGestureListener {
        @Override
        public boolean onScaleBegin(ScaleGestureDetector detector) {
            if (mSource == null || mTool != TOOL_MOVE || mDrag == DRAG_IGNORE) {
                return false;
            }
            if (mDrag != DRAG_MOVE) {
                mBefore = state();
            }
            mDrag = DRAG_PINCH;
            mRawScale = mScale;
            mSnappedScale = mScale == 1f;
            return true;
        }

        @Override
        public boolean onScale(ScaleGestureDetector detector) {
            mRawScale = clampScale(mRawScale * detector.getScaleFactor());
            final boolean onOne = Math.abs(mRawScale - 1f) <= SCALE_SNAP;
            if (onOne && !mSnappedScale) {
                tick();
            }
            mSnappedScale = onOne;
            final float scale = onOne ? 1f : mRawScale;
            if (scale != mScale) {
                mScale = scale;
                requestRebuild(true);
                changed();
            }
            return true;
        }
    }
}
