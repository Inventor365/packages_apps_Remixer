/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.island;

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

/** How an app goes into the island when you go home, one segment each. Kept as an int. */
public class IslandMotionPreference extends Preference {
    private final CharSequence[] mMotions;
    private TextView[] mSegments = new TextView[0];

    public IslandMotionPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_island_motion);
        setSelectable(false);
        setPersistent(false);
        mMotions = context.getResources().getTextArray(R.array.island_motions);
    }

    private int value() {
        return Settings.System.getIntForUser(getContext().getContentResolver(), getKey(), 0,
                UserHandle.USER_CURRENT);
    }

    private void pick(int motion) {
        Settings.System.putIntForUser(getContext().getContentResolver(), getKey(), motion,
                UserHandle.USER_CURRENT);
        for (int i = 0; i < mSegments.length; i++) {
            mSegments[i].setSelected(i == motion);
        }
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        final IslandUi ui = new IslandUi(context);
        final boolean enabled = isEnabled();
        final LinearLayout track = (LinearLayout) holder.findViewById(R.id.island_motions);
        final GradientDrawable shape = new GradientDrawable();
        shape.setColor(ui.track);
        shape.setStroke(Math.round(ui.density), ui.outline);
        shape.setCornerRadius(23 * ui.density);
        track.setBackground(shape);
        track.setAlpha(enabled ? 1f : 0.5f);
        track.removeAllViews();
        mSegments = new TextView[mMotions.length];
        final int value = value();
        for (int i = 0; i < mMotions.length; i++) {
            final int motion = i;
            final TextView segment = ui.pill(context, mMotions[i],
                    IslandUi.selected(ui.accent, Color.TRANSPARENT), null,
                    IslandUi.selected(ui.onAccent, ui.muted), 38, 700);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    Math.round(38 * ui.density), 1f);
            lp.setMarginStart(i == 0 ? 0 : Math.round(4 * ui.density));
            segment.setPadding(0, 0, 0, 0);
            segment.setSelected(i == value);
            segment.setEnabled(enabled);
            segment.setOnClickListener(v -> pick(motion));
            segment.setAccessibilityDelegate(IslandUi.RADIO);
            track.addView(segment, lp);
            mSegments[i] = segment;
        }
    }
}
