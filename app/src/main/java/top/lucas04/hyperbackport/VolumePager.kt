// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

internal const val COLUMNS_PER_PAGE = 4

internal fun pageCount(columns: Int) = (columns + COLUMNS_PER_PAGE - 1) / COLUMNS_PER_PAGE

/**
 * Shows the volume columns in pages. It clips the scrolling content itself, because the panel turns
 * clipping off for its animations.
 */
internal class VolumePager(context: Context) : FrameLayout(context) {
    /** The dots below the columns. */
    val indicator = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        visibility = GONE
        layoutDirection = LAYOUT_DIRECTION_LTR
    }
    private val scroller = Scroller(context)
    private var pages = 1

    init {
        addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clipBounds = Rect(0, 0, w, h)
    }

    /** Moves [columns] into the pages and shows the first one. */
    fun show(columns: List<View>, pageWidth: Int) {
        clear()
        pages = pageCount(columns.size).coerceAtLeast(1)
        scroller.setPages(columns.chunked(COLUMNS_PER_PAGE), pageWidth)
        indicator.removeAllViews()
        if (pages > 1) repeat(pages) { indicator.addView(createDot(it)) }
        show()
    }

    fun show() {
        animate().cancel()
        alpha = 1f
        visibility = VISIBLE
        indicator.visibility = if (pages > 1) VISIBLE else GONE
    }

    fun fadeOut(animated: Boolean) {
        // The animation of the panel still needs the height
        if (pages > 1) indicator.visibility = INVISIBLE
        animate().cancel()
        if (animated) animate().alpha(0f).setDuration(120L).start() else alpha = 0f
    }

    fun hide() {
        animate().cancel()
        visibility = GONE
        indicator.visibility = GONE
        clear()
    }

    private fun clear() = scroller.clear()

    private fun createDot(page: Int) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, 5f), dp(context, 5f)).apply {
            marginStart = if (page == 0) 0 else dp(context, 4f)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), circle(Color.WHITE))
            addState(IntArray(0), circle(0x4DFFFFFF))
        }
        isSelected = page == 0
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun onPageSelected(page: Int) {
        for (i in 0 until indicator.childCount) indicator.getChildAt(i).isSelected = i == page
    }

    /** A horizontal list that always stops at a page. */
    private inner class Scroller(context: Context) : HorizontalScrollView(context) {
        private val row = LinearLayout(context).apply { layoutDirection = LAYOUT_DIRECTION_LTR }
        private val gap = dp(context, 30f)
        private var stride = 1
        private var page = 0
        private var flung = false

        init {
            isHorizontalScrollBarEnabled = false
            layoutDirection = LAYOUT_DIRECTION_LTR
            addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }

        fun setPages(columns: List<List<View>>, width: Int) {
            stride = width + gap
            page = 0
            overScrollMode = if (columns.size > 1) OVER_SCROLL_IF_CONTENT_SCROLLS else OVER_SCROLL_NEVER
            columns.forEachIndexed { index, views ->
                val container = LinearLayout(context).apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    clipChildren = false
                    clipToPadding = false
                    layoutDirection = LAYOUT_DIRECTION_LTR
                }
                views.forEach {
                    (it.parent as? ViewGroup)?.removeView(it)
                    container.addView(it)
                }
                views.last().let { last ->
                    (last.layoutParams as? MarginLayoutParams)?.let {
                        it.marginEnd = 0
                        it.rightMargin = 0
                        last.layoutParams = it
                    }
                }
                val params = LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT)
                if (index < columns.lastIndex) params.rightMargin = gap
                row.addView(container, params)
            }
            scrollTo(0, 0)
        }

        fun clear() {
            for (i in 0 until row.childCount) (row.getChildAt(i) as ViewGroup).removeAllViews()
            row.removeAllViews()
        }

        private fun nearestPage() = (scrollX + stride / 2) / stride

        private fun select(target: Int) {
            page = target.coerceIn(0, pages - 1)
            onPageSelected(page)
            smoothScrollTo(page * stride, 0)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_DOWN) flung = false
            val handled = super.onTouchEvent(event)
            val ended = event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL
            if (ended && !flung) select(nearestPage())
            return handled
        }

        override fun fling(velocityX: Int) {
            flung = true
            select(
                when {
                    velocityX > MIN_FLING_VELOCITY -> page + 1
                    velocityX < -MIN_FLING_VELOCITY -> page - 1
                    else -> nearestPage()
                },
            )
        }
    }

    private companion object {
        const val MIN_FLING_VELOCITY = 350
    }
}
