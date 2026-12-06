/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;

import java.util.Collections;
import java.util.List;

/**
 * The subject as the studio edits it. The lock wallpaper gives the colour; the mask says how much
 * of it is subject. The mask starts as the imported cut-out's alpha, placed over the frame, and
 * strokes add to it or erase from it. Everything is kept in display-frame px, so the preview and
 * the saved subject replay the same edit.
 */
final class SubjectEdit {
    static final int ADD = 0;
    static final int ERASE = 1;

    static final float DEFAULT_SOFT_DP = 2f;
    static final float MAX_SOFT_DP = 12f;
    static final float DEFAULT_BRUSH_DP = 22f;
    static final float MIN_BRUSH_DP = 6f;
    static final float MAX_BRUSH_DP = 60f;
    static final float MIN_SCALE = 0.5f;
    static final float MAX_SCALE = 2f;

    private SubjectEdit() {}

    /** One painted stroke. Its path only grows while the finger is down. */
    static final class Stroke {
        final int mode;
        final float width;
        final Path path = new Path();
        private float mLastX;
        private float mLastY;

        Stroke(int mode, float width, float x, float y) {
            this.mode = mode;
            this.width = width;
            path.moveTo(x, y);
            // A tap still leaves a dot.
            path.lineTo(x + 0.01f, y);
            mLastX = x;
            mLastY = y;
        }

        void lineTo(float x, float y) {
            path.quadTo(mLastX, mLastY, (x + mLastX) / 2f, (y + mLastY) / 2f);
            mLastX = x;
            mLastY = y;
        }

        void draw(Canvas canvas, Paint paint) {
            paint.setStrokeWidth(width);
            paint.setXfermode(mode == ERASE ? CLEAR : null);
            canvas.drawPath(path, paint);
            paint.setXfermode(null);
        }
    }

    /** An edit at one moment. Undo keeps a few; strokes are shared between them. */
    static final class State {
        final List<Stroke> strokes;
        final float offsetX;
        final float offsetY;
        final float scale;
        final float softDp;

        State(List<Stroke> strokes, float offsetX, float offsetY, float scale, float softDp) {
            this.strokes = Collections.unmodifiableList(strokes);
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.scale = scale;
            this.softDp = softDp;
        }

        boolean sameAs(State other) {
            return other != null && strokes.equals(other.strokes) && offsetX == other.offsetX
                    && offsetY == other.offsetY && scale == other.scale
                    && softDp == other.softDp;
        }
    }

    private static final PorterDuffXfermode CLEAR = new PorterDuffXfermode(PorterDuff.Mode.CLEAR);
    private static final PorterDuffXfermode DST_IN =
            new PorterDuffXfermode(PorterDuff.Mode.DST_IN);

    /**
     * Where the cut-out sits in the frame: scaled to cover it and centred, like System UI does for
     * any size, then the user's scale about the frame's centre and their offset.
     */
    static Matrix sourceMatrix(int sourceWidth, int sourceHeight, int frameWidth, int frameHeight,
            float offsetX, float offsetY, float scale, Matrix out) {
        final float cover = Math.max(frameWidth / (float) sourceWidth,
                frameHeight / (float) sourceHeight);
        out.setScale(cover, cover);
        out.postTranslate((frameWidth - sourceWidth * cover) / 2f,
                (frameHeight - sourceHeight * cover) / 2f);
        out.postScale(scale, scale, frameWidth / 2f, frameHeight / 2f);
        out.postTranslate(offsetX, offsetY);
        return out;
    }

    static Paint strokePaint() {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(Color.WHITE);
        return paint;
    }

    /** Draws the hard mask of {@code state} into an ALPHA_8 {@code mask} the frame maps onto. */
    static void renderMask(Bitmap mask, Bitmap source, State state, int frameWidth,
            int frameHeight, Paint strokes) {
        mask.eraseColor(Color.TRANSPARENT);
        final Canvas canvas = new Canvas(mask);
        canvas.scale(mask.getWidth() / (float) frameWidth, mask.getHeight() / (float) frameHeight);
        if (source != null && !source.isRecycled()) {
            canvas.drawBitmap(source, sourceMatrix(source.getWidth(), source.getHeight(),
                    frameWidth, frameHeight, state.offsetX, state.offsetY, state.scale,
                    new Matrix()), new Paint(Paint.FILTER_BITMAP_FLAG));
        }
        for (Stroke stroke : state.strokes) {
            stroke.draw(canvas, strokes);
        }
    }

    /** The feather's box radius in a mask's px, for {@code softDp} on the lock screen. */
    static int softRadius(float softDp, float density, float maskPerFrame) {
        return Math.round(softDp * density * maskPerFrame * 0.5f);
    }

    /** Keeps {@code wallpaper}'s pixels only where {@code mask} has alpha. */
    static void cut(Bitmap wallpaper, Bitmap mask) {
        // A decoded photo is opaque, and an ALPHA_8 bitmap drawn on its own only sets coverage,
        // so DST_IN kept every pixel. As a shader the mask's alpha is the source alpha.
        wallpaper.setHasAlpha(true);
        final BitmapShader shader = new BitmapShader(mask, Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP);
        if (mask.getWidth() != wallpaper.getWidth() || mask.getHeight() != wallpaper.getHeight()) {
            final Matrix matrix = new Matrix();
            matrix.setScale(wallpaper.getWidth() / (float) mask.getWidth(),
                    wallpaper.getHeight() / (float) mask.getHeight());
            shader.setLocalMatrix(matrix);
        }
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);
        paint.setXfermode(DST_IN);
        new Canvas(wallpaper).drawRect(0, 0, wallpaper.getWidth(), wallpaper.getHeight(), paint);
    }

    /**
     * The saved subject at full size: the frame-size {@code wallpaper} (mutable) cut by the edit,
     * in place. False when nothing is left of it.
     */
    static boolean compose(Bitmap wallpaper, Bitmap source, State state, float density) {
        final int width = wallpaper.getWidth();
        final int height = wallpaper.getHeight();
        final Bitmap mask = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
        try {
            renderMask(mask, source, state, width, height, strokePaint());
            final int radius = softRadius(state.softDp, density, 1f);
            DepthImages.blurAlpha(mask, mask, radius);
            if (!DepthImages.hasAlpha(mask, 4)) {
                return false;
            }
            cut(wallpaper, mask);
            return true;
        } finally {
            mask.recycle();
        }
    }
}
