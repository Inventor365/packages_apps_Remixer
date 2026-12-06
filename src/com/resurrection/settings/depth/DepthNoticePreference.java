/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;

/**
 * Why depth can't show right now, above the main switch: no subject yet, a subject cut for an
 * older wallpaper, or a wallpaper depth can't use. Hidden while all is well.
 */
public class DepthNoticePreference extends Preference {
    private CharSequence mAction;
    private Runnable mOnAction;

    public DepthNoticePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_depth_notice);
        setSelectable(false);
        setPersistent(false);
        setVisible(false);
    }

    /** Shows the card; {@code action} is the button's label, null for none. */
    void show(CharSequence title, CharSequence body, CharSequence action, Runnable onAction) {
        setTitle(title);
        setSummary(body);
        mAction = action;
        mOnAction = onAction;
        setVisible(true);
        notifyChanged();
    }

    void hide() {
        setVisible(false);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final DepthUi ui = new DepthUi(getContext());
        final View card = holder.findViewById(R.id.depth_notice_card);
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(ui.tile);
        bg.setCornerRadius(24 * ui.density);
        bg.setStroke(Math.round(1.5f * ui.density), ui.accent);
        card.setBackground(bg);
        final TextView title = (TextView) holder.findViewById(android.R.id.title);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        title.setTextColor(ui.text);
        ((TextView) holder.findViewById(android.R.id.summary)).setTextColor(ui.muted);
        final TextView action = (TextView) holder.findViewById(R.id.depth_notice_action);
        if (mAction == null) {
            action.setVisibility(View.GONE);
            return;
        }
        action.setVisibility(View.VISIBLE);
        action.setText(mAction);
        ui.accentPill(action, 40);
        action.setOnClickListener(v -> {
            if (mOnAction != null) {
                mOnAction.run();
            }
        });
    }
}
