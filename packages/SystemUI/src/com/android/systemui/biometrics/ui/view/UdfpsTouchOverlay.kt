/*
 * Copyright (C) 2023 The Android Open Source Project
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
package com.android.systemui.biometrics.ui.view

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.util.AttributeSet
import android.view.Surface
import android.widget.FrameLayout
import com.android.systemui.auth.biometrics.fingerprint.udfps.UdfpsDisplayModeProvider
import com.android.systemui.biometrics.UdfpsSurfaceView
import com.android.systemui.res.R

/**
 * A translucent (not visible to the user) view that receives touches to send to FingerprintManager
 * for fingerprint authentication.
 */
class UdfpsTouchOverlay(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private var ghbmView: UdfpsSurfaceView? = null
    private var udfpsDisplayMode: UdfpsDisplayModeProvider? = null

    // sensorRect may be bigger than the sensor. True sensor dimensions are defined in
    // overlayParams.sensorBounds
    var sensorRect = Rect()

    /** True after the call to [configureDisplay] and before the call to [unconfigureDisplay]. */
    var isDisplayConfigured: Boolean = false
        private set

    override fun onFinishInflate() {
        ghbmView = findViewById(R.id.hbm_view)
    }

    fun setUdfpsDisplayModeProvider(udfpsDisplayModeProvider: UdfpsDisplayModeProvider?) {
        udfpsDisplayMode = udfpsDisplayModeProvider
    }

    fun configureDisplay(onDisplayConfigured: Runnable) {
        isDisplayConfigured = true
        val gView = ghbmView
        if (gView != null) {
            runOnViewThread {
                gView.setGhbmIlluminationListener { surface, onConfigured ->
                    if (Looper.getMainLooper().isCurrentThread) {
                        doIlluminate(surface, onConfigured)
                    } else {
                        context.mainExecutor.execute { doIlluminate(surface, onConfigured) }
                    }
                }
                gView.visibility = VISIBLE
                gView.startGhbmIllumination(onDisplayConfigured)
            }
        } else {
            doIlluminate(null /* surface */, onDisplayConfigured)
        }
    }

    private fun doIlluminate(surface: Surface?, onDisplayConfigured: Runnable?) {
        if (!isDisplayConfigured) {
            return
        }
        udfpsDisplayMode?.enable {
            onDisplayConfigured?.run()
            val dotRect = RectF(sensorRect)
            ghbmView?.let { view -> runOnViewThread { view.drawIlluminationDot(dotRect) } }
        }
    }

    fun unconfigureDisplay() {
        isDisplayConfigured = false
        ghbmView?.let { view ->
            runOnViewThread {
                view.setGhbmIlluminationListener(null)
                view.visibility = INVISIBLE
            }
        }
        udfpsDisplayMode?.disable(null /* onDisabled */)
    }

    // The controller calls in on the main thread, but the overlay window may live on the
    // dedicated UDFPS UI thread, and only that thread may touch the surface view.
    private fun runOnViewThread(action: Runnable) {
        if (handler?.looper?.isCurrentThread == true) {
            action.run()
        } else {
            post(action)
        }
    }
}
