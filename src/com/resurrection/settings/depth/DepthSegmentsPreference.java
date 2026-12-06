/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.AttributeSet;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;

/** 3D tilt: Off, Subtle or Strong, one segment each, with how far the clock moves. */
public class DepthSegmentsPreference extends Preference {
    static final int[] NAMES = {R.string.depth_tilt_off, R.string.depth_tilt_subtle,
            R.string.depth_tilt_strong};
    /** How far the clock moves at full tilt, in dp, for each level. */
    static final int[] SHIFT_DP = {0, 6, 12};

    private TextView[] mSegments = new TextView[0];
    private TextView mValue;
    private Runnable mOnPicked;

    public DepthSegmentsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_depth_segments);
        setSelectable(false);
        setPersistent(false);
    }

    void setOnPicked(Runnable onPicked) {
        mOnPicked = onPicked;
    }

    static int value(Context context) {
        final int level = Settings.System.getIntForUser(context.getContentResolver(),
                DepthClient.PARALLAX, DepthClient.DEFAULT_PARALLAX, UserHandle.USER_CURRENT);
        return level >= 0 && level < NAMES.length ? level : DepthClient.DEFAULT_PARALLAX;
    }

    static void put(Context context, int level) {
        Settings.System.putIntForUser(context.getContentResolver(), DepthClient.PARALLAX,
                Math.max(0, Math.min(NAMES.length - 1, level)), UserHandle.USER_CURRENT);
    }

    /** Marks the saved level in place. */
    void refresh() {
        final int value = value(getContext());
        for (int i = 0; i < mSegments.length; i++) {
            mSegments[i].setSelected(i == value);
        }
        if (mValue != null) {
            mValue.setText(getContext().getString(R.string.depth_tilt_value, SHIFT_DP[value]));
        }
    }

    private void pick(int level) {
        put(getContext(), level);
        refresh();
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
        mValue = (TextView) holder.findViewById(R.id.depth_segments_value);
        final LinearLayout track = (LinearLayout) holder.findViewById(R.id.depth_segments);
        final GradientDrawable shape = new GradientDrawable();
        shape.setColor(ui.track);
        shape.setStroke(Math.round(ui.density), ui.outline);
        shape.setCornerRadius(23 * ui.density);
        track.setBackground(shape);
        track.setAlpha(enabled ? 1f : 0.5f);
        track.removeAllViews();
        mSegments = new TextView[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            final int level = i;
            final TextView segment = ui.pill(context, context.getString(NAMES[i]),
                    DepthUi.selected(ui.accent, Color.TRANSPARENT), null,
                    DepthUi.selected(ui.onAccent, ui.muted), 38, 700);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    Math.round(38 * ui.density), 1f);
            lp.setMarginStart(i == 0 ? 0 : Math.round(4 * ui.density));
            segment.setPadding(0, 0, 0, 0);
            segment.setEnabled(enabled);
            segment.setOnClickListener(v -> pick(level));
            segment.setAccessibilityDelegate(DepthUi.RADIO);
            track.addView(segment, lp);
            mSegments[i] = segment;
        }
        refresh();
    }
}
