/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;

import com.android.systemui.rr.depth.render.DepthClockAdjust;
import com.android.systemui.rr.depth.render.DepthClockFace;

/**
 * Fit to subject, and the sums the clock editor needs. Sizes and places are DepthClockAdjust's:
 * a size about the top centre of the frame, then a move, in thousandths of the frame's width.
 */
final class DepthClockFit {
    /** The share of the face that stays clear above where the subject gets wide. */
    private static final float SHOWN = 0.66f;
    /** Kept clear at each side, as a share of the width. */
    private static final float MARGIN = 9f / 390f;
    /** A row with this share of the widest row's pixels is where the subject gets wide. */
    private static final float WIDE = 0.35f;
    private static final int SOLID = 128;

    private DepthClockFit() {}

    /**
     * How far down {@code subject}, which covers the whole frame, it gets wide: the first row
     * from the top with at least {@link #WIDE} of the widest row's pixels, as a share of the
     * height. -1 when it has no pixels.
     */
    static float wideRow(Bitmap subject) {
        final int w = subject.getWidth();
        final int h = subject.getHeight();
        if (w == 0 || h == 0) {
            return -1f;
        }
        final int[] counts = new int[h];
        final int[] row = new int[w];
        int widest = 0;
        for (int y = 0; y < h; y++) {
            subject.getPixels(row, 0, w, 0, y, w, 1);
            int count = 0;
            for (int pixel : row) {
                if ((pixel >>> 24) >= SOLID) {
                    count++;
                }
            }
            counts[y] = count;
            widest = Math.max(widest, count);
        }
        if (widest == 0) {
            return -1f;
        }
        final int wide = Math.max(1, Math.round(widest * WIDE));
        for (int y = 0; y < h; y++) {
            if (counts[y] >= wide) {
                return y / (float) h;
            }
        }
        return -1f;
    }

    /**
     * The size and place that put a face whose own box is {@code face} behind a subject that
     * gets wide at {@code wideY}: the subject covers the face's lower third, and the face never
     * starts higher than it does on its own and stays inside the side margins. {@code face},
     * {@code wideY} and {@code width} share one unit. {size, x, y}; as it is when there's
     * nothing to fit to.
     */
    static int[] fit(RectF face, float wideY, float width) {
        final int[] out = {DepthClockAdjust.DEFAULT_SIZE, 0, 0};
        if (face == null || face.isEmpty() || wideY < 0f || width <= 0f) {
            return out;
        }
        final float w = face.width();
        final float h = face.height();
        final float margin = width * MARGIN;
        final float wanted = Math.min(Math.min(DepthClockAdjust.MAX_SIZE / 100f,
                (width - 2 * margin) / w), (wideY - face.top) / (SHOWN * h));
        final int size = DepthClockAdjust.clampSize(Math.round(wanted * 100));
        final float s = size / 100f;
        final float top = Math.max(face.top, wideY - SHOWN * h * s);
        // The size is about the frame's top centre: keep the face's own centre, then pull it
        // inside the margins.
        final float cx = face.centerX();
        float tx = (1f - s) * (cx - width / 2f);
        final float left = cx - w * s / 2f;
        final float right = cx + w * s / 2f;
        if (left < margin) {
            tx += margin - left;
        } else if (right > width - margin) {
            tx -= right - (width - margin);
        }
        final float ty = top - s * face.top;
        out[0] = size;
        out[1] = DepthClockAdjust.clampX(Math.round(tx / width * 1000f));
        out[2] = DepthClockAdjust.clampY(Math.round(ty / width * 1000f));
        return out;
    }

    /**
     * Fit to subject for {@code art} over a subject wide from {@code wide} of the frame's
     * height, on a frame {@code aspect} times as tall as it is wide.
     */
    static int[] fit(DepthFaces.Art art, float wide, float aspect) {
        if (art == null || wide < 0f) {
            return new int[] {DepthClockAdjust.DEFAULT_SIZE, 0, 0};
        }
        return fit(art.bounds, wide * aspect * art.frameWidth, art.frameWidth);
    }

    /**
     * The box {@code face} covers when drawn whole at {@code framing} on a {@code width} by
     * {@code height} frame; empty when it draws nothing. Found at a quarter size.
     */
    static RectF clockBounds(DepthClockFace face, int framing, int width, int height) {
        final RectF out = new RectF();
        if (width <= 0 || height <= 0) {
            return out;
        }
        final float scale = 0.25f;
        final Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        final int parts = face.getParts();
        final int saved = face.getFraming();
        face.setParts(DepthClockFace.PART_ALL);
        face.setFraming(framing);
        face.draw(canvas, width, height);
        face.setParts(parts);
        face.setFraming(saved);
        final Rect box = DepthFaces.solidBounds(bitmap);
        bitmap.recycle();
        if (box != null) {
            out.set(box.left / scale, box.top / scale, box.right / scale, box.bottom / scale);
        }
        return out;
    }

    /**
     * {x, y} for a size going from {@code from} to {@code to} with the face's own point
     * ({@code px}, {@code py}) kept where it is on screen, on a frame {@code width} wide.
     */
    static int[] resize(int from, int to, int x, int y, float px, float py, float width) {
        final float delta = (from - to) / 100f;
        return new int[] {
                DepthClockAdjust.clampX(Math.round(x + delta * (px - width / 2f) / width * 1000f)),
                DepthClockAdjust.clampY(Math.round(y + delta * py / width * 1000f))};
    }
}
