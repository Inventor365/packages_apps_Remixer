/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.island;

import android.content.Context;
import android.graphics.Color;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;

import java.util.LinkedHashSet;
import java.util.Set;

/** EdgeSweep trigger chips; unset defaults to all four events enabled. */
public class IslandSweepEventsPreference extends Preference {
    private static final String[] IDS = {"alerts", "track", "charge", "card"};

    private final CharSequence[] mLabels;

    public IslandSweepEventsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_island_sweep_events);
        setSelectable(false);
        setPersistent(false);
        mLabels = context.getResources().getTextArray(R.array.island_sweep_events_entries);
    }

    private Set<String> readEvents() {
        final String value = Settings.System.getStringForUser(getContext().getContentResolver(),
                getKey(), UserHandle.USER_CURRENT);
        final Set<String> events = new LinkedHashSet<>();
        if (value == null) {
            for (String id : IDS) {
                events.add(id);
            }
            return events;
        }
        for (String id : value.split(",")) {
            final String trimmed = id.trim();
            if (!trimmed.isEmpty()) {
                events.add(trimmed);
            }
        }
        return events;
    }

    private void toggle(String id, TextView chip) {
        final Set<String> events = readEvents();
        if (!events.remove(id)) {
            events.add(id);
        }
        Settings.System.putStringForUser(getContext().getContentResolver(), getKey(),
                TextUtils.join(",", events), UserHandle.USER_CURRENT);
        chip.setSelected(events.contains(id));
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        final IslandUi ui = new IslandUi(context);
        final boolean enabled = isEnabled();
        final View title = holder.findViewById(android.R.id.title);
        if (title != null) {
            title.setAlpha(enabled ? 1f : 0.5f);
        }
        final ViewGroup chips = (ViewGroup) holder.findViewById(R.id.island_sweep_events);
        chips.removeAllViews();
        final Set<String> events = readEvents();
        for (int i = 0; i < IDS.length; i++) {
            final String id = IDS[i];
            final TextView chip = ui.pill(context, mLabels[i],
                    IslandUi.selected(ColorUtils.setAlphaComponent(ui.accent, 0x29),
                            Color.TRANSPARENT),
                    IslandUi.selected(ui.accent, ui.outline), IslandUi.selected(ui.text, ui.muted),
                    38, 600);
            chip.setSelected(events.contains(id));
            chip.setEnabled(enabled);
            chip.setAlpha(enabled ? 1f : 0.5f);
            chip.setAccessibilityDelegate(IslandUi.CHECKABLE);
            chip.setOnClickListener(v -> toggle(id, chip));
            chips.addView(chip);
        }
    }
}
