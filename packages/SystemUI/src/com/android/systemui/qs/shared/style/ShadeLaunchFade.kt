/*
 * SPDX-FileCopyrightText: The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableFloatStateOf

/**
 * How much of the shade's glass shows while an app launches from the shade. Window blur regions
 * ignore view alpha, so without this the shade's glass stays on screen for a frame or two after
 * the launch, over the app, until the shade window goes away.
 */
object ShadeLaunchFade {
    /** Gives the shade the time to go before its glass is allowed back. */
    private const val RESET_DELAY = 300L

    private val state = mutableFloatStateOf(1f)
    private val handler = Handler(Looper.getMainLooper())
    private val reset = Runnable { state.floatValue = 1f }

    /** 1 normally, down to 0 while an app launches from the shade. */
    val alpha: Float
        get() = state.floatValue

    /** The launch is at [progress], 0 to 1. The glass is gone halfway through. */
    fun onProgress(progress: Float) {
        handler.removeCallbacks(reset)
        state.floatValue = (1f - progress * 2f).coerceIn(0f, 1f)
    }

    fun onEnd() {
        handler.removeCallbacks(reset)
        handler.postDelayed(reset, RESET_DELAY)
    }
}
