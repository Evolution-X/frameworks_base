/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.SeekBar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A single vertical glass tube filled with sloshing liquid representing one volume stream. */
@SuppressLint("ViewConstructor")
internal class PlasmaTubeView(
    context: Context,
    private val onMove: () -> Unit,
    private val onLevel: (PlasmaLoudness, Int) -> Unit,
) : View(context) {
    private val speaker = PlasmaSpeakerIcon()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
    }
    private val glass = Path()
    private val liquid = Path()
    private val tube = RectF()
    private val level = PlasmaGlide.fraction(::moved)
    private val tilt = PlasmaGlide(::moved, 1f)
    private val swell = PlasmaGlide(::moved, 1f)
    private val settleRunnable = Runnable(::settle)

    var what: PlasmaLoudness? = null
        private set

    private var motion = PlasmaMotion.NATURAL
    private var pace = 1f
    private var fillColor = Color.WHITE
    private var grown = 1f
    private var seen = 1f
    private var lit = 1f
    private var dragging = false
    private var from = 0f
    private var startedAt = 0f
    private var asked = 0
    private var side = 1

    fun setLook(face: Typeface, color: Int, motion: PlasmaMotion, pace: Float) {
        paint.typeface = face
        this.fillColor = color
        this.motion = motion
        this.pace = pace
        invalidate()
    }

    fun set(next: PlasmaLoudness, glides: Boolean) {
        what = next
        contentDescription = next.name
        if (dragging) return
        removeCallbacks(settleRunnable)
        if (glides) {
            splash(next.part() - level.target)
            level.springTo(next.part(), FILL_MS * pace)
        } else {
            level.set(next.part())
        }
        invalidate()
    }

    fun setGrown(value: Float) {
        if (grown == value) return
        grown = value
        invalidate()
    }

    fun setSeen(value: Float) {
        if (seen == value) return
        seen = value
        invalidate()
    }

    fun setLit(value: Float) {
        if (lit == value) return
        lit = value
        invalidate()
    }

    fun isMoving(): Boolean = level.isMoving || tilt.isMoving || swell.isMoving

    fun take() {
        val current = what ?: return
        removeCallbacks(settleRunnable)
        dragging = true
        from = level.value
        asked = current.level
    }

    fun drag(down: Float) {
        if (!dragging) return
        val current = what ?: return
        val least = if (current.most <= 0) 0f else current.least.toFloat() / current.most
        val next = (from - down / max(1, height)).coerceIn(least, 1f)
        val before = level.value
        if (next == before) return
        if (next == least || next == 1f) {
            performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        }
        splash(next - before)
        level.set(next)
        val at = current.at(next)
        if (at == asked) return
        asked = at
        onLevel(current, at)
    }

    fun release() {
        if (!dragging) return
        dragging = false
        postDelayed(settleRunnable, ANSWER_MS)
    }

    private fun settle() {
        val current = what ?: return
        if (!dragging) level.springTo(current.part(), FILL_MS * pace)
    }

    private fun splash(change: Float) {
        if (abs(change) < 0.001f || !isShown) return
        val push = (PUSH * change).coerceIn(-HARDEST, HARDEST) * density()
        swell.kick(push, SWELL_MS * pace, motion.damping(LOOSE))
        side = -side
        tilt.kick(0.7f * side * abs(push), TILT_MS * pace, motion.damping(LOOSE))
    }

    private fun moved() {
        invalidate()
        onMove()
    }

    private fun percentWords(value: Float): String = "${(100f * value).roundToInt()}%"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val value = level.target
        info.className = SeekBar::class.java.name
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT,
            0f,
            100f,
            100f * value,
        )
        info.stateDescription = percentWords(value)
        info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
        if (value < 1f) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > 0f) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val current = what ?: return super.performAccessibilityAction(action, arguments)
        val raw = when {
            action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> level.target + A11Y_STEP
            action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> level.target - A11Y_STEP
            action == AccessibilityAction.ACTION_SET_PROGRESS.id && arguments != null ->
                arguments.getFloat(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,
                    Float.NaN,
                ) / 100f
            else -> Float.NaN
        }
        if (raw.isNaN()) return super.performAccessibilityAction(action, arguments)
        val next = raw.coerceIn(0f, 1f)
        val at = current.at(next)
        onLevel(current, at)
        stateDescription = percentWords(at.toFloat() / max(1, current.most))
        return true
    }

    override fun onDraw(canvas: Canvas) {
        var half = width / 2f + (height - width) / 2f * max(0f, grown)
        half = min(half, height / 2f)
        tube.set(0f, height / 2f - half, width.toFloat(), height / 2f + half)
        val ring = RING_DP * density()
        val round = width / 2f + ring
        paint.color = Color.BLACK
        canvas.drawRoundRect(
            tube.left - ring,
            tube.top - ring,
            tube.right + ring,
            tube.bottom + ring,
            round,
            round,
            paint,
        )
        glass.rewind()
        glass.addRoundRect(tube, width / 2f, width / 2f, Path.Direction.CW)
        pour()
        canvas.save()
        canvas.clipPath(glass)
        canvas.drawColor(mixColor(Color.BLACK, EMPTY_COLOR, lit))
        paint.color = mixColor(Color.BLACK, fillColor, lit)
        canvas.drawPath(liquid, paint)
        val labelAlpha = seen * lit * ((grown - 0.55f) / 0.45f).coerceIn(0f, 1f)
        if (labelAlpha > 0f) {
            canvas.save()
            canvas.clipPath(liquid)
            write(canvas, withAlpha(Color.BLACK, labelAlpha))
            canvas.restore()
            canvas.save()
            canvas.clipOutPath(liquid)
            write(canvas, withAlpha(Color.WHITE, labelAlpha))
            canvas.restore()
        }
        canvas.restore()
    }

    private fun pour() {
        val now = level.value.coerceIn(0f, 1f)
        val still = tube.bottom - now * tube.height()
        val room = min(1f, min(now, 1f - now) / SHALLOW)
        liquid.rewind()
        liquid.moveTo(tube.left, tube.bottom)
        for (i in 0..STEPS) {
            val across = i.toFloat() / STEPS
            val turn = PI * across
            val wave = (tilt.value * cos(turn) + swell.value * cos(2.0 * turn)).toFloat()
            liquid.lineTo(tube.left + across * tube.width(), still + room * wave)
        }
        liquid.lineTo(tube.right, tube.bottom)
        liquid.close()
    }

    private fun write(canvas: Canvas, color: Int) {
        val end = END_DP * density()
        val size = GLYPH_DP * density()
        val icon = what?.icon
        canvas.save()
        canvas.translate(tube.centerX() - size / 2f, tube.bottom - end - size / 2f)
        if (icon == null) {
            speaker.draw(canvas, size, level.value, color)
        } else {
            icon.colorFilter = PorterDuffColorFilter(color or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN)
            icon.alpha = Color.alpha(color)
            icon.setBounds(0, 0, size.roundToInt(), size.roundToInt())
            icon.draw(canvas)
        }
        canvas.restore()
        paint.color = color
        val maxSize = 1.1f * 14f * density()
        paint.textSize = min(
            maxSize,
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics),
        )
        canvas.drawText(
            (100f * level.value).roundToInt().toString(),
            tube.centerX(),
            tube.top + end - (paint.ascent() + paint.descent()) / 2f,
            paint,
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> startedAt = event.rawY
            MotionEvent.ACTION_MOVE -> {
                var down = event.rawY - startedAt
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (!dragging && abs(down) > slop) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    startedAt = event.rawY
                    down = 0f
                    take()
                }
                drag(down)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun density(): Float = resources.displayMetrics.density

    companion object {
        const val WIDTH_DP = 42

        private const val FILL_MS = 340f
        private const val ANSWER_MS = 400L
        private const val GLYPH_DP = 20
        private const val END_DP = 21
        private const val RING_DP = 4
        private const val EMPTY_COLOR = 0xFF2E2E2E.toInt()
        private const val STEPS = 14
        private const val TILT_MS = 900f
        private const val SWELL_MS = 620f
        private const val LOOSE = 0.16f
        private const val HARDEST = 46f
        private const val PUSH = 900f
        private const val SHALLOW = 0.1f
        private const val A11Y_STEP = 0.05f
    }
}
