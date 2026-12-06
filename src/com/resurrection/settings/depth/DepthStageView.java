/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.PowerManager;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AnimationUtils;

import com.android.internal.policy.SystemBarUtils;
import com.android.systemui.rr.depth.render.DepthClockAdjust;
import com.android.systemui.rr.depth.render.DepthClockFace;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.android.systemui.rr.depth.render.DepthMotion;
import com.android.systemui.rr.depth.render.DepthStageDrawer;
import com.android.systemui.rr.depth.render.DepthSweepDrawable;

/**
 * The page's stage: a small phone showing the lock screen as System UI draws it, with the
 * user's wallpaper, subject and clock from the shared renderer, and their own clock face as
 * System UI's provider draws it. It draws when something changes and otherwise sits still; the
 * wake replay and the tilt run frames only while they move.
 */
public class DepthStageView extends View {
    static final int STAGE_DP = 300;
    private static final int PAD_DP = 14;
    private static final float BEZEL_DP = 3.5f;
    private static final float WAKE_MS = 640f;
    private static final float REDUCED_WAKE_MS = 500f;
    private static final float CLOCK_FROM = 80f / WAKE_MS;
    private static final float CLOCK_TO = 560f / WAKE_MS;
    private static final float REDUCED_END = 0.52f;
    private static final int BEZEL = 0xFF0B0809;
    private static final int BEZEL_EDGE = 0xFF3A2E31;

    private final DepthUi mUi;
    private final DepthStageDrawer mWall = new DepthStageDrawer();
    private final DepthStageDrawer mSubject = new DepthStageDrawer();
    private final Paint mBezel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBezelEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScreen = new Paint();
    private final Paint mLayer = new Paint();
    private final Paint mFacePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix mAdjust = new Matrix();
    private final ColorMatrix mInk = new ColorMatrix();
    private final RectF mPhone = new RectF();
    private final RectF mScreenBox = new RectF();
    private final Path mScreenClip = new Path();
    private final int mStatusBar;
    private final Point mFrame = new Point();
    private RenderNode mWallNode;
    private DepthClockView mClock;
    private DepthFaces.Art mFace;
    private DepthScene mScene;
    private DepthSweepDrawable mSweep;
    private int mFraming = DepthClient.DEFAULT_FRAMING;
    private int mFade = DepthClient.DEFAULT_FADE;
    private int mOpacity = DepthClient.DEFAULT_OPACITY;
    private int mParallax = DepthClient.DEFAULT_PARALLAX;
    private int mClockSize = DepthClockAdjust.DEFAULT_SIZE;
    private int mClockX;
    private int mClockY;
    private float mTiltX;
    private float mTiltY;
    private long mWakeStart = -1;
    private boolean mWakeFromInk;
    private boolean mWakeReduced;
    private boolean mWakeSweep;

    public DepthStageView(Context context) {
        this(context, null);
    }

