/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.workbench

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.provider.Settings
import android.util.Log

object WorkbenchTile {

    const val TILE_SPEC = "rrworkbench"
    const val ACTION_ADD = "com.android.systemui.action.ADD_WORKBENCH_TILE"

    fun isAdded(context: Context): Boolean {
        val value =
            Settings.Secure.getStringForUser(
                context.contentResolver,
                Settings.Secure.QS_TILES,
                UserHandle.USER_CURRENT,
            ) ?: return false
        return value.split(',').any { it.trim() == TILE_SPEC }
    }

    fun requestAdd(context: Context): Boolean {
        if (!WorkbenchShortcut.isEnabled(context)) return false
        return try {
            context.startService(
                Intent(ACTION_ADD).setClassName(SYSTEM_UI, SYSTEM_UI_SERVICE)
            ) != null
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to add the Workbench tile", e)
            false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Unable to add the Workbench tile", e)
            false
        }
    }

    private const val SYSTEM_UI = "com.android.systemui"
    private const val SYSTEM_UI_SERVICE =
        "com.android.systemui.rr.workbench.screen.WorkbenchTileAddService"
    private const val TAG = "RrWorkbenchTile"
}
