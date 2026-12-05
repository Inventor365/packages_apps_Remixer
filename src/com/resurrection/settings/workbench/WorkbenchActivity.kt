/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.workbench

import android.content.pm.ShortcutManager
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
import com.android.settings.R
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.systemui.rr.workbench.WorkbenchSide
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.resurrection.settings.charging.ChargingUi

class WorkbenchActivity : CollapsingToolbarBaseActivity() {

    private lateinit var ui: ChargingUi
    private lateinit var stage: WorkbenchPreviewView
    private lateinit var stageName: TextView
    private lateinit var stageTag: TextView
    private lateinit var options: ViewGroup
    private lateinit var enabledRow: View
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var layoutLeft: MaterialCardView
    private lateinit var layoutTop: MaterialCardView
    private lateinit var layoutLeftPreview: WorkbenchPreviewView
    private lateinit var layoutTopPreview: WorkbenchPreviewView
    private lateinit var windowChips: ChipGroup
    private lateinit var menuRow: View
    private lateinit var menuSwitch: MaterialSwitch
    private lateinit var tileAdd: MaterialButton
    private lateinit var shortcutAdd: MaterialButton
    private lateinit var shortcutSummary: TextView
    private val chips = ArrayList<Chip>()
    private var surface = 0
    private var filling = false
    private val handler = Handler(Looper.getMainLooper())
    private val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                refresh(false)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.remixer_workbench)
        setTitle(R.string.workbench_settings_title)
        findViewById<View>(R.id.workbench_scroll).isNestedScrollingEnabled = false
        ui = ChargingUi(this)

        val stageFrame = findViewById<View>(R.id.workbench_stage)
        stageFrame.background = ui.stage()
        stageFrame.clipToOutline = true
        surface =
            MaterialColors.getColor(
                stageFrame,
                com.google.android.material.R.attr.colorSurfaceContainerHigh,
            )
        stage = findViewById(R.id.workbench_preview)
        stage.setAccent(ui.accent)
        stageName = findViewById(R.id.workbench_stage_name)
        stageTag = findViewById(R.id.workbench_stage_tag)
        options = findViewById(R.id.workbench_options)
        enabledRow = findViewById(R.id.workbench_enabled_row)
        enabledSwitch = findViewById(R.id.workbench_enabled)
        layoutLeft = findViewById(R.id.workbench_layout_left)
        layoutTop = findViewById(R.id.workbench_layout_top)
        layoutLeftPreview = findViewById(R.id.workbench_layout_left_preview)
        layoutTopPreview = findViewById(R.id.workbench_layout_top_preview)
        windowChips = findViewById(R.id.workbench_window_chips)
        menuRow = findViewById(R.id.workbench_menu_row)
        menuSwitch = findViewById(R.id.workbench_menu_switch)
        tileAdd = findViewById(R.id.workbench_tile_add)
        shortcutAdd = findViewById(R.id.workbench_shortcut_add)
        shortcutSummary = findViewById(R.id.workbench_shortcut_summary)

        bindRow(enabledRow, enabledSwitch)
        bindRow(menuRow, menuSwitch)
        for (row in listOf(enabledRow, menuRow, findViewById<View>(R.id.workbench_tile_row),
            findViewById<View>(R.id.workbench_shortcut_row))) {
            row.background = ui.shape(surface, 0, 20f, 0f)
        }
        layoutLeft.setOnClickListener {
            if (isEnabled()) putInt(KEY_LAYOUT, LAYOUT_LEFT)
        }
        layoutTop.setOnClickListener {
            if (isEnabled()) putInt(KEY_LAYOUT, LAYOUT_TOP)
        }
        layoutLeft.accessibilityDelegate = choiceDelegate(layoutLeft)
        layoutTop.accessibilityDelegate = choiceDelegate(layoutTop)
        layoutLeftPreview.setAccent(ui.accent)
        layoutTopPreview.setAccent(ui.accent)

        chips(
            R.string.workbench_windows_flat to WINDOWS_FLAT,
            R.string.workbench_windows_clipped to WINDOWS_CLIPPED,
            R.string.workbench_windows_tilted to WINDOWS_TILTED,
        )
        enabledSwitch.setOnCheckedChangeListener { _, checked ->
            if (filling) return@setOnCheckedChangeListener
            putInt(KEY_ENABLED, if (checked) 1 else 0)
            WorkbenchShortcut.follow(this, isEnabled())
        }
        menuSwitch.setOnCheckedChangeListener { _, checked ->
            if (!filling && isEnabled()) putInt(KEY_RECENTS, if (checked) 1 else 0)
        }
        tileAdd.setOnClickListener {
            if (WorkbenchTile.requestAdd(this)) {
                Toast.makeText(this, R.string.workbench_tile_adding, Toast.LENGTH_SHORT).show()
                handler.postDelayed({ refresh(false) }, 300L)
            } else {
                Toast.makeText(this, R.string.workbench_add_failed, Toast.LENGTH_SHORT).show()
            }
        }
        shortcutAdd.setOnClickListener {
            if (WorkbenchShortcut.requestPin(this)) {
                Toast.makeText(this, R.string.workbench_shortcut_request, Toast.LENGTH_SHORT).show()
                handler.postDelayed({ refresh(false) }, 300L)
            } else {
                Toast.makeText(this, R.string.workbench_add_failed, Toast.LENGTH_SHORT).show()
            }
        }
        refresh(false)
    }

    override fun onResume() {
        super.onResume()
        val resolver = contentResolver
        for (key in listOf(
            KEY_ENABLED,
            KEY_LAYOUT,
            KEY_WINDOWS,
            KEY_RECENTS,
        )) {
            resolver.registerContentObserver(
                Settings.System.getUriFor(key),
                false,
                observer,
                UserHandle.USER_CURRENT,
            )
        }
        resolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.QS_TILES),
            false,
            observer,
            UserHandle.USER_CURRENT,
        )
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        refresh(false)
    }

    override fun onPause() {
        contentResolver.unregisterContentObserver(observer)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun chips(vararg entries: Pair<Int, Int>) {
        val inflater = LayoutInflater.from(windowChips.context)
        entries.forEach { (label, value) ->
            val chip = inflater.inflate(R.layout.remixer_font_chip, windowChips, false) as Chip
            chip.id = View.generateViewId()
            chip.tag = value
            chip.setText(label)
            windowChips.addView(chip)
            chips.add(chip)
        }
        windowChips.setOnCheckedStateChangeListener { group, ids ->
            if (!filling && isEnabled() && ids.isNotEmpty()) {
                val chip = group.findViewById<Chip>(ids[0])
                putInt(KEY_WINDOWS, chip.tag as Int)
            }
        }
    }

    private fun refresh(animate: Boolean) {
        val enabled = isEnabled()
        val layout = getInt(KEY_LAYOUT, LAYOUT_LEFT).coerceIn(LAYOUT_LEFT, LAYOUT_TOP)
        val windows =
            getInt(KEY_WINDOWS, WINDOWS_TILTED).coerceIn(WINDOWS_FLAT, WINDOWS_TILTED)
        val left = layout == LAYOUT_LEFT
        filling = true
        enabledSwitch.isChecked = enabled
        menuSwitch.isChecked = getInt(KEY_RECENTS, 1) == 1
        select(layoutLeft, left)
        select(layoutTop, !left)
        val selected = chips.firstOrNull { it.tag == windows }
        if (selected != null) windowChips.check(selected.id) else windowChips.clearCheck()
        filling = false

        enabledRow.background =
            ui.shape(
                if (enabled) ColorUtils.setAlphaComponent(ui.glow, 0x52) else surface,
                if (enabled) ui.accent else 0,
                20f,
                if (enabled) 2f else 0f,
            )
        stageName.setText(if (left) R.string.workbench_stage_left else R.string.workbench_stage_top)
        stageTag.setText(
            if (!enabled) {
                R.string.workbench_stage_off
            } else {
                when (windows) {
                    WINDOWS_FLAT -> R.string.workbench_stage_flat
                    WINDOWS_CLIPPED -> R.string.workbench_stage_clipped
                    else -> R.string.workbench_stage_tilted
                }
            }
        )
        val side = if (left) WorkbenchSide.LEFT else WorkbenchSide.TOP
        stage.setState(side, windows, enabled, animate)
        layoutLeftPreview.setState(WorkbenchSide.LEFT, windows, true, false)
        layoutTopPreview.setState(WorkbenchSide.TOP, windows, true, false)
        stage.contentDescription =
            stageName.text.toString() + ", " + stageTag.text.toString()
        setEnabled(options, enabled)
        options.alpha = if (enabled) 1f else OFF_ALPHA

        val tileAdded = WorkbenchTile.isAdded(this)
        tileAdd.setText(if (tileAdded) R.string.workbench_added else R.string.workbench_add)
        tileAdd.isEnabled = enabled && !tileAdded

        val manager = getSystemService(ShortcutManager::class.java)
        val supported = manager?.isRequestPinShortcutSupported == true
        val pinned =
            try {
                manager?.pinnedShortcuts?.any { it.id == WorkbenchShortcut.SHORTCUT_ID } == true
            } catch (_: SecurityException) {
                false
            }
        shortcutSummary.setText(
            if (supported || pinned) {
                R.string.workbench_shortcut_summary
            } else {
                R.string.workbench_shortcut_unavailable
            }
        )
        shortcutAdd.setText(if (pinned) R.string.workbench_added else R.string.workbench_add)
        shortcutAdd.isEnabled = enabled && supported && !pinned
    }

    private fun select(card: MaterialCardView, checked: Boolean) {
        card.isChecked = checked
        card.strokeWidth = if (checked) Math.round(2f * ui.density) else 0
        card.strokeColor = if (checked) ui.accent else 0
        card.setCardBackgroundColor(
            if (checked) ColorUtils.setAlphaComponent(ui.glow, 0x52) else surface
        )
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

    private fun choiceDelegate(card: MaterialCardView): View.AccessibilityDelegate =
        object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfo,
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.RadioButton::class.java.name
                info.isCheckable = true
                info.isChecked = card.isChecked
            }
        }

    private fun setEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) setEnabled(view.getChildAt(i), enabled)
        }
    }

    private fun putInt(key: String, value: Int) {
        if (!Settings.System.putIntForUser(
                contentResolver,
                key,
                value,
                UserHandle.USER_CURRENT,
            )
        ) {
            Toast.makeText(this, R.string.workbench_save_failed, Toast.LENGTH_SHORT).show()
            refresh(false)
            return
        }
        refresh(key == KEY_LAYOUT || key == KEY_WINDOWS)
    }

    private fun isEnabled(): Boolean = getInt(KEY_ENABLED, 0) == 1

    private fun getInt(key: String, default: Int): Int =
        Settings.System.getIntForUser(
            contentResolver,
            key,
            default,
            UserHandle.USER_CURRENT,
        )

    companion object {
        private const val KEY_ENABLED = WorkbenchShortcut.KEY_ENABLED
        private const val KEY_LAYOUT = "rr_workbench_layout"
        private const val KEY_WINDOWS = "rr_workbench_windows"
        private const val KEY_RECENTS = "rr_workbench_recents"
        private const val LAYOUT_LEFT = 0
        private const val LAYOUT_TOP = 1
        private const val WINDOWS_FLAT = WorkbenchPreviewView.WINDOWS_FLAT
        private const val WINDOWS_CLIPPED = WorkbenchPreviewView.WINDOWS_CLIPPED
        private const val WINDOWS_TILTED = WorkbenchPreviewView.WINDOWS_TILTED
        private const val OFF_ALPHA = .42f
    }
}
