/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.android.systemui.rr.island.render.IslandRenderer;

/** One look in the deck: a small pill drawn by the island's own renderer on an accent tile. */
final class IslandLookView extends View {
    private static final int MUSIC = 0xFFFF5C8A;

    private final IslandUi mUi;
    private final IslandRenderer mRenderer;
    private final int mLook;
    private final Paint mTile = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mTileBox = new RectF();
    private final RectF mRingBox = new RectF();
    private final RectF mPill = new RectF();

    IslandLookView(Context context, IslandUi ui, int look, int accent) {
        super(context);
        mUi = ui;
        mLook = look;
        mRenderer = new IslandRenderer(context);
        mRenderer.setLook(look);
        mRenderer.setAccent(accent);
        mRing.setStyle(Paint.Style.STROKE);
        mRing.setStrokeWidth(2.5f * ui.density);
        mRing.setColor(ui.accent);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        final float d = mUi.density;
        // The chosen look's ring sits just outside the tile.
        mTileBox.set(3 * d, 3 * d, w - 3 * d, h - 3 * d);
        mRingBox.set(mTileBox);
        mRingBox.inset(-1.25f * d, -1.25f * d);
        mTile.setShader(new LinearGradient(0, mTileBox.top, 0, mTileBox.bottom,
                mUi.hsl(0.7f, 0.17f), mUi.hsl(0.35f, 0.08f), Shader.TileMode.CLAMP));
        final float half = Math.min(25 * d, mTileBox.width() / 2f - 12 * d);
        mPill.set(w / 2f - half, mTileBox.top + 10 * d, w / 2f + half, mTileBox.top + 24 * d);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float d = mUi.density;
        canvas.drawRoundRect(mTileBox, 16 * d, 16 * d, mTile);
        final float cx = mPill.centerX();
        final float cy = mPill.centerY();
        if (mLook == IslandRenderer.LOOK_GHOST) {
            mRenderer.drawRing(canvas, cx, cy, 6.5f * d, MUSIC, 0.36f, 1f);
        } else {
            mRenderer.drawBody(canvas, mPill, IslandRenderer.Companion.withAlpha(MUSIC, 0.6f), 0,
                    1f);
        }
        mRenderer.drawLens(canvas, cx, cy, 4 * d);
        if (isSelected()) {
            canvas.drawRoundRect(mRingBox, 17.25f * d, 17.25f * d, mRing);
        }
    }
}
