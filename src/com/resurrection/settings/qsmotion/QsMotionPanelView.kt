/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.qsmotion

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.android.systemui.rr.qsmotion.QsMotionDemo
import com.android.systemui.rr.qsmotion.QsMotionEngine
import com.android.systemui.rr.qsmotion.QsMotionPages
import com.android.systemui.rr.qsmotion.QsMotionSpec
import com.android.systemui.rr.qsmotion.QsMotionTile
import com.android.systemui.rr.qsmotion.QsMotionTouch
import kotlin.math.abs

/** A small Quick Settings panel that plays a motion on the real engine: open, expand, close. */
class QsMotionPanelView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var twoPages = false
        set(value) {
            field = value
            layoutEngine()
        }

    var onColor = Color.WHITE
    var offColor = 0xFF3D3134.toInt()

    private val engine = QsMotionEngine()
    private val demo = QsMotionDemo()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val camera = Camera()
    private val matrix = Matrix()
    private var pages = QsMotionPages.SLIDE
    private var touch = QsMotionTouch.STOCK
    private var unit = 1f
    private var last = 0L
    private var pagePosition = 0f
    private var shown = 0

    fun show(
        spec: QsMotionSpec,
        pages: QsMotionPages,
        touch: QsMotionTouch,
        bounce: Float,
        speed: Float,
        pull: Boolean,
    ) {
        this.pages = pages
        this.touch = touch
        engine.pages = pages
        engine.touch = touch
        engine.setSpec(spec, bounce, speed)
        engine.setPull(pull)
        engine.setFinger(FINGER)
        demo.restart()
        engine.reset(0f)
        pagePosition = 0f
        last = 0L
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, Math.round(width * HEIGHT / WIDTH))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        unit = w / WIDTH
        layoutEngine()
    }

    private fun layoutEngine() {
        shown = if (twoPages) GRID.size else FIRST_PAGE
        val tiles = ArrayList<QsMotionTile>(shown)
        for (i in 0 until shown) {
            val g = GRID[i]
            tiles.add(QsMotionTile(i, g[4], g[0], g[1], g[2], g[3]))
        }
        engine.setLayout(tiles, COLUMNS, (0 until QQS).toSet(), true)
        engine.setMetrics(
            WIDTH * unit,
            (CELL + GAP) * unit,
            (TILE + GAP) * unit,
            GAP * unit,
            GAP * unit,
            unit,
            -TOP * unit,
            SLIDER * unit,
        )
        engine.reset(engine.x)
    }

    override fun onDraw(canvas: Canvas) {
        val moving = ValueAnimator.areAnimatorsEnabled() && isShown
        val now = drawingTime
        val dt = if (last == 0L) 0f else (now - last).coerceIn(0L, 50L) / 1000f
        last = now
        if (moving) {
            val before = demo.clock
            demo.advance(dt)
            script(before, demo.clock)
        } else {
            demo.rest()
            pagePosition = 0f
            engine.reset(2f)
        }
        val pulling = moving && demo.pulling && engine.spec.stretch
        engine.step(
            if (moving) dt else 0f,
            demo.open,
            demo.expand,
            pulling,
            pagePosition,
            if (moving) demo.over else 0f,
        )

        val sheet = canvas.save()
        canvas.scale(1f, engine.sheetScaleY, 0f, 0f)
        val slider = engine.sliderIndex
        if (slider >= 0) {
            paint.color = onColor
            tile(canvas, slider, 0f, 0f, WIDTH * unit, SLIDER * unit, SLIDER / 2f * unit, 1f)
        }
        for (page in 0..(if (twoPages) 1 else 0)) {
            val o = page - pagePosition
            if (abs(o) >= 1f) continue
            val save = canvas.save()
            val fade = page(canvas, o)
            for (i in 0 until shown) {
                val g = GRID[i]
                if (g[4] != page) continue
                paint.color = if (ON[i]) onColor else offColor
                tile(
                    canvas,
                    i,
                    g[0] * (CELL + GAP) * unit,
                    (TOP + g[1] * (TILE + GAP)) * unit,
                    (g[2] * (CELL + GAP) - GAP) * unit,
                    (g[3] * (TILE + GAP) - GAP) * unit,
                    RADIUS * unit,
                    fade,
                )
            }
            canvas.restoreToCount(save)
        }
        canvas.restoreToCount(sheet)
        if (moving) postInvalidateOnAnimation()
    }

    private fun tile(
        canvas: Canvas,
        i: Int,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        radius: Float,
        fade: Float,
    ) {
        val alpha = engine.alpha[i] * fade
        if (alpha <= .004f) return
        val px = width * engine.pivotX(i)
        val py = height * engine.pivotY(i)
        val save = canvas.save()
        canvas.translate(left + engine.tx[i], top + engine.ty[i])
        if (engine.rx[i] != 0f) {
            camera.save()
            camera.setLocation(0f, 0f, -CAMERA * unit / 72f)
            camera.rotateX(engine.rx[i])
            camera.getMatrix(matrix)
            camera.restore()
            matrix.preTranslate(-px, -py)
            matrix.postTranslate(px, py)
            canvas.concat(matrix)
        }
        canvas.rotate(engine.rz[i], px, py)
        canvas.scale(engine.sx[i], engine.sy[i], px, py)
        val color = paint.color
        paint.alpha = Math.round(Color.alpha(color) * alpha.coerceIn(0f, 1f))
        canvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint)
        val glow = engine.glow[i]
        if (glow > 0f) {
            paint.color = Color.WHITE
            paint.alpha = Math.round(255 * (glow * .3f).coerceIn(0f, 1f) * alpha.coerceIn(0f, 1f))
            canvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint)
        }
        paint.color = color
        canvas.restoreToCount(save)
    }

    private fun page(canvas: Canvas, o: Float): Float {
        val width = WIDTH * unit
        val pitch = width + PAGE_GAP * unit
        val centerY = (TOP + ROWS * (TILE + GAP) / 2f) * unit
        var x = o * pitch
        var scale = 1f
        var turn = 0f
        var pivot = width / 2f
        var fade = 1f
        when (pages) {
            QsMotionPages.DEPTH ->
                if (o > 0f) {
                    x = 0f
                    scale = 1f - .16f * o
                    fade = 1f - o
                }
            QsMotionPages.CUBE -> {
                turn = 78f * o
                pivot = if (o < 0f) width else 0f
            }
            QsMotionPages.STACK ->
                if (o < 0f) {
                    x = 0f
                    scale = 1f + .14f * o
                    fade = (1f + o * 1.1f).coerceIn(0f, 1f)
                }
            QsMotionPages.TILT -> {
                x = o * pitch * .9f
                turn = 30f * o
                scale = 1f - abs(o) * .1f
                // As on the phone: a page beside the open one fades over the last of its turn,
                // as tilted in it reaches past the pager's edge.
                fade = ((1f - abs(o)) / TILT_FADE).coerceAtMost(1f)
            }
            else -> {}
        }
        canvas.translate(x, 0f)
        if (turn != 0f) {
            camera.save()
            camera.setLocation(0f, 0f, -PAGE_CAMERA * unit / 72f)
            camera.rotateY(turn)
            camera.getMatrix(matrix)
            camera.restore()
            matrix.preTranslate(-pivot, -centerY)
            matrix.postTranslate(pivot, centerY)
            canvas.concat(matrix)
        }
        if (scale != 1f) canvas.scale(scale, scale, pivot, centerY)
        return fade
    }

    private fun script(before: Float, now: Float) {
        if (now < before) {
            pagePosition = 0f
            return
        }
        if (touch != QsMotionTouch.STOCK) {
            for (n in PRESS_AT.indices) {
                if (before < PRESS_AT[n] && now >= PRESS_AT[n]) {
                    engine.press(PRESS_TILE[n], n % 2 == 0)
                }
            }
        }
        pagePosition =
            if (!twoPages || pages == QsMotionPages.SLIDE) {
                0f
            } else {
                when {
                    now < FLIP -> 0f
                    now < FLIP + FLIP_TIME -> ease((now - FLIP) / FLIP_TIME)
                    now < FLIP_BACK -> 1f
                    now < FLIP_BACK + FLIP_TIME -> 1f - ease((now - FLIP_BACK) / FLIP_TIME)
                    else -> 0f
                }
            }
    }

    private fun ease(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    private companion object {
        const val WIDTH = 358f
        const val HEIGHT = 338f
        const val GAP = 8f
        const val CELL = 83.5f
        const val TILE = 68f
        const val SLIDER = 30f
        const val TOP = 42f
        const val RADIUS = 20f
        const val PAGE_GAP = 16f
        const val CAMERA = 700f
        const val PAGE_CAMERA = 900f
        /** How much of a Tilt turn the page beside the open one takes to fade in or out. */
        private const val TILT_FADE = .15f
        const val FINGER = .72f
        const val COLUMNS = 4
        const val ROWS = 4
        const val QQS = 6
        const val FIRST_PAGE = 10
        const val FLIP = 2.55f
        const val FLIP_BACK = 3.05f
        const val FLIP_TIME = .3f
        val PRESS_AT = floatArrayOf(2f, 2.14f, 2.22f, 2.36f)
        val PRESS_TILE = intArrayOf(2, 2, 6, 6)
        val GRID =
            arrayOf(
                intArrayOf(0, 0, 2, 1, 0),
                intArrayOf(2, 0, 2, 1, 0),
                intArrayOf(0, 1, 1, 1, 0),
                intArrayOf(1, 1, 1, 1, 0),
                intArrayOf(2, 1, 1, 1, 0),
                intArrayOf(3, 1, 1, 1, 0),
                intArrayOf(0, 2, 2, 2, 0),
                intArrayOf(2, 2, 1, 1, 0),
                intArrayOf(3, 2, 1, 1, 0),
                intArrayOf(2, 3, 2, 1, 0),
                intArrayOf(0, 0, 1, 1, 1),
                intArrayOf(1, 0, 1, 1, 1),
                intArrayOf(2, 0, 1, 1, 1),
                intArrayOf(3, 0, 1, 1, 1),
                intArrayOf(0, 1, 2, 1, 1),
                intArrayOf(2, 1, 1, 1, 1),
                intArrayOf(3, 1, 1, 1, 1),
                intArrayOf(0, 2, 1, 1, 1),
                intArrayOf(1, 2, 1, 1, 1),
                intArrayOf(2, 2, 2, 1, 1),
                intArrayOf(0, 3, 1, 1, 1),
                intArrayOf(1, 3, 1, 1, 1),
                intArrayOf(2, 3, 1, 1, 1),
                intArrayOf(3, 3, 1, 1, 1),
            )
        val ON =
            booleanArrayOf(
                true, true, true, false, false, false, true, true, false, false,
                false, false, false, false, true, true, false, false, false, false,
                false, true, false, false,
            )
    }
}