    public DepthStageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mUi = new DepthUi(context);
        mBezel.setColor(BEZEL);
        mBezelEdge.setStyle(Paint.Style.STROKE);
        mBezelEdge.setStrokeWidth(mUi.density);
        mBezelEdge.setColor(BEZEL_EDGE);
        mStatusBar = SystemBarUtils.getStatusBarHeight(context);
        DepthScene.frame(context, null, mFrame);
        setClickable(true);
    }

    /** The height the stage's screen is drawn at, which the page decodes its bitmaps for. */
    static int screenHeightPx(Context context) {
        final float density = context.getResources().getDisplayMetrics().density;
        return Math.round((STAGE_DP - 2 * PAD_DP - 2 * BEZEL_DP) * density);
    }

    void setClock(DepthClockView clock) {
        mClock = clock;
        invalidate();
    }

    /** The user's clock face behind or in front of the subject; null draws the stand-in. */
    void setFace(DepthFaces.Art face) {
        if (face != mFace) {
            mFace = face;
            invalidate();
        }
    }

    /** The clock's size and place; see DepthClockAdjust. */
    void setAdjust(int size, int x, int y) {
        if (size != mClockSize || x != mClockX || y != mClockY) {
            mClockSize = size;
            mClockX = x;
            mClockY = y;
            invalidate();
        }
    }

    /** Shows {@code scene}; null shows the clock on an empty screen. */
    void setScene(DepthScene scene) {
        mScene = scene;
        DepthScene.frame(getContext(), scene, mFrame);
        mWall.setWallpaper(scene != null ? scene.wallpaper : null);
        mSubject.setSubject(scene != null ? scene.subject : null);
        mSweep = null;
        if (scene != null && scene.edge != null) {
            mSweep = new DepthSweepDrawable(scene.edge.mask, scene.edge.bounds,
                    scene.edge.frame.x, scene.edge.frame.y);
            mSweep.setColor(mUi.sceneAccent);
        }
        invalidate();
    }

    void setLook(int framing, int fade, int opacity) {
        if (framing == mFraming && fade == mFade && opacity == mOpacity) {
            return;
        }
        mFraming = framing;
        mFade = fade;
        mOpacity = opacity;
        mSubject.setFade(fade);
        mSubject.setOpacity(opacity);
        invalidate();
    }

    void setParallax(int parallax) {
        if (parallax != mParallax) {
            mParallax = parallax;
            invalidate();
        }
    }

    /** The phone's tilt, -1 to 1 across; see {@link DepthTilt}. */
    void setTilt(float x, float y) {
        if (x != mTiltX || y != mTiltY) {
            mTiltX = x;
            mTiltY = y;
            invalidate();
        }
    }

    /**
     * Replays the wake from the always-on display: from dim ink when {@code fromInk} (AOD
     * reveal on), or from black.
     */
    void playWake(boolean fromInk) {
        mWakeFromInk = fromInk;
        mWakeReduced = !ValueAnimator.areAnimatorsEnabled();
        final PowerManager power = getContext().getSystemService(PowerManager.class);
        mWakeSweep = !mWakeReduced && (power == null || !power.isPowerSaveMode());
        mWakeStart = AnimationUtils.currentAnimationTimeMillis();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
                Math.round(STAGE_DP * mUi.density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float d = mUi.density;
        final int frameWidth = mFrame.x;
        final int frameHeight = mFrame.y;
        // The screen keeps the display's shape exactly, so the cropped wallpaper and the
        // stretched subject line up; the bezel goes around it.
        final int sh = Math.round(getHeight() - 2 * (PAD_DP + BEZEL_DP) * d);
        final int sw = Math.round(sh * frameWidth / (float) frameHeight);
        if (sw <= 0 || sh <= 0) {
            return;
        }
        final float left = Math.round((getWidth() - sw) / 2f);
        final float top = Math.round((PAD_DP + BEZEL_DP) * d);
        mScreenBox.set(left, top, left + sw, top + sh);
        mPhone.set(mScreenBox);
        mPhone.inset(-BEZEL_DP * d, -BEZEL_DP * d);
        final float radius = mPhone.width() * 0.13f;
        canvas.drawRoundRect(mPhone, radius, radius, mBezel);
        canvas.drawRoundRect(mPhone, radius, radius, mBezelEdge);
        final float screenRadius = radius - BEZEL_DP * d;
        mScreenClip.rewind();
        mScreenClip.addRoundRect(mScreenBox, screenRadius, screenRadius, Path.Direction.CW);

        // How far the wake has got; 1 when it isn't playing.
        float t = 1f;
        if (mWakeStart >= 0) {
            final float duration = mWakeReduced ? REDUCED_WAKE_MS : WAKE_MS;
            t = (AnimationUtils.currentAnimationTimeMillis() - mWakeStart) / duration;
            if (t >= 1f) {
                t = 1f;
                mWakeStart = -1;
            } else {
                postInvalidateOnAnimation();
            }
        }
        final boolean reduced = mWakeReduced;
        final boolean ink = mWakeFromInk;
        // One phone dp on the stage.
        final float unit = d * sw / (float) frameWidth;

        final int save = canvas.save();
        canvas.clipPath(mScreenClip);
        canvas.translate(mScreenBox.left, mScreenBox.top);
        canvas.drawColor(0xFF000000);
        if (mScene == null || mScene.wallpaper == null) {
            mScreen.setShader(new LinearGradient(0, 0, 0, sh, mUi.hsl(0.35f, 0.16f),
                    mUi.hsl(0.3f, 0.06f), Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, sw, sh, mScreen);
        }

        final float scale = DepthMotion.wakeScale(t, reduced);
        canvas.save();
        canvas.scale(scale, scale, sw / 2f, sh / 2f);
        drawWall(canvas, sw, sh, DepthMotion.wakeCopyAlpha(t, ink, reduced),
                DepthMotion.wakeBlurDp(t, reduced) * unit);
        canvas.restore();

        final float maxShift = (mParallax == 2 ? 12 : mParallax == 1 ? 6 : 0) * unit;
        final float dx = mTiltX * maxShift;
        final float dy = mTiltY * maxShift + DepthMotion.wakeRiseDp(t, reduced) * unit;
        final float doze = 1f - (reduced ? DepthMotion.segment(t, 0f, REDUCED_END)
                : DepthMotion.segment(t, CLOCK_FROM, CLOCK_TO));
        final float subjectAlpha = DepthMotion.wakeSubjectAlpha(t, ink, reduced);
        final boolean tinted = ink && DepthMotion.subjectMatrix(mInk,
                DepthMotion.wakeLuma(t, reduced),
                DepthMotion.lerp(1f, DepthMotion.INK_SATURATION,
                        DepthMotion.wakeInk(t, reduced)),
                mUi.sceneAccent, 0f);
        final float sweep = mWakeSweep ? DepthMotion.wakeSweep(t) : -1f;
        final float inset = mStatusBar * sw / (float) frameWidth;
        switch (mFraming) {
            case DepthClockFace.FRAMING_IN_FRONT -> {
                drawSubject(canvas, sw, sh, scale, subjectAlpha, tinted, sweep);
                drawClock(canvas, sw, sh, DepthClockFace.PART_ALL, dx, dy, doze, inset);
            }
            case DepthClockFace.FRAMING_STACKED, DepthClockFace.FRAMING_FRAMED -> {
                drawClock(canvas, sw, sh, DepthClockFace.PART_TIME | DepthClockFace.PART_FRAME,
                        dx, dy, doze, inset);
                drawSubject(canvas, sw, sh, scale, subjectAlpha, tinted, sweep);
                drawClock(canvas, sw, sh, DepthClockFace.PART_DATE, dx, dy, doze, inset);
            }
            default -> {
                drawClock(canvas, sw, sh, DepthClockFace.PART_ALL, dx, dy, doze, inset);
                drawSubject(canvas, sw, sh, scale, subjectAlpha, tinted, sweep);
            }
        }
        canvas.restoreToCount(save);
    }

    /** The wallpaper, blurred while the wake is early. Blur needs a hardware canvas. */
    private void drawWall(Canvas canvas, int sw, int sh, float alpha, float blur) {
        if (mScene == null || mScene.wallpaper == null || alpha <= 0f) {
            return;
        }
        if (blur >= 0.5f && canvas.isHardwareAccelerated()) {
            if (mWallNode == null) {
                mWallNode = new RenderNode("DepthStageWall");
            }
            mWallNode.setPosition(0, 0, sw, sh);
            final RecordingCanvas recording = mWallNode.beginRecording(sw, sh);
            try {
                mWall.draw(recording, sw, sh);
            } finally {
                mWallNode.endRecording();
            }
            mWallNode.setRenderEffect(RenderEffect.createBlurEffect(blur, blur,
                    Shader.TileMode.CLAMP));
            mWallNode.setAlpha(alpha);
            canvas.drawRenderNode(mWallNode);
            return;
        }
        if (alpha < 1f) {
            final int save = canvas.saveLayerAlpha(0, 0, sw, sh, Math.round(alpha * 255));
            mWall.draw(canvas, sw, sh);
            canvas.restoreToCount(save);
        } else {
            mWall.draw(canvas, sw, sh);
        }
    }

    private void drawSubject(Canvas canvas, int sw, int sh, float scale, float alpha,
            boolean tinted, float sweep) {
        if (mScene == null || mScene.subject == null || alpha <= 0f) {
            return;
        }
        final int save = canvas.save();
        canvas.scale(scale, scale, sw / 2f, sh / 2f);
        if (tinted || alpha < 1f) {
            mLayer.setColorFilter(tinted ? new ColorMatrixColorFilter(mInk) : null);
            mLayer.setAlpha(Math.round(alpha * 255));
            canvas.saveLayer(0, 0, sw, sh, mLayer);
            mSubject.draw(canvas, sw, sh);
            canvas.restore();
        } else {
            mSubject.draw(canvas, sw, sh);
        }
        if (mSweep != null && sweep >= 0f) {
            mSweep.setBounds(0, 0, sw, sh);
            mSweep.setFade(DepthStageDrawer.fadeHeightPx(mFade, sh),
                    DepthStageDrawer.fadeInsetPx(mFade, sh));
            mSweep.setProgress(sweep);
            mSweep.draw(canvas);
        }
        canvas.restoreToCount(save);
    }

    /**
     * The clock's {@code parts}, as the shared drawer does it, on the clock plane, sized and
     * placed as the user set it. The user's own face replaces the stand-in when the depth
     * layout doesn't draw its own.
     */
    private void drawClock(Canvas canvas, int sw, int sh, int parts, float dx, float dy,
            float doze, float inset) {
        final boolean ownLayout = mFraming == DepthClockFace.FRAMING_STACKED
                || mFraming == DepthClockFace.FRAMING_FRAMED;
        final DepthFaces.Art art = ownLayout ? null : mFace;
        if (mClock == null && art == null) {
            return;
        }
        final int save = canvas.save();
        canvas.translate(dx, dy);
        if (!DepthClockAdjust.isIdentity(mClockSize, mClockX, mClockY)) {
            canvas.concat(DepthClockAdjust.matrix(mClockSize, mClockX, mClockY, sw, mAdjust));
        }
        if (art != null) {
            final float scale = sw / (float) art.frameWidth;
            canvas.scale(scale, scale);
            canvas.drawBitmap(art.bitmap, art.bounds.left, art.bounds.top, mFacePaint);
        } else {
            final DepthClockFace face = mClock.getFace();
            final int savedParts = face.getParts();
            final int savedFraming = face.getFraming();
            face.setParts(savedParts & parts);
            face.setFraming(mFraming);
            face.setTopInset(inset);
            face.setDozeAmount(doze);
            face.draw(canvas, sw, sh);
            face.setDozeAmount(0f);
            face.setParts(savedParts);
            face.setFraming(savedFraming);
        }
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mWallNode != null) {
            mWallNode.discardDisplayList();
        }
        super.onDetachedFromWindow();
    }
}
