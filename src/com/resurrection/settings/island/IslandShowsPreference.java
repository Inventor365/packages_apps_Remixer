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

/** What the island may show: a chip per kind, lit while shown. */
public class IslandShowsPreference extends Preference {
    /** The ids System UI reads, in the order of R.array.island_shows_entries. */
    private static final String[] IDS = {"music", "messages", "calls", "timers", "stopwatch",
            "screenrecord", "charging", "scores", "navigation", "live", "recording", "unlock",
            "slider", "flashlight", "downloads", "buds", "hotspot", "vpn", "nowplaying",
            "cast", "lowbattery", "dnd", "clipboard"};
    private static final String KEY_OPTIN = "rr_island_optin";
    private static final Set<String> OPTIN_IDS = Set.of("hotspot", "vpn", "nowplaying",
            "dnd", "clipboard");

    private final CharSequence[] mLabels;
    private final CharSequence mRingerLabel;
    private final boolean mSlider;
    private final boolean mTorch;

    public IslandShowsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_island_chips);
        setSelectable(false);
        setPersistent(false);
        mLabels = context.getResources().getTextArray(R.array.island_shows_entries);
        mRingerLabel = context.getString(R.string.island_shows_ringer);
        mSlider = context.getResources().getBoolean(
                com.android.internal.R.bool.config_hasAlertSlider);
        mTorch = context.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_CAMERA_FLASH);
    }

    /** Comma-separated ids as written, unknown ones kept for future System UI additions. */
    private Set<String> readIds(String key) {
        final String value = Settings.System.getStringForUser(getContext().getContentResolver(),
                key, UserHandle.USER_CURRENT);
        final Set<String> ids = new LinkedHashSet<>();
        if (value != null) {
            for (String id : value.split(",")) {
                final String trimmed = id.trim();
                if (!trimmed.isEmpty()) {
                    ids.add(trimmed);
                }
            }
        }
        return ids;
    }

    private void toggle(String id, TextView chip) {
        final boolean optIn = OPTIN_IDS.contains(id);
        final String key = optIn ? KEY_OPTIN : getKey();
        final Set<String> ids = readIds(key);
        if (!ids.remove(id)) {
            ids.add(id);
        }
        Settings.System.putStringForUser(getContext().getContentResolver(), key,
                TextUtils.join(",", ids), UserHandle.USER_CURRENT);
        chip.setSelected(optIn ? ids.contains(id) : !ids.contains(id));
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        final IslandUi ui = new IslandUi(context);
        final boolean enabled = isEnabled();
        final ViewGroup chips = (ViewGroup) holder.findViewById(R.id.island_chips);
        chips.removeAllViews();
        final Set<String> hidden = readIds(getKey());
        final Set<String> optIn = readIds(KEY_OPTIN);
        for (int i = 0; i < IDS.length; i++) {
            final String id = IDS[i];
            if (!mTorch && id.equals("flashlight")) {
                continue;
            }
            final CharSequence label = !mSlider && id.equals("slider") ? mRingerLabel : mLabels[i];
            final TextView chip = ui.pill(context, label,
                    IslandUi.selected(ColorUtils.setAlphaComponent(ui.accent, 0x29),
                            Color.TRANSPARENT),
                    IslandUi.selected(ui.accent, ui.outline), IslandUi.selected(ui.text, ui.muted),
                    38, 600);
            chip.setSelected(OPTIN_IDS.contains(id) ? optIn.contains(id) : !hidden.contains(id));
            chip.setEnabled(enabled);
            chip.setAlpha(enabled ? 1f : 0.5f);
            chip.setAccessibilityDelegate(IslandUi.CHECKABLE);
            chip.setOnClickListener(v -> toggle(id, chip));
            chips.addView(chip);
        }
    }
}
