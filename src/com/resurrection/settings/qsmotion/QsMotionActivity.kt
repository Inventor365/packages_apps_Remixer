/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.qsmotion

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.PowerManager
import android.os.UserHandle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.android.internal.rr.RemixMotion
import com.android.settings.R
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.systemui.rr.qsmotion.QsMotionFeel
import com.android.systemui.rr.qsmotion.QsMotionOrder
import com.android.systemui.rr.qsmotion.QsMotionPages
import com.android.systemui.rr.qsmotion.QsMotionSettings
import com.android.systemui.rr.qsmotion.QsMotionShape
import com.android.systemui.rr.qsmotion.QsMotionSpec
import com.android.systemui.rr.qsmotion.QsMotionTouch
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.resurrection.settings.charging.ChargingUi

class QsMotionActivity : CollapsingToolbarBaseActivity() {

    private data class State(
        val motion: String,
        val mix: String,
        val pages: String,
        val touch: String,
        val tune: String,
        val pull: Boolean,
    )

    private class Card(val view: View, val spec: QsMotionSpec, val panel: QsMotionPanelView)

    private lateinit var ui: ChargingUi
    private lateinit var stage: QsMotionPanelView
    private lateinit var name: TextView
    private lateinit var tag: TextView
    private lateinit var mixCard: View
    private lateinit var apply: MaterialButton
    private lateinit var shapes: ChipGroup
    private lateinit var orders: ChipGroup
    private lateinit var feels: ChipGroup
    private val cards = ArrayList<Card>()
    private var surface = 0
    private var filling = false

