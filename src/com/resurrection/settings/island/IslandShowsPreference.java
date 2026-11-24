/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.island;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;

import java.util.LinkedHashSet;
import java.util.Set;

/** What the island may show: a chip per kind, lit while shown. Kept as the hidden ids. */
public class IslandShowsPreference extends Preference {
    /** The ids System UI reads, in the order of R.array.island_shows_entries. */
    private static final String[] IDS = {"music", "messages", "calls", "timers", "charging",
            "scores", "navigation", "live", "recording", "unlock", "slider", "flashlight",
            "downloads"};

    private final CharSequence[] mLabels;
    private final boolean mSlider;
    private final boolean mTorch;

    public IslandShowsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_island_chips);
        setSelectable(false);
        setPersistent(false);
        mLabels = context.getResources().getTextArray(R.array.island_shows_entries);
        mSlider = context.getResources().getBoolean(
                com.android.internal.R.bool.config_hasAlertSlider);
        mTorch = context.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_CAMERA_FLASH);
    }

    /** Hidden ids as written, unknown ones kept for whatever System UI adds later. */
    private Set<String> hidden() {
        final String value = Settings.System.getStringForUser(getContext().getContentResolver(),
                getKey(), UserHandle.USER_CURRENT);
        final Set<String> hidden = new LinkedHashSet<>();
        if (value != null) {
            for (String id : value.split(",")) {
                if (!id.trim().isEmpty()) {
                    hidden.add(id.trim());
                }
            }
        }
        return hidden;
    }

    private void toggle(String id, TextView chip) {
        final Set<String> hidden = hidden();
        if (!hidden.remove(id)) {
            hidden.add(id);
        }
        Settings.System.putStringForUser(getContext().getContentResolver(), getKey(),
                TextUtils.join(",", hidden), UserHandle.USER_CURRENT);
        chip.setSelected(!hidden.contains(id));
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        final IslandUi ui = new IslandUi(context);
        final boolean enabled = isEnabled();
        final ViewGroup chips = (ViewGroup) holder.findViewById(R.id.island_chips);
        chips.removeAllViews();
        final Set<String> hidden = hidden();
        for (int i = 0; i < IDS.length; i++) {
            final String id = IDS[i];
            if (!mSlider && id.equals("slider") || !mTorch && id.equals("flashlight")) {
                continue;
            }
            final TextView chip = ui.pill(context, mLabels[i],
                    IslandUi.selected(ColorUtils.setAlphaComponent(ui.accent, 0x29),
                            Color.TRANSPARENT),
                    IslandUi.selected(ui.accent, ui.outline), IslandUi.selected(ui.text, ui.muted),
                    38, 600);
            chip.setSelected(!hidden.contains(id));
            chip.setEnabled(enabled);
            chip.setAlpha(enabled ? 1f : 0.5f);
            chip.setAccessibilityDelegate(IslandUi.CHECKABLE);
            chip.setOnClickListener(v -> toggle(id, chip));
            chips.addView(chip);
        }
    }
}
