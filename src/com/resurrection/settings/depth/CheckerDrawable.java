/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** The see-through checkerboard behind a cut-out, on a rounded tile. */
final class CheckerDrawable extends Drawable {
    private static final int LIGHT = 0xFF3A3134;
    private static final int DARK = 0xFF2A2224;

    private final Paint mPaint = new Paint();
    private final float mCell;
    private final float mRadius;

    CheckerDrawable(float density) {
        mCell = 6f * density;
        mRadius = 10f * density;
    }

    @Override
    public void draw(Canvas canvas) {
        final Rect bounds = getBounds();
        mPaint.setColor(DARK);
        canvas.drawRect(bounds, mPaint);
        mPaint.setColor(LIGHT);
        int row = 0;
        for (float y = bounds.top; y < bounds.bottom; y += mCell, row++) {
            for (float x = bounds.left + (row % 2) * mCell; x < bounds.right; x += mCell * 2) {
                canvas.drawRect(x, y, Math.min(x + mCell, bounds.right),
                        Math.min(y + mCell, bounds.bottom), mPaint);
            }
        }
    }

    @Override
    public void getOutline(Outline outline) {
        outline.setRoundRect(getBounds(), mRadius);
    }

    @Override
    public void setAlpha(int alpha) {
        mPaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        mPaint.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