    private var spec = QsMotionSpec.STOCK
    private var pages = QsMotionPages.SLIDE
    private var touch = QsMotionTouch.STOCK
    private var bounce = QsMotionSettings.DEFAULT_BOUNCE
    private var speed = QsMotionSettings.DEFAULT_SPEED
    private var pull = true
    private var shape = QsMotionShape.SLIDE
    private var order = QsMotionOrder.FINGER
    private var feel = QsMotionFeel.WOBBLY
    private lateinit var applied: State

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.remixer_qs_motion)
        findViewById<View>(R.id.qs_motion_scroll).isNestedScrollingEnabled = false
        setTitle(R.string.qs_motion_title)
        ui = ChargingUi(this)
        read()

        val stageFrame = findViewById<View>(R.id.qs_motion_stage)
        stageFrame.background = ui.stage()
        stageFrame.clipToOutline = true
        stage = findViewById(R.id.qs_motion_panel)
        stage.twoPages = true
        stage.onColor = ui.accent
        stage.offColor = 0x33FFFFFF
        name = findViewById(R.id.qs_motion_name)
        tag = findViewById(R.id.qs_motion_tag)
        surface =
            MaterialColors.getColor(
                stageFrame,
                com.google.android.material.R.attr.colorSurfaceContainerHigh,
            )

        deck()
        mixCard = findViewById(R.id.qs_motion_mix)
        findViewById<ImageView>(R.id.qs_motion_mix_icon).imageTintList =
            ColorStateList.valueOf(ui.accent)
        mixCard.setOnClickListener { choose(QsMotionSpec.mix(shape, order, feel)) }

        val pullRow = findViewById<View>(R.id.qs_motion_pull_row)
        val pullSwitch = findViewById<MaterialSwitch>(R.id.qs_motion_pull)
        pullRow.background = ui.shape(surface, 0, 20f, 0f)
        pullSwitch.isChecked = pull
        pullRow.setOnClickListener {
            pull = !pull
            pullSwitch.isChecked = pull
            update(true)
        }

        chips(R.id.qs_motion_pages, QsMotionPages.entries, PAGES, pages) {
            pages = it
            update(true)
        }
        chips(R.id.qs_motion_touch, QsMotionTouch.entries, TOUCH, touch) {
            touch = it
            update(true)
        }
        shapes = chips(R.id.qs_motion_shapes, QsMotionShape.MIXABLE, SHAPES, null) {
            shape = it
            choose(QsMotionSpec.mix(shape, order, feel))
        }
        orders = chips(R.id.qs_motion_orders, QsMotionOrder.entries, ORDERS, null) {
            order = it
            choose(QsMotionSpec.mix(shape, order, feel))
        }
        feels = chips(R.id.qs_motion_feels, QsMotionFeel.entries, FEELS, null) {
            feel = it
            choose(QsMotionSpec.mix(shape, order, feel))
        }

        slider(R.id.qs_motion_bounce, bounce) { bounce = it }
        slider(R.id.qs_motion_speed, speed) { speed = it }

        apply = findViewById(R.id.qs_motion_apply)
        apply.setOnClickListener {
            write()
            update(false)
        }
        update(true)
    }

    private fun deck() {
        val grid = findViewById<GridLayout>(R.id.qs_motion_deck)
        val inflater = LayoutInflater.from(grid.context)
        val gap = Math.round(4 * ui.density)
        QsMotionSpec.PRESETS.forEachIndexed { i, preset ->
            val card = inflater.inflate(R.layout.remixer_qs_motion_card, grid, false)
            val params =
                GridLayout.LayoutParams(
                    GridLayout.spec(i / 3),
                    GridLayout.spec(i % 3, 1f),
                )
            params.width = 0
            params.setMargins(gap, gap, gap, gap)
            card.layoutParams = params
            val panel = card.findViewById<QsMotionPanelView>(R.id.qs_motion_card_panel)
            panel.onColor = ui.accent
            card.findViewById<TextView>(R.id.qs_motion_card_name).setText(NAMES[i])
            card.setOnClickListener { choose(preset) }
            grid.addView(card)
            cards.add(Card(card, preset, panel))
        }
    }

    private fun <T> chips(
        id: Int,
        values: List<T>,
        labels: IntArray,
        selected: T?,
        onPick: (T) -> Unit,
    ): ChipGroup {
        val group = findViewById<ChipGroup>(id)
        val inflater = LayoutInflater.from(group.context)
        values.forEachIndexed { i, value ->
            val chip = inflater.inflate(R.layout.remixer_font_chip, group, false) as Chip
            chip.setText(labels[i])
            chip.id = View.generateViewId()
            chip.tag = value
            group.addView(chip)
            if (value == selected) group.check(chip.id)
        }
        group.setOnCheckedStateChangeListener { g, ids ->
            if (!filling && ids.isNotEmpty()) {
                @Suppress("UNCHECKED_CAST") onPick(g.findViewById<View>(ids[0]).tag as T)
            }
        }
        return group
    }

    private fun check(group: ChipGroup, value: Any?) {
        for (i in 0 until group.childCount) {
            val chip = group.getChildAt(i)
            if (chip.tag == value) {
                group.check(chip.id)
                return
            }
        }
        group.clearCheck()
    }

    private fun slider(id: Int, value: Int, onChange: (Int) -> Unit) {
        val slider = findViewById<Slider>(id)
        val steps = Math.round((value - slider.valueFrom) / slider.stepSize)
        slider.value =
            (slider.valueFrom + steps * slider.stepSize).coerceIn(slider.valueFrom, slider.valueTo)
        slider.addOnChangeListener { _, v, fromUser ->
            if (fromUser) {
                onChange(Math.round(v))
                update(false)
            }
        }
        slider.addOnSliderTouchListener(
            object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {}

                override fun onStopTrackingTouch(slider: Slider) {
                    update(true)
                }
            }
        )
    }

    private fun choose(spec: QsMotionSpec) {
        this.spec = spec
        if (spec.id != QsMotionSpec.MIX && spec.shape in QsMotionShape.MIXABLE) {
            shape = spec.shape
            order = spec.order
            feel = spec.feel
        }
        update(true)
    }

    private fun update(replay: Boolean) {
        val mixed = spec.id == QsMotionSpec.MIX
        val preset = QsMotionSpec.PRESETS.indexOfFirst { it.id == spec.id }
        name.setText(if (mixed) R.string.qs_motion_mix else NAMES[preset.coerceAtLeast(0)])
        val paused = paused()
        if (paused != 0) {
            tag.setText(paused)
        } else if (mixed) {
            tag.text =
                listOf(
                        getString(SHAPES[QsMotionShape.MIXABLE.indexOf(shape)]),
                        getString(ORDERS[order.ordinal]),
                        getString(FEELS[feel.ordinal]),
                    )
                    .joinToString(" · ")
        } else {
            tag.setText(TAGS[preset.coerceAtLeast(0)])
        }
        val on = ColorUtils.setAlphaComponent(ui.glow, 0x52)
        for (card in cards) {
            val picked = card.spec.id == spec.id
            card.view.background =
                if (picked) ui.shape(on, ui.accent, 20f, 2f) else ui.shape(surface, 0, 20f, 0f)
            if (replay) {
                card.panel.show(
                    card.spec,
                    QsMotionPages.SLIDE,
                    QsMotionTouch.STOCK,
                    bounce / 100f,
                    speed / 100f,
                    pull,
                )
            }
        }
        mixCard.background =
            if (mixed) ui.shape(on, ui.accent, 20f, 2f) else ui.shape(surface, 0, 20f, 0f)
        filling = true
        check(shapes, shape.takeIf { it in QsMotionShape.MIXABLE })
        check(orders, order)
        check(feels, feel)
        filling = false
        if (replay) stage.show(spec, pages, touch, bounce / 100f, speed / 100f, pull)
        val pending = state() != applied
        apply.isEnabled = pending
        apply.setText(if (pending) R.string.charging_apply else R.string.charging_applied)
    }

    private fun paused(): Int =
        when {
            getSystemService(PowerManager::class.java).isPowerSaveMode ->
                R.string.qs_motion_paused_saver
            !ValueAnimator.areAnimatorsEnabled() -> R.string.qs_motion_paused_animations
            RemixMotion.reduceMotion(this) -> R.string.qs_motion_paused_reduced
            else -> 0
        }

    override fun onResume() {
        super.onResume()
        update(false)
    }

    private fun state() =
        State(
            spec.id,
            "${shape.id},${order.id},${feel.id}",
            pages.id,
            touch.id,
            QsMotionSettings.tune(bounce, speed),
            pull,
        )

    private fun read() {
        val motion = get(this, QsMotionSettings.MOTION)
        val mix = get(this, QsMotionSettings.MIX)
        val tune = get(this, QsMotionSettings.TUNE)
        spec = QsMotionSpec.of(motion, mix)
        pages = QsMotionPages.of(get(this, QsMotionSettings.PAGES))
        touch = QsMotionTouch.of(get(this, QsMotionSettings.TOUCH))
        bounce = QsMotionSettings.bounce(tune)
        speed = QsMotionSettings.speed(tune)
        pull = get(this, QsMotionSettings.PULL) != "0"
        val parts = mix?.split(',') ?: emptyList()
        shape =
            QsMotionShape.of(parts.getOrNull(0))?.takeIf { it in QsMotionShape.MIXABLE } ?: shape
        order = QsMotionOrder.of(parts.getOrNull(1)) ?: order
        feel = QsMotionFeel.of(parts.getOrNull(2)) ?: feel
        if (spec.id != QsMotionSpec.MIX && !spec.stock && spec.shape in QsMotionShape.MIXABLE) {
            shape = spec.shape
            order = spec.order
            feel = spec.feel
        }
        applied = state()
    }

    private fun write() {
        val state = state()
        put(QsMotionSettings.MOTION, state.motion)
        put(QsMotionSettings.MIX, state.mix)
        put(QsMotionSettings.PAGES, state.pages)
        put(QsMotionSettings.TOUCH, state.touch)
        put(QsMotionSettings.TUNE, state.tune)
        put(QsMotionSettings.PULL, if (state.pull) "1" else "0")
        applied = state
    }

    private fun put(key: String, value: String) {
        Settings.System.putStringForUser(contentResolver, key, value, UserHandle.USER_CURRENT)
    }

    companion object {
        private val NAMES =
            intArrayOf(
                R.string.qs_motion_stock,
                R.string.qs_motion_wobbly,
                R.string.qs_motion_fling,
                R.string.qs_motion_elastic,
                R.string.qs_motion_cascade,
                R.string.qs_motion_eq,
                R.string.qs_motion_deal,
                R.string.qs_motion_flap,
                R.string.qs_motion_pulse,
                R.string.qs_motion_origin,
            )
        private val TAGS =
            intArrayOf(
                R.string.qs_motion_stock_tag,
                R.string.qs_motion_wobbly_tag,
                R.string.qs_motion_fling_tag,
                R.string.qs_motion_elastic_tag,
                R.string.qs_motion_cascade_tag,
                R.string.qs_motion_eq_tag,
                R.string.qs_motion_deal_tag,
                R.string.qs_motion_flap_tag,
                R.string.qs_motion_pulse_tag,
                R.string.qs_motion_origin_tag,
            )
        private val PAGES =
            intArrayOf(
                R.string.qs_motion_pages_slide,
                R.string.qs_motion_pages_depth,
                R.string.qs_motion_pages_cube,
                R.string.qs_motion_pages_stack,
                R.string.qs_motion_pages_tilt,
                R.string.qs_motion_pages_jelly,
            )
        private val TOUCH =
            intArrayOf(
                R.string.qs_motion_touch_stock,
                R.string.qs_motion_touch_sink,
                R.string.qs_motion_touch_jelly,
                R.string.qs_motion_touch_pop,
            )
        private val SHAPES =
            intArrayOf(
                R.string.qs_motion_shape_fade,
                R.string.qs_motion_shape_slide,
                R.string.qs_motion_shape_drop,
                R.string.qs_motion_shape_zoom,
                R.string.qs_motion_shape_unfold,
                R.string.qs_motion_shape_rise,
                R.string.qs_motion_shape_flip,
                R.string.qs_motion_shape_deal,
            )
        private val ORDERS =
            intArrayOf(
                R.string.qs_motion_order_together,
                R.string.qs_motion_order_rows,
                R.string.qs_motion_order_cols,
                R.string.qs_motion_order_diag,
                R.string.qs_motion_order_deal,
                R.string.qs_motion_order_finger,
                R.string.qs_motion_order_bars,
            )
        private val FEELS =
            intArrayOf(
                R.string.qs_motion_feel_smooth,
                R.string.qs_motion_feel_springy,
                R.string.qs_motion_feel_trail,
                R.string.qs_motion_feel_wobbly,
                R.string.qs_motion_feel_whip,
                R.string.qs_motion_feel_bars,
            )

        private fun get(context: Context, key: String): String? =
            Settings.System.getStringForUser(context.contentResolver, key, UserHandle.USER_CURRENT)

        @JvmStatic
        fun currentName(context: Context): String {
            val spec =
                QsMotionSpec.of(
                    get(context, QsMotionSettings.MOTION),
                    get(context, QsMotionSettings.MIX),
                )
            val preset = QsMotionSpec.PRESETS.indexOfFirst { it.id == spec.id }
            val motion =
                context.getString(if (preset >= 0) NAMES[preset] else R.string.qs_motion_mix)
            val pages = QsMotionPages.of(get(context, QsMotionSettings.PAGES))
            if (pages == QsMotionPages.SLIDE) return motion
            return context.getString(
                R.string.qs_motion_summary_two,
                motion,
                context.getString(PAGES[pages.ordinal]),
            )
        }
    }
}
