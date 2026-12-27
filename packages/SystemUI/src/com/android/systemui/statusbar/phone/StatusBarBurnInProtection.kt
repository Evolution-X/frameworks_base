/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.phone

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import androidx.annotation.BoolRes
import com.android.systemui.res.R

/**
 * Periodically shifts the status bar content views by 1 pixel at a time across
 * [-maxX, maxX] x [-maxY, maxY] to reduce OLED burn-in.
 *
 * Only the content containers inside [PhoneStatusBarView] are translated so touch targets,
 * camera-aligned overlays (Dynamic Island), and edge-anchored views stay in place.
 * Ticking pauses automatically while the display is off or in Doze/AOD.
 */
class StatusBarBurnInProtection
private constructor(context: Context, @BoolRes enabledRes: Int, private val contentIds: IntArray) {

    constructor(
        context: Context
    ) : this(
        context,
        R.bool.config_statusBarBurnInProtection,
        intArrayOf(R.id.status_bar_contents, R.id.clock_center, R.id.notification_lights_out),
    )

    private val resources = context.resources
    private val enabled = resources.getBoolean(enabledRes)
    private val intervalMs =
        resources.getInteger(R.integer.config_statusBarBurnInProtectionInterval) * 1000L
    private val xWave: IntArray
    private val yWave: IntArray

    init {
        val maxX =
            resources.getDimensionPixelSize(R.dimen.status_bar_burn_in_max_offset_x)
                .coerceAtLeast(0)
        val maxY =
            resources.getDimensionPixelSize(R.dimen.status_bar_burn_in_max_offset_y)
                .coerceAtLeast(0)
        xWave = buildAxisWave(maxX, extraHold = 0)
        var extraHold = 0
        if (maxX > 0 && maxY > 0) {
            while (gcd(xWave.size, 4 * maxY + extraHold) != 1) {
                extraHold++
            }
        }
        yWave = buildAxisWave(maxY, extraHold = extraHold)
    }

    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var xIndex = 0
    private var yIndex = 0
    private var host: View? = null
    private var targets: List<View> = emptyList()
    private var running = false
    private var displayListenerRegistered = false

    private val ticker =
        object : Runnable {
            override fun run() {
                val view = host ?: return
                if (!running) return
                xIndex = (xIndex + 1) % xWave.size
                yIndex = (yIndex + 1) % yWave.size
                applyOffset(xWave[xIndex].toFloat(), yWave[yIndex].toFloat())
                view.postDelayed(this, intervalMs)
            }
        }

    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                val view = host ?: return
                val hostDisplayId = view.display?.displayId ?: Display.DEFAULT_DISPLAY
                if (displayId != hostDisplayId) return
                updateRunningState(view)
            }
        }

    private val attachStateListener =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                registerDisplayListener()
                updateRunningState(v)
            }

            override fun onViewDetachedFromWindow(v: View) {
                unregisterDisplayListener()
                stopTicker(v)
                resetOffset()
            }
        }

    /** Starts shifting the content views inside [root] while attached and screen is on. */
    fun attach(root: View) {
        if (!enabled || (xWave.size <= 1 && yWave.size <= 1) || intervalMs <= 0L) return
        if (root.context.displayId != Display.DEFAULT_DISPLAY) return
        detach()

        val contentViews = contentIds.toList().mapNotNull { root.findViewById<View>(it) }
        if (contentViews.isEmpty()) return

        host = root
        targets = contentViews
        root.addOnAttachStateChangeListener(attachStateListener)
        if (root.isAttachedToWindow) {
            registerDisplayListener()
            updateRunningState(root)
        }
    }

    /** Stops shifting, unregisters listeners, and resets any applied translation. */
    fun detach() {
        val view = host ?: return
        view.removeOnAttachStateChangeListener(attachStateListener)
        unregisterDisplayListener()
        stopTicker(view)
        resetOffset()
        host = null
        targets = emptyList()
    }

    private fun registerDisplayListener() {
        if (displayListenerRegistered) return
        val dm = displayManager ?: return
        dm.registerDisplayListener(displayListener, mainHandler)
        displayListenerRegistered = true
    }

    private fun unregisterDisplayListener() {
        if (!displayListenerRegistered) return
        displayManager?.unregisterDisplayListener(displayListener)
        displayListenerRegistered = false
    }

    private fun isDisplayOn(view: View): Boolean {
        val display = view.display ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        return display == null || display.state == Display.STATE_ON
    }

    private fun updateRunningState(view: View) {
        val shouldRun = view.isAttachedToWindow && isDisplayOn(view)
        if (shouldRun == running) return
        running = shouldRun
        if (shouldRun) {
            view.removeCallbacks(ticker)
            view.postDelayed(ticker, intervalMs)
        } else {
            view.removeCallbacks(ticker)
        }
    }

    private fun stopTicker(view: View) {
        running = false
        view.removeCallbacks(ticker)
    }

    private fun applyOffset(x: Float, y: Float) {
        for (view in targets) {
            view.translationX = x
            view.translationY = y
        }
    }

    private fun resetOffset() {
        xIndex = 0
        yIndex = 0
        applyOffset(0f, 0f)
    }

    companion object {
        /** Creates an instance that shifts the navigation bar content instead. */
        @JvmStatic
        fun forNavigationBar(context: Context) =
            StatusBarBurnInProtection(
                context,
                R.bool.config_navigationBarBurnInProtection,
                intArrayOf(R.id.navigation_inflater),
            )

        /**
         * Triangle wave starting at 0 over [-max, max] with 1px steps and [extraHold] extra
         * ticks at +max so X and Y wave lengths can be made coprime.
         */
        private fun buildAxisWave(max: Int, extraHold: Int): IntArray {
            if (max <= 0) return intArrayOf(0)
            val wave = ArrayList<Int>(4 * max + extraHold)
            for (v in 0 until max) wave += v
            repeat(1 + extraHold) { wave += max }
            for (v in max - 1 downTo -max) wave += v
            for (v in -max + 1 until 0) wave += v
            return wave.toIntArray()
        }

        private fun gcd(a: Int, b: Int): Int {
            var x = a
            var y = b
            while (y != 0) {
                val t = x % y
                x = y
                y = t
            }
            return x
        }
    }
}
