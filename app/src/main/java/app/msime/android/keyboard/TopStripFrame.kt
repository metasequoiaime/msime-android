/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import app.msime.android.R
import kotlin.math.max

private const val STRIP_FOOT_DP = 8f
private const val ICON_HALF_REACH_DP = 20f
private const val CONTINUOUS_TYPING_MS = 250L

class TopStripFrame @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {
    var below: KeyboardView? = null
    private var passing = false
    private var touchedDown: Contact? = null
    private var swallowing = false

    private val toolbar: View? get() = findViewById(R.id.toolbar)
    private val covers: List<View> get() = listOfNotNull(findViewById(R.id.clip_offer), findViewById(R.id.next_words))

    val composing: Boolean get() = toolbar?.visibility == GONE

    fun coveredByAnother(row: View): Boolean = covers.any { it !== row && it.visibility == VISIBLE }

    fun cover(row: View, shown: Boolean) {
        if (shown) covers.forEach { it.visibility = GONE }
        row.visibility = if (shown) VISIBLE else GONE
        val toolbar = toolbar?.takeUnless { it.visibility == GONE } ?: return
        toolbar.visibility = if (covers.any { it.visibility == VISIBLE }) INVISIBLE else VISIBLE
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val target = below ?: return super.dispatchTouchEvent(event)
        val starting = event.actionMasked == MotionEvent.ACTION_DOWN
        if (starting) passing = shownInLayout(target) && event.y >= height - foot(target)
        if (passing) return passOn(event, target)
        if (starting) {
            touchedDown = contactAt(event, 0)
            swallowing = strayBeside(target)
        }
        if (swallowing) return true
        if (event.actionMasked == MotionEvent.ACTION_UP && strayBeside(target)) {
            event.action = MotionEvent.ACTION_CANCEL
        }
        val handled = super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> target.fingerRestingAbove = handled
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> target.fingerRestingAbove = false
        }
        return handled
    }

    private fun strayBeside(target: KeyboardView): Boolean = touchedDown?.let(target::strayAbove) == true

    private fun foot(target: KeyboardView): Float {
        val density = resources.displayMetrics.density
        val candidates = findViewById<View>(R.id.candidate_view)?.visibility == VISIBLE
        if (candidates) return target.reachAbove(CONTINUOUS_TYPING_MS)
        val spare = height / density / 2 - ICON_HALF_REACH_DP
        return max(target.reachAbove(), spare.coerceIn(0f, STRIP_FOOT_DP) * density)
    }

    private fun shownInLayout(target: View): Boolean =
        generateSequence(target) { it.parent as? View }.all { it.visibility == VISIBLE }

    private fun passOn(event: MotionEvent, target: View): Boolean {
        val here = IntArray(2).also(::getLocationOnScreen)
        val there = IntArray(2).also(target::getLocationOnScreen)
        val passed = MotionEvent.obtain(event)
        passed.offsetLocation((here[0] - there[0]).toFloat(), (here[1] - there[1]).toFloat())
        target.dispatchTouchEvent(passed)
        passed.recycle()
        return true
    }
}
