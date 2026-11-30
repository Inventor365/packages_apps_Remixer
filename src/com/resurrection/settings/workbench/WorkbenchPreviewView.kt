/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.workbench

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.android.internal.dynamicanimation.animation.FloatValueHolder
import com.android.internal.dynamicanimation.animation.SpringAnimation
import com.android.internal.dynamicanimation.animation.SpringForce
import com.android.internal.rr.RemixMotion
import com.android.systemui.rr.workbench.WorkbenchInsets
import com.android.systemui.rr.workbench.WorkbenchLayout
import com.android.systemui.rr.workbench.WorkbenchMotion
import com.android.systemui.rr.workbench.WorkbenchSide
import com.android.systemui.rr.workbench.WorkbenchWindow
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class WorkbenchPreviewView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private data class Pose(
        val kind: WorkbenchWindow.Kind,
        val slot: Int,
        val quad: FloatArray,
        val content: FloatArray,
        val flat: FloatArray,
        val radius: Float,
    )

    private inner class MotionProgress {
        val holder = FloatValueHolder(1f)
        private val animation =
            SpringAnimation(holder)
                .setMinimumVisibleChange(.001f)
                .apply {
                    addUpdateListener { _, _, _ -> invalidate() }
                }
        private var pending: Runnable? = null

        fun start(delay: Long) {
            animation.cancel()
            pending?.let { removeCallbacks(it) }
            holder.value = 0f
            val force = SpringForce(1f)
            force.dampingRatio = WorkbenchMotion.RELAYOUT.dampingRatio
            force.stiffness = WorkbenchMotion.RELAYOUT.stiffness
            animation.setSpring(force)
            animation.setStartValue(0f)
            animation.setStartVelocity(0f)
            if (delay == 0L) {
                animation.animateToFinalPosition(1f)
            } else {
                val run = Runnable {
                    pending = null
                    animation.animateToFinalPosition(1f)
                }
                pending = run
                postDelayed(run, delay)
            }
        }

        fun snap() {
            animation.cancel()
            pending?.let { removeCallbacks(it) }
            pending = null
            holder.value = 1f
        }
    }

    private val progress = Array(APPS + 1) { MotionProgress() }
    private val path = Path()
    private val matrix = Matrix()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val source = FloatArray(8)
    private val shown = FloatArray(8)
    private val mapped = FloatArray(8)
    private var from = emptyList<Pose>()
    private var target = emptyList<Pose>()
    private var side = WorkbenchSide.LEFT
    private var windows = WINDOWS_TILTED
    private var accent = Color.WHITE

    fun setAccent(color: Int) {
        accent = color
        invalidate()
    }

    fun setState(
        side: WorkbenchSide,
        windows: Int,
        featureEnabled: Boolean,
        animate: Boolean,
    ) {
        val nextWindows = windows.coerceIn(WINDOWS_FLAT, WINDOWS_TILTED)
        val sideChanged = this.side != side
        val changed = from.isEmpty() || sideChanged || this.windows != nextWindows
        val motionAllowed =
            ValueAnimator.areAnimatorsEnabled() && !RemixMotion.reduceMotion(context)
        this.side = side
        this.windows = nextWindows
        alpha = if (featureEnabled) 1f else OFF_ALPHA
        if (!changed) {
            if (!featureEnabled || !motionAllowed) {
                progress.forEach { it.snap() }
                from = target
            }
            invalidate()
            return
        }
        val next = poses(side, nextWindows)
        val moving =
            animate &&
                featureEnabled &&
                from.isNotEmpty() &&
                isShown &&
                motionAllowed
        if (!moving) {
            progress.forEach { it.snap() }
            from = next
            target = next
            invalidate()
            return
        }
        from = capture()
        target = next
        progress.forEachIndexed { index, motion ->
            motion.start(if (sideChanged) WorkbenchMotion.STAGGER[index] else 0L)
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = max(1, MeasureSpec.getSize(widthMeasureSpec))
        val height = (width * WORLD_HEIGHT / WORLD_WIDTH).roundToInt().coerceAtLeast(1)
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        edge.strokeWidth = (w / WORLD_WIDTH).coerceAtLeast(.1f)
        super.onSizeChanged(w, h, oldw, oldh)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (target.isEmpty() || width <= 0 || height <= 0) return
        val scale = min(width / WORLD_WIDTH, height / WORLD_HEIGHT)
        canvas.save()
        canvas.translate((width - WORLD_WIDTH * scale) / 2f, (height - WORLD_HEIGHT * scale) / 2f)
        canvas.scale(scale, scale)
        drawBackdrop(canvas)
        for (i in 1 until target.size) draw(canvas, i)
        draw(canvas, 0)
        drawControl(canvas)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        progress.forEach { it.snap() }
        from = target
        super.onDetachedFromWindow()
    }

    private fun capture(): List<Pose> {
        if (target.isEmpty()) return target
        return target.indices.map { i ->
            val amount = progress[i].holder.value.coerceIn(0f, 1f)
            val a = from[i]
            val b = target[i]
            Pose(
                b.kind,
                b.slot,
                FloatArray(8) { mix(a.quad[it], b.quad[it], amount) },
                FloatArray(8) { mix(a.content[it], b.content[it], amount) },
                FloatArray(8) { mix(a.flat[it], b.flat[it], amount) },
                mix(a.radius, b.radius, amount),
            )
        }
    }

    private fun poses(side: WorkbenchSide, style: Int): List<Pose> =
        WorkbenchLayout.of(
                WORLD_WIDTH,
                WORLD_HEIGHT,
                WorkbenchInsets.NONE,
                APPS,
                side,
            )
            .windows
            .map { window ->
                val quad = shape(window, side, style)
                val flat = corners(window.flat)
                Pose(
                    window.kind,
                    window.slot,
                    quad,
                    if (style == WINDOWS_CLIPPED) flat else quad,
                    flat,
                    min(window.radiusX, window.radiusY),
                )
            }

    private fun shape(
        window: WorkbenchWindow,
        side: WorkbenchSide,
        style: Int,
    ): FloatArray {
        if (window.kind == WorkbenchWindow.Kind.MAIN || style == WINDOWS_TILTED) {
            val quad = window.quad
            return floatArrayOf(
                quad.leftTop.x,
                quad.leftTop.y,
                quad.rightTop.x,
                quad.rightTop.y,
                quad.rightBottom.x,
                quad.rightBottom.y,
                quad.leftBottom.x,
                quad.leftBottom.y,
            )
        }
        val flat = window.flat
        var right = flat.right
        var bottom = flat.bottom
        if (style == WINDOWS_CLIPPED) {
            val layout = WorkbenchLayout.of(
                WORLD_WIDTH,
                WORLD_HEIGHT,
                WorkbenchInsets.NONE,
                APPS,
                side,
            )
            val main = layout.main.flat
            if (side == WorkbenchSide.LEFT) {
                if (main.top < flat.bottom && main.bottom > flat.top &&
                    main.left < flat.right && main.left > flat.left
                ) {
                    right = main.left
                }
            } else if (main.left < flat.right && main.right > flat.left &&
                main.top < flat.bottom && main.top > flat.top
            ) {
                bottom = main.top
            }
        }
        return floatArrayOf(flat.left, flat.top, right, flat.top, right, bottom, flat.left, bottom)
    }

    private fun corners(rect: com.android.systemui.rr.workbench.WorkbenchRect): FloatArray =
        floatArrayOf(
            rect.left,
            rect.top,
            rect.right,
            rect.top,
            rect.right,
            rect.bottom,
            rect.left,
            rect.bottom,
        )

    private fun draw(canvas: Canvas, index: Int) {
        val a = from[index]
        val b = target[index]
        val amount = progress[index].holder.value.coerceIn(0f, 1f)
        for (i in shown.indices) shown[i] = mix(a.quad[i], b.quad[i], amount)
        val radius = mix(a.radius, b.radius, amount)
        rounded(shown, radius)
        when (b.kind) {
            WorkbenchWindow.Kind.MAIN -> drawMain(canvas)
            WorkbenchWindow.Kind.ADD -> drawAdd(canvas, shown)
            WorkbenchWindow.Kind.SMALL -> drawSmall(canvas, index, a, b, amount)
        }
    }

    private fun drawMain(canvas: Canvas) {
        fill.shader = null
        fill.color = 0xFF182126.toInt()
        canvas.drawPath(path, fill)
        edge.color = 0x40FFFFFF
        canvas.drawPath(path, edge)
        canvas.save()
        canvas.clipPath(path)
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (i in shown.indices step 2) {
            left = min(left, shown[i])
            top = min(top, shown[i + 1])
            right = max(right, shown[i])
            bottom = max(bottom, shown[i + 1])
        }
        fill.color = accent
        canvas.drawRect(left, top, right, top + (bottom - top) * .2f, fill)
        fill.color = 0x2EFFFFFF
        canvas.drawCircle(left + (right - left) * .12f, top + (bottom - top) * .09f,
            (right - left) * .035f, fill)
        for (i in 1..4) {
            val y = top + (bottom - top) * (.3f + i * .1f)
            canvas.drawRoundRect(
                left + (right - left) * .1f,
                y,
                left + (right - left) * (.88f - (i % 2) * .17f),
                y + (bottom - top) * .025f,
                (bottom - top) * .0125f,
                (bottom - top) * .0125f,
                fill,
            )
        }
        canvas.restore()
    }

    private fun drawSmall(canvas: Canvas, index: Int, a: Pose, b: Pose, progress: Float) {
        fill.shader = null
        fill.color = when (index % 3) {
            0 -> 0xFF513C45.toInt()
            1 -> 0xFF374B56.toInt()
            else -> 0xFF4A4937.toInt()
        }
        canvas.drawPath(path, fill)
        for (i in source.indices) source[i] = mix(a.flat[i], b.flat[i], progress)
        for (i in mapped.indices) mapped[i] = mix(a.content[i], b.content[i], progress)
        if (matrix.setPolyToPoly(source, 0, mapped, 0, 4)) {
            canvas.save()
            canvas.clipPath(path)
            canvas.concat(matrix)
            val left = min(min(source[0], source[6]), min(source[2], source[4]))
            val top = min(min(source[1], source[3]), min(source[5], source[7]))
            val right = max(max(source[0], source[6]), max(source[2], source[4]))
            val bottom = max(max(source[1], source[3]), max(source[5], source[7]))
            fill.color = 0x2EFFFFFF
            canvas.drawRoundRect(left + (right - left) * .1f, top + (bottom - top) * .12f,
                right - (right - left) * .12f, top + (bottom - top) * .22f, 8f, 8f, fill)
            canvas.drawRoundRect(left + (right - left) * .1f, top + (bottom - top) * .31f,
                right - (right - left) * .12f, bottom - (bottom - top) * .1f, 10f, 10f, fill)
            canvas.restore()
        }
        edge.color = 0x55FFFFFF
        canvas.drawPath(path, edge)
        drawBadge(canvas, b.slot)
    }

    private fun drawAdd(canvas: Canvas, quad: FloatArray) {
        fill.color = 0x40FFFFFF
        canvas.drawPath(path, fill)
        edge.color = 0x66FFFFFF
        canvas.drawPath(path, edge)
        val x = quad.averageEven()
        val y = quad.averageOdd()
        ink.color = 0xD6FFFFFF.toInt()
        ink.strokeWidth = 5f
        ink.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x - 12f, y, x + 12f, y, ink)
        canvas.drawLine(x, y - 12f, x, y + 12f, ink)
    }

    private fun drawBadge(canvas: Canvas, slot: Int) {
        val left = max(shown[0], shown[6]) + 8f
        val bottom = min(shown[5], shown[7]) - 8f
        fill.color = accent
        canvas.drawCircle(left + 11f, bottom - 11f, 11f, fill)
        ink.color = 0xFF26080D.toInt()
        ink.strokeWidth = 2.5f
        ink.strokeCap = Paint.Cap.ROUND
        val cx = left + 11f
        val cy = bottom - 11f
        if (slot % 2 == 0) {
            canvas.drawLine(cx - 4f, cy, cx + 4f, cy, ink)
            canvas.drawLine(cx, cy - 4f, cx, cy + 4f, ink)
        } else {
            canvas.drawCircle(cx, cy, 4.5f, ink)
        }
    }

    private fun drawControl(canvas: Canvas) {
        val x = 30f
        val y = WORLD_HEIGHT - 34f
        fill.color = 0x40FFFFFF
        canvas.drawCircle(x, y, 20f, fill)
        edge.color = 0x66FFFFFF
        canvas.drawCircle(x, y, 20f, edge)
        ink.color = Color.WHITE
        if (side == WorkbenchSide.LEFT) {
            for (i in -1..1) canvas.drawRoundRect(
                x + i * 8f - 2.5f,
                y - 10f,
                x + i * 8f + 2.5f,
                y + 10f,
                2f,
                2f,
                ink,
            )
        } else {
            for (i in -1..1) canvas.drawRoundRect(
                x - 10f,
                y + i * 8f - 2.5f,
                x + 10f,
                y + i * 8f + 2.5f,
                2f,
                2f,
                ink,
            )
        }
    }

    private fun drawBackdrop(canvas: Canvas) {
        fill.shader = null
        fill.color = 0xFF191113.toInt()
        canvas.drawRoundRect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, 28f, 28f, fill)
        glow.color = Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawCircle(WORLD_WIDTH * .86f, WORLD_HEIGHT * 1.03f,
            WORLD_WIDTH * .62f, glow)
    }

    private fun rounded(quad: FloatArray, radius: Float) {
        path.rewind()
        for (i in 0 until 4) {
            val before = (i + 3) % 4 * 2
            val here = i * 2
            val after = (i + 1) % 4 * 2
            val toBefore = hypot(quad[before] - quad[here], quad[before + 1] - quad[here + 1])
            val toAfter = hypot(quad[after] - quad[here], quad[after + 1] - quad[here + 1])
            val rb = if (toBefore > 0f) min(radius, toBefore / 2f) / toBefore else 0f
            val ra = if (toAfter > 0f) min(radius, toAfter / 2f) / toAfter else 0f
            val sx = quad[here] + (quad[before] - quad[here]) * rb
            val sy = quad[here + 1] + (quad[before + 1] - quad[here + 1]) * rb
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            path.quadTo(
                quad[here],
                quad[here + 1],
                quad[here] + (quad[after] - quad[here]) * ra,
                quad[here + 1] + (quad[after + 1] - quad[here + 1]) * ra,
            )
        }
        path.close()
    }

    private fun FloatArray.averageEven(): Float =
        (this[0] + this[2] + this[4] + this[6]) / 4f

    private fun FloatArray.averageOdd(): Float =
        (this[1] + this[3] + this[5] + this[7]) / 4f

    private fun mix(from: Float, to: Float, progress: Float): Float =
        from + (to - from) * progress

    companion object {
        const val WINDOWS_FLAT = 0
        const val WINDOWS_CLIPPED = 1
        const val WINDOWS_TILTED = 2

        private const val WORLD_WIDTH = 360f
        private const val WORLD_HEIGHT = 800f
        private const val APPS = 4
        private const val OFF_ALPHA = .42f
    }
}
