/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.android.internal.util.rr.DepthWallpaper
import com.android.settings.R
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.resurrection.settings.charging.ChargingUi
import java.util.concurrent.Executors

class DepthActivity : CollapsingToolbarBaseActivity() {

    private lateinit var ui: ChargingUi
    private lateinit var stage: DepthPreviewView
    private lateinit var stageName: TextView
    private lateinit var stageTag: TextView
    private lateinit var options: ViewGroup
    private lateinit var enabledRow: View
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var recutTitle: TextView
    private lateinit var recutSummary: TextView
    private lateinit var recut: MaterialButton
    private lateinit var whereChips: ChipGroup
    private var surface = 0
    private var filling = false
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                refresh(false)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.remixer_depth)
        setTitle(R.string.remixer_depth)
        findViewById<View>(R.id.depth_scroll).isNestedScrollingEnabled = false
        ui = ChargingUi(this)
        val stageFrame = findViewById<View>(R.id.depth_stage)
        stageFrame.background = ui.stage()
        stageFrame.clipToOutline = true
        surface =
            MaterialColors.getColor(
                stageFrame,
                com.google.android.material.R.attr.colorSurfaceContainerHigh,
            )
        stage = findViewById(R.id.depth_preview)
        stageName = findViewById(R.id.depth_stage_name)
        stageTag = findViewById(R.id.depth_stage_tag)
        options = findViewById(R.id.depth_options)
        enabledRow = findViewById(R.id.depth_enabled_row)
        enabledSwitch = findViewById(R.id.depth_enabled)
        recutTitle = findViewById(R.id.depth_recut_title)
        recutSummary = findViewById(R.id.depth_recut_summary)
        recut = findViewById(R.id.depth_recut)
        whereChips = findViewById(R.id.depth_where_chips)
        bindRow(enabledRow, enabledSwitch)
        for (row in listOf(enabledRow, findViewById(R.id.depth_recut_row))) {
            row.background = ui.shape(surface, 0, 20f, 0f)
        }
        addWhere(R.string.depth_show_lock, true)
        addWhere(R.string.depth_show_home, false)
        addWhere(R.string.depth_show_both, false)
        enabledSwitch.setOnCheckedChangeListener { _, checked ->
            if (!filling) {
                if (!putInt(DepthWallpaper.KEY, if (checked) 1 else 0)) return@setOnCheckedChangeListener
                if (checked) DepthWallpaper.requestRecut(this)
                refresh(true)
            }
        }
        recut.setOnClickListener {
            if (isEnabled()) {
                DepthWallpaper.requestRecut(this)
                refresh(true)
            }
        }
        refresh(true)
    }

    override fun onResume() {
        super.onResume()
        val resolver = contentResolver
        for (key in listOf(DepthWallpaper.KEY, DepthWallpaper.HAS_SUBJECT, DepthWallpaper.RECUT)) {
            resolver.registerContentObserver(
                Settings.System.getUriFor(key),
                false,
                observer,
                UserHandle.USER_CURRENT,
            )
        }
        refresh(false)
    }

    override fun onPause() {
        contentResolver.unregisterContentObserver(observer)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
    }

    private fun addWhere(label: Int, enabled: Boolean) {
        val chip = LayoutInflater.from(whereChips.context)
            .inflate(R.layout.remixer_font_chip, whereChips, false) as Chip
        chip.id = View.generateViewId()
        chip.setText(label)
        chip.isEnabled = enabled
        if (!enabled) {
            chip.text = getString(label) + " · " + getString(R.string.depth_later)
        }
        whereChips.addView(chip)
        if (enabled) whereChips.check(chip.id)
    }

    private fun refresh(recutPreview: Boolean) {
        val enabled = isEnabled()
        filling = true
        enabledSwitch.isChecked = enabled
        filling = false
        enabledRow.background =
            ui.shape(
                if (enabled) ColorUtils.setAlphaComponent(ui.glow, 0x52) else surface,
                if (enabled) ui.accent else 0,
                20f,
                if (enabled) 2f else 0f,
            )
        io.execute {
            val has = if (recutPreview || !this::stage.isInitialized) {
                stage.recut(enabled)
            } else {
                stage.hasSubject()
            }
            if (enabled) DepthWallpaper.setHasSubject(this, has)
            handler.post {
                if (isDestroyed) return@post
                stage.invalidate()
                when {
                    !enabled -> {
                        stageName.setText(R.string.depth_stage_off)
                        stageTag.setText(R.string.depth_stage_off_tag)
                        recutTitle.setText(R.string.depth_recut)
                        recutSummary.setText(R.string.depth_recut_summary)
                    }
                    !has -> {
                        stageName.setText(R.string.depth_stage_empty)
                        stageTag.setText(R.string.depth_stage_empty_tag)
                        recutTitle.setText(R.string.depth_no_subject)
                        recutSummary.setText(R.string.depth_recut_empty_summary)
                    }
                    else -> {
                        stageName.setText(R.string.depth_stage_on)
                        stageTag.setText(R.string.depth_stage_on_tag)
                        recutTitle.setText(R.string.depth_recut)
                        recutSummary.setText(R.string.depth_recut_summary)
                    }
                }
                stage.contentDescription =
                    stageName.text.toString() + ", " + stageTag.text.toString()
                setEnabled(options, enabled)
                options.alpha = if (enabled) 1f else OFF_ALPHA
            }
        }
    }

    private fun bindRow(row: View, target: MaterialSwitch) {
        row.setOnClickListener { if (row.isEnabled) target.toggle() }
        row.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfo,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Switch::class.java.name
                    info.isCheckable = true
                    info.isChecked = target.isChecked
                }
            }
    }

    private fun setEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) setEnabled(view.getChildAt(i), enabled)
        }
        whereChips.getChildAt(0)?.isEnabled = enabled
    }

    private fun putInt(key: String, value: Int): Boolean {
        if (!Settings.System.putIntForUser(contentResolver, key, value, UserHandle.USER_CURRENT)) {
            Toast.makeText(this, R.string.depth_save_failed, Toast.LENGTH_SHORT).show()
            refresh(false)
            return false
        }
        return true
    }

    private fun isEnabled(): Boolean =
        Settings.System.getIntForUser(
            contentResolver,
            DepthWallpaper.KEY,
            0,
            UserHandle.USER_CURRENT,
        ) == 1

    companion object {
        private const val OFF_ALPHA = .42f
    }
}
