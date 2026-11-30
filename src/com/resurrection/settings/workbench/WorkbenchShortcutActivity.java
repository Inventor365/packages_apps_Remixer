/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.workbench;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

public class WorkbenchShortcutActivity extends Activity {
    private static final String TAG = "RrWorkbenchShortcut";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (WorkbenchShortcut.isEnabled(this)) {
            Intent intent = WorkbenchShortcut.systemUiIntent();
            try {
                startService(intent);
            } catch (IllegalStateException | SecurityException e) {
                Log.w(TAG, "Unable to open Workbench", e);
            }
        }
        finish();
    }
}
