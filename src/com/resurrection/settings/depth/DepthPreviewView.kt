/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.android.internal.util.rr.DepthCutter
import com.android.internal.util.rr.DepthWallpaper

class DepthPreviewView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val subjectPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clockPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
    private val dest = RectF()
    private var wallpaper: Bitmap? = null
    private var subject: DepthCutter.Result? = null
    private var enabled = false

    fun recut(on: Boolean): Boolean {
        enabled = on
        wallpaper = DepthWallpaper.lockBitmap(context)
        val src = wallpaper
        subject = if (on && src != null) DepthCutter.cut(src) else null
        return subject != null
    }

    fun hasSubject(): Boolean = subject != null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, Math.round(w * 800f / 360f))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val wall = wallpaper
        if (wall != null && !wall.isRecycled) {
            dest.set(0f, 0f, w, h)
            canvas.drawBitmap(wall, null, dest, wallPaint)
        } else {
            canvas.drawColor(0xFF200E13.toInt())
        }
        clockPaint.textSize = h * 0.11f
        canvas.drawText("10:08", w * 0.08f, h * 0.20f, clockPaint)
        val cut = subject
        if (enabled && cut != null && !cut.bitmap.isRecycled) {
            dest.set(cut.x * w, cut.y * h, (cut.x + cut.w) * w, (cut.y + cut.h) * h)
            canvas.drawBitmap(cut.bitmap, null, dest, subjectPaint)
        }
    }
}
