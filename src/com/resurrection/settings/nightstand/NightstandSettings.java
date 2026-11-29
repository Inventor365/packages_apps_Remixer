/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.nightstand;

import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.util.Calendar;

/** Remixer › Lock screen › Nightstand: when it runs, the night window, how dim, which face. */
public class NightstandSettings extends SettingsPreferenceFragment {
    static final String KEY_FROM = "rr_nightstand_from";
    static final String KEY_TO = "rr_nightstand_to";
    static final String KEY_FACE = "rr_nightstand_face";
    private static final int DEFAULT_FROM = 22 * 60;
    private static final int DEFAULT_TO = 7 * 60;

    private NightstandPreviewView mPreview;

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);
        addPreferencesFromResource(R.xml.remixer_nightstand);
        timeRow(findPreference(KEY_FROM), DEFAULT_FROM);
        timeRow(findPreference(KEY_TO), DEFAULT_TO);

        ListPreference face = findPreference(KEY_FACE);
        String[] names = getResources().getStringArray(R.array.clock_face_names);
        CharSequence[] entries = new CharSequence[names.length];
        CharSequence[] values = new CharSequence[names.length];
        entries[0] = getString(R.string.nightstand_face_keep);
        values[0] = "-1";
        for (int i = 1; i < names.length; i++) {
            entries[i] = names[i];
            values[i] = String.valueOf(i);
        }
        face.setEntries(entries);
        face.setEntryValues(values);
        if (face.getValue() == null) face.setValue("-1");
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // The preview stays on screen while the options scroll under it.
        View header = setPinnedHeaderView(R.layout.remixer_nightstand_pinned);
        mPreview = header.findViewById(R.id.nightstand_preview);
        // Settings themes turn clipChildren off, which lets rows draw over the preview.
        ViewGroup list = view.findViewById(android.R.id.list_container);
        if (list != null) list.setClipChildren(true);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mPreview != null) mPreview.refresh();
    }

    /** A time of day kept as minutes since midnight. */
    public static void timeRow(Preference row, int def) {
        Context context = row.getContext();
        String key = row.getKey();
        row.setSummary(format(context, minutes(context, key, def)));
        row.setOnPreferenceClickListener(p -> {
            int now = minutes(context, key, def);
            new TimePickerDialog(context, (view, hour, minute) -> {
                Settings.System.putIntForUser(context.getContentResolver(), key,
                        hour * 60 + minute, UserHandle.USER_CURRENT);
                row.setSummary(format(context, hour * 60 + minute));
            }, now / 60, now % 60, DateFormat.is24HourFormat(context)).show();
            return true;
        });
    }

    public static int minutes(Context context, String key, int def) {
        return Settings.System.getIntForUser(context.getContentResolver(), key, def,
                UserHandle.USER_CURRENT);
    }

    public static CharSequence format(Context context, int minutes) {
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, minutes / 60);
        at.set(Calendar.MINUTE, minutes % 60);
        return DateFormat.getTimeFormat(context).format(at.getTime());
    }

    @Override
    public int getMetricsCategory() {
        return MetricsEvent.VIEW_UNKNOWN;
    }
}
