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

import android.provider.Settings
import android.view.MotionEvent
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.statusbar.phone.CentralSurfaces
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.tuner.TunerService
import dagger.Lazy
import javax.inject.Inject

/**
 * Status bar brightness control (slide along the status bar to change brightness) for the scene
 * container.
 *
 * NotificationPanelViewController handles this gesture in the legacy shade. With the scene
 * container the status bar forwards its touches to the scene window instead, so the status bar
 * touch handler gives every event to [onTouchEvent] first and drops the ones it consumes. The
 * brightness math stays in [CentralSurfaces].
 */
@SysUISingleton
class StatusBarBrightnessGesture
@Inject
constructor(
    private val centralSurfaces: Lazy<CentralSurfaces>,
    private val keyguardStateController: KeyguardStateController,
    tunerService: TunerService,
) {
    @Volatile private var isEnabled = false
    @Volatile private var isEnabledOnLockscreen = false
    private var isEngaged = false

    init {
        tunerService.addTunable(
            { key, newValue ->
                when (key) {
                    STATUS_BAR_BRIGHTNESS_CONTROL ->
                        isEnabled = TunerService.parseIntegerSwitch(newValue, false)
                    STATUS_BAR_BRIGHTNESS_CONTROL_LOCKSCREEN ->
                        isEnabledOnLockscreen = TunerService.parseIntegerSwitch(newValue, false)
                }
            },
            STATUS_BAR_BRIGHTNESS_CONTROL,
            STATUS_BAR_BRIGHTNESS_CONTROL_LOCKSCREEN,
        )
    }

    /** Returns true when the event belongs to a brightness gesture and must not reach the shade. */
    fun onTouchEvent(event: MotionEvent): Boolean {
        if (!SceneContainerFlag.isEnabled || !isEnabled) return false
        val surfaces = centralSurfaces.get()
        val action = event.actionMasked
        if (isEngaged) {
            surfaces.brightnessControl(event)
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                isEngaged = false
                surfaces.onBrightnessChanged(true)
                surfaces.cancelBrightnessControl()
            }
            return true
        }
        if (keyguardStateController.isShowing && !isEnabledOnLockscreen) {
            if (action == MotionEvent.ACTION_DOWN) surfaces.cancelBrightnessControl()
            return false
        }
        if (surfaces.brightnessControl(event)) {
            isEngaged = true
            return true
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            surfaces.cancelBrightnessControl()
        }
        return false
    }

    private companion object {
        const val STATUS_BAR_BRIGHTNESS_CONTROL =
            "system:" + Settings.System.STATUS_BAR_BRIGHTNESS_CONTROL
        const val STATUS_BAR_BRIGHTNESS_CONTROL_LOCKSCREEN =
            "system:" + Settings.System.STATUS_BAR_BRIGHTNESS_CONTROL_LOCKSCREEN
    }
}
