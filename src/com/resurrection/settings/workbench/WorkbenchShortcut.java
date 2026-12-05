/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.workbench;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

import com.android.settings.R;

public final class WorkbenchShortcut {
    public static final String ACTION_OPEN =
            "com.android.systemui.action.OPEN_WORKBENCH";
    public static final String KEY_ENABLED = "rr_workbench";
    public static final String SHORTCUT_ID = "rr_workbench";

    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String SYSTEM_UI_SERVICE =
            "com.android.systemui.rr.workbench.screen.WorkbenchShortcutService";
    private static final String TAG = "RrWorkbenchShortcut";

    private WorkbenchShortcut() {}

    public static boolean isEnabled(Context context) {
        return Settings.System.getIntForUser(
                context.getContentResolver(), KEY_ENABLED, 0, UserHandle.USER_CURRENT) == 1;
    }

    public static boolean requestPin(Context context) {
        if (!isEnabled(context)) return false;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null || !manager.isRequestPinShortcutSupported()) return false;
        follow(context, true);
        CharSequence label = context.getString(R.string.workbench_shortcut_label);
        ShortcutInfo shortcut = new ShortcutInfo.Builder(context, SHORTCUT_ID)
                .setIntent(new Intent(context, WorkbenchShortcutActivity.class)
                        .setAction(Intent.ACTION_VIEW))
                .setShortLabel(label)
                .setLongLabel(label)
                .setIcon(Icon.createWithResource(context, R.drawable.remixer_ic_workbench))
                .build();
        try {
            return manager.requestPinShortcut(shortcut, null);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            Log.w(TAG, "Unable to request the Workbench shortcut", e);
            return false;
        }
    }

    public static void follow(Context context, boolean enabled) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return;
        List<String> ids = List.of(SHORTCUT_ID);
        try {
            if (enabled) {
                manager.enableShortcuts(ids);
            } else {
                manager.disableShortcuts(ids, context.getString(R.string.workbench_shortcut_off));
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            Log.w(TAG, "Unable to update the Workbench shortcut", e);
        }
    }

    static Intent systemUiIntent() {
        return new Intent(ACTION_OPEN).setClassName(SYSTEM_UI, SYSTEM_UI_SERVICE);
    }
}
