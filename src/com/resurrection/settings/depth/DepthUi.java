/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

/** Colours and pills the depth page and studio share, from the accent's hue like the Island page. */
final class DepthUi {
    /** Read as a radio button, checked while selected. */
    static final View.AccessibilityDelegate RADIO = new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(host.isSelected() ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
                    : AccessibilityNodeInfo.CHECKED_STATE_FALSE);
        }
    };

    final float density;
    /** Filled pills, the chosen framing's ring and chosen chips. */
    final int accent;
    /** Text and icons on {@link #accent}. */
    final int onAccent;
    /** The accent the lock screen draws with: the clock's colon, the frame and the rim. */
    final int sceneAccent;
    final int text;
    final int muted;
    final int outline;
    final int track;
    final int tile;
    /** Pressed, over the page's own surfaces. */
    final int ripple;
    private final float mHue;
    private final float mSat;

    DepthUi(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        final float[] hsl = new float[3];
        ColorUtils.colorToHSL(context.getColor(android.R.color.system_accent1_500), hsl);
        mHue = hsl[0];
        mSat = hsl[1] < 0.12f ? 0 : 1;
        accent = hsl(1f, 0.5f);
        onAccent = hsl(0.7f, 0.1f);
        sceneAccent = context.getColor(android.R.color.system_accent1_400);
        text = context.getColor(com.android.internal.R.color.materialColorOnSurface);
        muted = context.getColor(com.android.internal.R.color.materialColorOnSurfaceVariant);
        outline = context.getColor(com.android.internal.R.color.materialColorOutlineVariant);
        track = context.getColor(com.android.internal.R.color.materialColorSurfaceContainerLowest);
        tile = context.getColor(com.android.internal.R.color.materialColorSurfaceContainer);
        ripple = text & 0x1FFFFFFF;
    }

    /** The accent's hue at this saturation and lightness; grey for a grey accent. */
    int hsl(float saturation, float lightness) {
        return ColorUtils.HSLToColor(new float[] {mHue, saturation * mSat, lightness});
    }

    int dp(float value) {
        return Math.round(value * density);
    }

    /** The stage: dark at the top for the status bar, lit by the accent from below. */
    GradientDrawable stage() {
        final GradientDrawable bg = new GradientDrawable();
        bg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        bg.setGradientCenter(0.5f, 1.25f);
        bg.setGradientRadius(260 * density);
        bg.setColors(new int[] {hsl(0.75f, 0.38f), hsl(0.7f, 0.14f), hsl(0.4f, 0.06f)},
                new float[] {0f, 0.45f, 0.85f});
        bg.setCornerRadius(26 * density);
        bg.setStroke(Math.round(density), hsl(0.12f, 0.21f));
        return bg;
    }

    /** A rounded tile, outlined in the accent when {@code ring} is set. */
    GradientDrawable tile(float radiusDp, boolean ring) {
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(tile);
        bg.setCornerRadius(radiusDp * density);
        if (ring) {
            bg.setStroke(Math.round(1.5f * density), ColorUtils.setAlphaComponent(accent, 0x99));
        }
        return bg;
    }

    static ColorStateList selected(int on, int off) {
        return new ColorStateList(new int[][] {{android.R.attr.state_selected}, {}},
                new int[] {on, off});
    }

    static ColorStateList enabled(int on, int off) {
        return new ColorStateList(new int[][] {{android.R.attr.state_enabled}, {}},
                new int[] {on, off});
    }

    /**
     * A pill whose fill, outline and text follow its state. The background is set once: a
     * ripple swapped out while pressed keeps the window redrawing for seconds.
     */
    TextView pill(Context context, CharSequence label, ColorStateList fill, ColorStateList stroke,
            ColorStateList textColor, float heightDp, int weight) {
        final TextView pill = new TextView(context);
        pill.setText(label);
        pill.setGravity(Gravity.CENTER);
        pill.setSingleLine(true);
        pill.setEllipsize(TextUtils.TruncateAt.END);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pill.setTypeface(Typeface.create(Typeface.DEFAULT, weight, false));
        pill.setTextColor(textColor);
        final int pad = dp(14);
        pill.setPadding(pad, 0, pad, 0);
        pill.setMinHeight(dp(heightDp));
        setPillBackground(pill, fill, stroke, heightDp, ripple);
        return pill;
    }

    void setPillBackground(View pill, ColorStateList fill, ColorStateList stroke, float heightDp,
            int rippleColor) {
        final GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(heightDp / 2f * density);
        shape.setColor(fill);
        if (stroke != null) {
            shape.setStroke(Math.round(1.5f * density), stroke);
        }
        pill.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null));
    }

    /** The filled accent pill, e.g. Apply. */
    void accentPill(TextView pill, float heightDp) {
        pill.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        pill.setTextColor(enabled(onAccent, text & 0x61FFFFFF));
        setPillBackground(pill, enabled(accent, text & 0x1FFFFFFF), null, heightDp, ripple);
    }

    /** An outlined pill over the page, e.g. Wake. */
    void outlinePill(TextView pill, float heightDp) {
        pill.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        pill.setTextColor(text);
        setPillBackground(pill, ColorStateList.valueOf(Color.TRANSPARENT),
                ColorStateList.valueOf(outline), heightDp, ripple);
    }
}
