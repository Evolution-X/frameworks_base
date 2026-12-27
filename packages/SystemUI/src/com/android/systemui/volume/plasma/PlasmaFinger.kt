/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.view.MotionEvent
import android.view.VelocityTracker

/** Tracks a single finger in raw screen coordinates because the plasma view moves beneath it. */
internal class PlasmaFinger {
    private var tracker: VelocityTracker? = null
    private var fromX = 0f
    private var fromY = 0f
    private var x = 0f
    private var y = 0f

    val isDown: Boolean
        get() = tracker != null

    fun track(event: MotionEvent) {
        x = event.rawX
        y = event.rawY
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            lift()
            tracker = VelocityTracker.obtain()
            restart()
        }
        val current = tracker ?: return
        val onScreen = MotionEvent.obtain(event)
        onScreen.setLocation(x, y)
        current.addMovement(onScreen)
        onScreen.recycle()
    }

    fun restart() {
        fromX = x
        fromY = y
    }

    fun right(): Float = x - fromX

    fun down(): Float = y - fromY

    fun speedRight(): Float {
        val current = tracker ?: return 0f
        current.computeCurrentVelocity(1000)
        return current.xVelocity
    }

    fun lift() {
        tracker?.recycle()
        tracker = null
    }
}
