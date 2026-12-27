/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.Choreographer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spring / eased / fling float animator driven by [Choreographer]. Preserves velocity when
 * retargeted mid-flight or grabbed by a finger.
 */
internal class PlasmaGlide(
    private val onChange: () -> Unit,
    private val unit: Float,
) {
    private val tick = Choreographer.FrameCallback { tickFrame(it) }

    var value: Float = 0f
        private set
    var target: Float = 0f
        private set
    var isMoving: Boolean = false
        private set

    private var speed: Float = 0f
    private var stiffness: Float = 0f
    private var damping: Float = 1f
    private var curve: TimeInterpolator? = null
    private var from: Float = 0f
    private var lasts: Float = 0f
    private var spent: Float = 0f
    private var lastNanos: Long = 0L

    fun set(next: Float) {
        stop()
        target = next
        if (value == next) return
        value = next
        onChange()
    }

    fun stop() {
        if (isMoving) {
            Choreographer.getInstance().removeFrameCallback(tick)
        }
        isMoving = false
        speed = 0f
        target = value
    }

    fun springTo(next: Float, millis: Float) {
        if (target == next && (isMoving || value == next)) return
        spring(next, speed, millis, 1f)
    }

    fun throwTo(next: Float, velocity: Float, millis: Float, damping: Float) {
        spring(next, velocity, millis, damping)
    }

    fun bounceTo(next: Float, millis: Float, damping: Float) {
        if (target == next && (isMoving || value == next)) return
        spring(next, speed, millis, damping)
    }

    fun kick(velocity: Float, millis: Float, damping: Float) {
        spring(target, velocity, millis, damping)
    }

    fun easeTo(next: Float, millis: Float, interpolator: TimeInterpolator) {
        if (target == next && (isMoving || value == next)) return
        target = next
        curve = interpolator
        from = value
        spent = 0f
        lasts = max(1f, millis * ValueAnimator.getDurationScale()) / 1000f
        start(speed)
    }

    private fun spring(next: Float, velocity: Float, millis: Float, damping: Float) {
        target = next
        this.damping = damping
        curve = null
        stiffness = computeStiffness(millis * ValueAnimator.getDurationScale())
        start(velocity)
    }

    private fun start(velocity: Float) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            set(target)
            return
        }
        speed = velocity
        if (isMoving) return
        isMoving = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(tick)
    }

    private fun tickFrame(nanos: Long) {
        if (!isMoving) return
        val seconds = if (lastNanos == 0L) {
            FIRST_STEP
        } else {
            ((nanos - lastNanos) / 1e9f).coerceAtMost(LONGEST_STEP)
        }
        lastNanos = nanos
        if (curve != null) {
            stepEase(seconds)
        } else {
            stepSpring(seconds)
        }
        if (isMoving) {
            Choreographer.getInstance().postFrameCallback(tick)
        }
        onChange()
    }

    private fun stepEase(seconds: Float) {
        val activeCurve = curve ?: return
        spent += seconds
        val before = value
        if (spent < lasts) {
            value = from + (target - from) * activeCurve.getInterpolation(spent / lasts)
            speed = (value - before) / seconds
        } else {
            value = target
            isMoving = false
            speed = 0f
        }
    }

    private fun stepSpring(seconds: Float) {
        val away = value - target
        val fade = damping * stiffness
        val push = speed + fade * away
        val left = exp((-fade * seconds).toDouble()).toFloat()
        if (damping >= 1f) {
            value = target + (away + push * seconds) * left
            speed = (speed - stiffness * push * seconds) * left
        } else {
            val wave = stiffness * sqrt((1f - damping * damping).toDouble()).toFloat()
            val c = cos((wave * seconds).toDouble()).toFloat()
            val s = sin((wave * seconds).toDouble()).toFloat()
            val now = left * (away * c + push / wave * s)
            value = target + now
            speed = left * (push * c - away * wave * s) - fade * now
        }
        if (abs(value - target) < STILL * unit && abs(speed) < STILL_SPEED * unit) {
            value = target
            isMoving = false
            speed = 0f
        }
    }

    companion object {
        private const val STILL = 0.5f
        private const val STILL_SPEED = 20f
        private const val FIRST_STEP = 0.008f
        private const val LONGEST_STEP = 0.034f

        fun fraction(onChange: () -> Unit): PlasmaGlide = PlasmaGlide(onChange, 1f / 125f)

        private fun computeStiffness(millis: Float): Float =
            (2.0 * PI).toFloat() * 1000f / max(1f, millis)
    }
}
