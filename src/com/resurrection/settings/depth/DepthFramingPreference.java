/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.internal.policy.SystemBarUtils;
import com.android.settings.R;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.android.systemui.rr.depth.render.DepthStageDrawer;

import java.util.ArrayList;
import java.util.List;

/**
 * The clock framing deck: Behind, Stacked, Framed and In front, each a live thumbnail of the
 * user's own lock screen drawn by the shared renderer. A pick is saved at once.
 */
public class DepthFramingPreference extends Preference {
    private static final int[] NAMES = {R.string.depth_framing_behind,
            R.string.depth_framing_stacked, R.string.depth_framing_framed,
            R.string.depth_framing_in_front};

    private final List<View> mColumns = new ArrayList<>();
    private final List<FramingThumb> mThumbs = new ArrayList<>();
    private DepthScene mScene;
    private DepthClockView mClock;
    private int mFade = DepthClient.DEFAULT_FADE;
    private int mOpacity = DepthClient.DEFAULT_OPACITY;
    private Runnable mOnPicked;

    public DepthFramingPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_depth_framing);
        setSelectable(false);
        setPersistent(false);
    }

    /** Runs after a pick, so the stage can follow without waiting for the setting. */
    void setOnPicked(Runnable onPicked) {
        mOnPicked = onPicked;
    }

    void setScene(DepthScene scene, DepthClockView clock) {
        mScene = scene;
        mClock = clock;
        for (FramingThumb thumb : mThumbs) {
            thumb.bind(scene, clock);
        }
    }

    void setLook(int fade, int opacity) {
        mFade = fade;
        mOpacity = opacity;
        for (FramingThumb thumb : mThumbs) {
            thumb.setLook(fade, opacity);
        }
    }

    /** The minute changed: the thumbnails' clocks read the shared face again. */
    void invalidateThumbs() {
        for (FramingThumb thumb : mThumbs) {
            thumb.invalidate();
        }
    }

    int value() {
        final int framing = Settings.System.getIntForUser(getContext().getContentResolver(),
                getKey(), DepthClient.DEFAULT_FRAMING, UserHandle.USER_CURRENT);
        return framing >= 0 && framing < NAMES.length ? framing : DepthClient.DEFAULT_FRAMING;
    }

    /** Marks the saved framing; no view is rebuilt. */
    void refresh() {
        final int value = value();
        for (int i = 0; i < mColumns.size(); i++) {
            mColumns.get(i).setSelected(i == value);
        }
    }

    private void pick(int framing) {
        Settings.System.putIntForUser(getContext().getContentResolver(), getKey(), framing,
                UserHandle.USER_CURRENT);
        for (int i = 0; i < mColumns.size(); i++) {
            mColumns.get(i).setSelected(i == framing);
        }
        if (mOnPicked != null) {
            mOnPicked.run();
        }
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        final DepthUi ui = new DepthUi(context);
        final boolean enabled = isEnabled();
        final ViewGroup deck = (ViewGroup) holder.findViewById(R.id.depth_framings);
        deck.removeAllViews();
        mColumns.clear();
        mThumbs.clear();
        final int value = value();
        for (int i = 0; i < NAMES.length; i++) {
            final View column = column(context, ui, i);
            column.setEnabled(enabled);
            column.setAlpha(enabled ? 1f : 0.5f);
            column.setSelected(i == value);
            deck.addView(column);
            mColumns.add(column);
        }
    }

    /** A framing's thumbnail and name; the whole column is the button. */
    private View column(Context context, DepthUi ui, int framing) {
        final float d = ui.density;
        final LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(framing == 0 ? 0 : Math.round(6 * d));
        column.setLayoutParams(lp);
        final GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(14 * d);
        column.setBackground(new RippleDrawable(ColorStateList.valueOf(ui.ripple), null, mask));
        final FramingThumb thumb = new FramingThumb(context, ui, framing);
        thumb.bind(mScene, mClock);
        thumb.setLook(mFade, mOpacity);
        column.addView(thumb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mThumbs.add(thumb);
        final TextView name = new TextView(context);
        name.setText(NAMES[framing]);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        name.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        name.setTextColor(ui.text);
        name.setSingleLine(true);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Math.round(6 * d);
        nameLp.bottomMargin = Math.round(4 * d);
        column.addView(name, nameLp);
        column.setContentDescription(context.getString(NAMES[framing]));
        column.setAccessibilityDelegate(DepthUi.RADIO);
        column.setOnClickListener(v -> pick(framing));
        return column;
    }

    /** One framing drawn small, ringed in the accent while it is the chosen one. */
    private static final class FramingThumb extends View {
        private final DepthUi mUi;
        private final DepthStageDrawer mDrawer = new DepthStageDrawer();
        private final Paint mRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mEmpty = new Paint();
        private final Path mClip = new Path();
        private final RectF mBox = new RectF();
        private final RectF mRingBox = new RectF();
        private final Point mFrame = new Point();
        private final int mStatusBar;
        private DepthClockView mClock;
        private DepthScene mScene;

        FramingThumb(Context context, DepthUi ui, int framing) {
            super(context);
            mUi = ui;
            mDrawer.setFraming(framing);
            mRing.setStyle(Paint.Style.STROKE);
            mRing.setStrokeWidth(2.5f * ui.density);
            mRing.setColor(ui.accent);
            mStatusBar = SystemBarUtils.getStatusBarHeight(context);
            DepthScene.frame(context, null, mFrame);
            // The column passes its selected state down, which draws the ring.
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void bind(DepthScene scene, DepthClockView clock) {
            final boolean resize = scene != null && scene.state != null
                    && (scene.state.width != mFrame.x || scene.state.height != mFrame.y);
            mScene = scene;
            mClock = clock;
            mDrawer.setWallpaper(scene != null ? scene.wallpaper : null);
            mDrawer.setSubject(scene != null ? scene.subject : null);
            mDrawer.setClock(clock);
            DepthScene.frame(getContext(), scene, mFrame);
            if (resize) {
                requestLayout();
            }
            invalidate();
        }

        void setLook(int fade, int opacity) {
            mDrawer.setFade(fade);
            mDrawer.setOpacity(opacity);
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            final float ring = 4 * mUi.density;
            final int height = Math.round((width - 2 * ring) * mFrame.y / (float) mFrame.x
                    + 2 * ring);
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float d = mUi.density;
            final float ring = 4 * d;
            mBox.set(ring, ring, getWidth() - ring, getHeight() - ring);
            final int w = Math.round(mBox.width());
            final int h = Math.round(mBox.height());
            if (w <= 0 || h <= 0) {
                return;
            }
            final float radius = 10 * d;
            mClip.rewind();
            mClip.addRoundRect(mBox, radius, radius, Path.Direction.CW);
            final int save = canvas.save();
            canvas.clipPath(mClip);
            canvas.translate(ring, ring);
            if (mScene == null || mScene.wallpaper == null) {
                mEmpty.setShader(new LinearGradient(0, 0, 0, h, mUi.hsl(0.35f, 0.16f),
                        mUi.hsl(0.3f, 0.06f), Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, mEmpty);
            }
            if (mClock != null) {
                mClock.getFace().setTopInset(mStatusBar * w / (float) mFrame.x);
            }
            mDrawer.draw(canvas, w, h);
            canvas.restoreToCount(save);
            if (isSelected()) {
                mRingBox.set(mBox);
                mRingBox.inset(-1.5f * d, -1.5f * d);
                canvas.drawRoundRect(mRingBox, radius + 1.5f * d, radius + 1.5f * d, mRing);
            }
        }
    }
}
