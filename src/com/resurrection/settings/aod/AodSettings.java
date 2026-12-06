/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.aod;

import android.content.Context;
import android.content.res.Resources;
import android.hardware.display.AmbientDisplayConfiguration;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.resurrection.settings.ClockFaceActivity;
import com.resurrection.settings.RemixerSection;
import com.resurrection.settings.nightstand.NightstandSettings;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class AodSettings extends SettingsPreferenceFragment {
    static final String KEY_MODE = "rr_aod_mode";
    static final String KEY_FROM = "rr_aod_from";
    static final String KEY_TO = "rr_aod_to";
    private static final String KEY_FACE = "remixer_aod_face";
    private static final String KEY_MINMODE = "rr_aod_minmode_enabled";
    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";
    private static final int DEFAULT_FROM = 7 * 60;
    private static final int DEFAULT_TO = 23 * 60;
    private static final int DAY = 24 * 60;

    private static final int MODE_SETTINGS = 0;
    private static final int MODE_ALL_DAY = 1;
    private static final int MODE_SCHEDULED = 2;
    private static final int MODE_TAP_LIFT = 3;
    private static final int MODE_NOTIFICATIONS = 4;
    private static final int[] MODE_NAMES = {R.string.aod_mode_settings,
            R.string.aod_mode_all_day, R.string.aod_mode_scheduled, R.string.aod_mode_tap_lift,
            R.string.aod_mode_notifications};

    private AmbientDisplayConfiguration mConfig;
    private ListPreference mMode;
    private Preference mFrom;
    private Preference mTo;
    private Preference mFace;
    private AodPreviewView mPreview;

    public static boolean isAvailable(Context context) {
        return new AmbientDisplayConfiguration(context).ambientDisplayAvailable();
    }

    public static String summary(Context context) {
        return summary(context, mode(context), from(context), to(context));
    }

    public static String summary(Context context, int mode, int from, int to) {
        if (mode != MODE_SCHEDULED) {
            return context.getString(MODE_NAMES[mode >= 0 && mode < MODE_NAMES.length ? mode
                    : MODE_SETTINGS]);
        }
        return context.getString(R.string.aod_mode_scheduled_window,
                NightstandSettings.format(context, from), NightstandSettings.format(context, to));
    }

    public static void restore(Context context, int mode, int from, int to) {
        if (from >= 0 && from < DAY) {
            Settings.System.putIntForUser(context.getContentResolver(), KEY_FROM, from,
                    UserHandle.USER_CURRENT);
        }
        if (to >= 0 && to < DAY) {
            Settings.System.putIntForUser(context.getContentResolver(), KEY_TO, to,
                    UserHandle.USER_CURRENT);
        }
        AmbientDisplayConfiguration config = new AmbientDisplayConfiguration(context);
        if (mode >= 0 && mode < MODE_NAMES.length && supported(context, config, mode)
                && mode != mode(context)) {
            apply(context, config, mode);
        }
    }

    static boolean showsNow(Context context) {
        int mode = mode(context);
        if (mode == MODE_SCHEDULED) {
            Calendar now = Calendar.getInstance();
            int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
            int from = from(context);
            int to = to(context);
            return from <= to ? minute >= from && minute < to : minute >= from || minute < to;
        }
        return mode == MODE_ALL_DAY || (mode == MODE_SETTINGS
                && new AmbientDisplayConfiguration(context).alwaysOnEnabled(
                        UserHandle.USER_CURRENT));
    }

    public static int mode(Context context) {
        AmbientDisplayConfiguration config = new AmbientDisplayConfiguration(context);
        int user = UserHandle.USER_CURRENT;
        boolean on = config.alwaysOnEnabled(user);
        boolean gesture = tapAmbient(context, config, user) || config.pickupGestureAmbient(user);
        int mode = Settings.System.getIntForUser(context.getContentResolver(), KEY_MODE,
                MODE_SETTINGS, user);
        boolean holds = switch (mode) {
            case MODE_ALL_DAY -> on;
            case MODE_SCHEDULED -> config.alwaysOnAvailable();
            case MODE_TAP_LIFT -> !on && gesture;
            case MODE_NOTIFICATIONS -> !on && !gesture && config.pulseOnNotificationEnabled(user);
            default -> false;
        };
        return holds ? mode : MODE_SETTINGS;
    }

    private static boolean tapAmbient(Context context, AmbientDisplayConfiguration config,
            int user) {
        if (config.tapSensorAvailable()) {
            return config.tapGestureAmbient(user);
        }
        return Settings.Secure.getIntForUser(context.getContentResolver(),
                Settings.Secure.DOZE_TAP_GESTURE_AMBIENT, 0, user) != 0
                && RemixerSection.tapAmbientAvailable(context);
    }

    private static boolean supported(Context context, AmbientDisplayConfiguration config,
            int mode) {
        return switch (mode) {
            case MODE_ALL_DAY, MODE_SCHEDULED -> config.alwaysOnAvailable();
            case MODE_TAP_LIFT -> RemixerSection.tapAmbientAvailable(context)
                    || config.dozePickupSensorAvailable();
            case MODE_NOTIFICATIONS -> config.pulseOnNotificationAvailable();
            default -> true;
        };
    }

    public static int from(Context context) {
        return NightstandSettings.minutes(context, KEY_FROM, DEFAULT_FROM);
    }

    public static int to(Context context) {
        return NightstandSettings.minutes(context, KEY_TO, DEFAULT_TO);
    }

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);
        addPreferencesFromResource(R.xml.remixer_aod);
        mConfig = new AmbientDisplayConfiguration(getContext());
        mMode = findPreference(KEY_MODE);
        mFrom = findPreference(KEY_FROM);
        mTo = findPreference(KEY_TO);
        mFace = findPreference(KEY_FACE);

        List<CharSequence> entries = new ArrayList<>();
        List<CharSequence> values = new ArrayList<>();
        for (int mode = 0; mode < MODE_NAMES.length; mode++) {
            if (supported(getContext(), mConfig, mode)) {
                entries.add(getString(MODE_NAMES[mode]));
                values.add(String.valueOf(mode));
            }
        }
        mMode.setEntries(entries.toArray(new CharSequence[0]));
        mMode.setEntryValues(values.toArray(new CharSequence[0]));
        mMode.setOnPreferenceChangeListener((preference, value) -> {
            int mode = Integer.parseInt((String) value);
            if (mode != mode(getContext())) {
                apply(getContext(), mConfig, mode);
            }
            showTimes(mode == MODE_SCHEDULED);
            return true;
        });
        NightstandSettings.timeRow(mFrom, DEFAULT_FROM);
        NightstandSettings.timeRow(mTo, DEFAULT_TO);
        mFace.setIntent(ClockFaceActivity.aodIntent(getContext()));

        if (!isMinModeSupported(getContext())) {
            Preference minMode = findPreference(KEY_MINMODE);
            if (minMode != null) {
                getPreferenceScreen().removePreference(minMode);
            }
        }
    }

    private static boolean isMinModeSupported(Context context) {
        try {
            Context sysUiContext = context.createPackageContext(SYSTEMUI_PACKAGE, 0);
            Resources res = sysUiContext.getResources();
            int resId = res.getIdentifier("config_minmode_enabled", "bool", SYSTEMUI_PACKAGE);
            return resId != 0 && res.getBoolean(resId);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        View header = setPinnedHeaderView(R.layout.remixer_aod_pinned);
        mPreview = header.findViewById(R.id.aod_preview);
        ViewGroup list = view.findViewById(android.R.id.list_container);
        if (list != null) list.setClipChildren(true);
    }

    @Override
    public void onResume() {
        super.onResume();
        int mode = mode(getContext());
        mMode.setValue(String.valueOf(mode));
        showTimes(mode == MODE_SCHEDULED);
        mFace.setSummary(ClockFaceActivity.currentAodName(getContext()));
        if (mPreview != null) mPreview.refresh();
    }

    private void showTimes(boolean shown) {
        mFrom.setVisible(shown);
        mTo.setVisible(shown);
    }

    private static void apply(Context context, AmbientDisplayConfiguration config, int mode) {
        switch (mode) {
            case MODE_ALL_DAY -> putSecure(context, Settings.Secure.DOZE_ALWAYS_ON, 1);
            case MODE_SCHEDULED -> putSecure(context, Settings.Secure.DOZE_ALWAYS_ON, 0);
            case MODE_TAP_LIFT -> {
                putSecure(context, Settings.Secure.DOZE_ALWAYS_ON, 0);
                if (RemixerSection.tapAmbientAvailable(context)) {
                    putSecure(context, Settings.Secure.DOZE_TAP_SCREEN_GESTURE, 1);
                    putSecure(context, Settings.Secure.DOZE_TAP_GESTURE_AMBIENT, 1);
                    if (!config.tapSensorAvailable()) {
                        putSecure(context, Settings.Secure.DOZE_ENABLED, 1);
                    }
                }
                if (config.dozePickupSensorAvailable()) {
                    putSecure(context, Settings.Secure.DOZE_PICK_UP_GESTURE, 1);
                    putSecure(context, Settings.Secure.DOZE_PICK_UP_GESTURE_AMBIENT, 1);
                }
            }
            case MODE_NOTIFICATIONS -> {
                putSecure(context, Settings.Secure.DOZE_ALWAYS_ON, 0);
                putSecure(context, Settings.Secure.DOZE_ENABLED, 1);
                putSecure(context, Settings.Secure.DOZE_TAP_GESTURE_AMBIENT, 0);
                putSecure(context, Settings.Secure.DOZE_PICK_UP_GESTURE_AMBIENT, 0);
            }
            default -> { }
        }
        Settings.System.putIntForUser(context.getContentResolver(), KEY_MODE, mode,
                UserHandle.USER_CURRENT);
    }

    private static void putSecure(Context context, String key, int value) {
        Settings.Secure.putIntForUser(context.getContentResolver(), key, value,
                UserHandle.USER_CURRENT);
    }

    @Override
    public int getMetricsCategory() {
        return MetricsEvent.VIEW_UNKNOWN;
    }
}
