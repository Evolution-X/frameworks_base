/*
 * Copyright (C) 2026 RisingOS Revived Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.evolution.scene.shade

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Plays the header image independently of the panels showing it. A Drawable has a single callback,
 * so giving it to a View per panel restarts or freezes the animation when switching panels. The
 * panels only draw [drawable] and redraw when [frame] changes. Main thread only.
 */
class QsHeaderImagePlayer {
    var drawable: Drawable? by mutableStateOf(null)
        private set

    var frame by mutableIntStateOf(0)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var source: Drawable? = null
    private var visibleCount = 0

    // Drawable only holds a weak reference to its callback, so keep it here.
    private val callback =
        object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                frame++
            }

            override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) {
                handler.postAtTime(what, who, time)
            }

            override fun unscheduleDrawable(who: Drawable, what: Runnable) {
                handler.removeCallbacks(what, who)
            }
        }

    // Posted, so that one panel handing over to another never pauses the animation.
    private val pause = Runnable { if (visibleCount == 0) drawable?.setVisible(false, false) }

    fun show(image: QsHeaderImage) {
        val next = image.drawable
        if (next === source) return
        val previous = source
        source = next

        drawable?.let {
            it.callback = null
            handler.removeCallbacksAndMessages(it)
        }
        (previous as? Animatable)?.stop()

        val crossFade =
            if (
                !image.force &&
                    previous != null &&
                    next != null &&
                    previous !is Animatable &&
                    next !is Animatable
            ) {
                TransitionDrawable(arrayOf(previous, next)).apply { isCrossFadeEnabled = true }
            } else {
                null
            }
        val shown = crossFade ?: next
        shown?.callback = callback
        drawable = shown
        crossFade?.startTransition(CROSS_FADE_MS)
        if (visibleCount > 0) resume()
    }

    /** A panel started showing the image. */
    fun acquire() {
        visibleCount++
        handler.removeCallbacks(pause)
        if (visibleCount == 1) resume()
    }

    /** A panel stopped showing the image. */
    fun release() {
        visibleCount--
        if (visibleCount == 0) handler.post(pause)
    }

    private fun resume() {
        val current = drawable ?: return
        // restart = false: carry on from the current frame.
        current.setVisible(true, false)
        if (current is Animatable && !current.isRunning) current.start()
    }

    private companion object {
        const val CROSS_FADE_MS = 1000
    }
}
