// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** A row of four signal bars. The coordinates come from the vector icons of OS 4.100. */
internal class SignalBars(
    private val width: Float,
    private val radius: Float,
    private val bottom: Float,
    private val lefts: FloatArray,
    private val tops: FloatArray,
) {
    fun draw(canvas: Canvas, offsetX: Float = 0f, paint: (Int) -> Paint) {
        for (i in lefts.indices) {
            val left = offsetX + lefts[i]
            canvas.drawRoundRect(left, tops[i], left + width, bottom, radius, radius, paint(i))
        }
    }

    companion object {
        /** The two rows of the stacked signal icon, in a square of 20 units. */
        val STACKED_UPPER = SignalBars(
            2.48f, 0.75f, 12.319f,
            floatArrayOf(2.164f, 6.398f, 10.67f, 14.927f), floatArrayOf(9.916f, 8.475f, 6.176f, 3.876f),
        )
        val STACKED_LOWER = SignalBars(
            2.48f, 0.75f, 16.119f,
            floatArrayOf(2.161f, 6.361f, 10.561f, 14.919f), FloatArray(4) { 13.723f },
        )
    }
}

/** The signal icon for two SIM cards: bars for the upper one, dots for the lower one. */
internal class StackedSignalDrawable(private val upperLevel: Int, private val lowerLevel: Int) : Drawable() {
    private val active = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inactive = Paint(Paint.ANTI_ALIAS_FLAG)
    private var tint: ColorStateList? = null
    private var baseAlpha = 255

    override fun draw(canvas: Canvas) {
        val color = tint?.getColorForState(state, Color.WHITE) ?: Color.WHITE
        val alpha = Color.alpha(color) * baseAlpha / 255
        active.color = color
        active.alpha = alpha
        inactive.color = color
        inactive.alpha = alpha * 97 / 255

        val side = minOf(bounds.width(), bounds.height())
        canvas.save()
        canvas.translate(bounds.left + (bounds.width() - side) / 2f, bounds.top + (bounds.height() - side) / 2f)
        canvas.scale(side / 20f, side / 20f)
        SignalBars.STACKED_UPPER.draw(canvas) { if (it < upperLevel) active else inactive }
        SignalBars.STACKED_LOWER.draw(canvas) { if (it < lowerLevel) active else inactive }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        baseAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        active.colorFilter = filter
        inactive.colorFilter = filter
        invalidateSelf()
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun isStateful() = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        invalidateSelf()
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
