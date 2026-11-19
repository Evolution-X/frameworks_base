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

package com.android.systemui.evolution.scene.lockscreen

import android.content.Context
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.android.compose.animation.scene.MovableElementContentScope
import com.android.systemui.clocks.ClockStyle
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.evolution.scene.EvolutionLockscreenKeys
import com.android.systemui.keyguard.domain.interactor.KeyguardClockInteractor
import com.android.systemui.keyguard.shared.model.ClockSize
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.plugins.keyguard.ui.composable.elements.MovableLockscreenElement
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject

/**
 * The lockscreen clock styles as a lockscreen element. The [ClockStyle] view is the one
 * KeyguardClockStyleSection adds to the legacy lockscreen, and it follows the lockscreen clock size
 * the same way. It is a movable element, so the one view moves between the large and small clock
 * layouts.
 */
@SysUISingleton
class ClockStyleElementProvider
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val keyguardClockInteractor: KeyguardClockInteractor,
) : LockscreenElementProvider {
    override val elements: List<MovableLockscreenElement> by lazy { listOf(ClockStyleElement()) }

    private inner class ClockStyleElement : MovableLockscreenElement {
        override val key = EvolutionLockscreenKeys.ClockStyle
        override val context = this@ClockStyleElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<MovableElementContentScope>.LockscreenElement() {
            var clock by remember { mutableStateOf<ClockStyle?>(null) }
            clock?.let { view ->
                LaunchedEffect(view) {
                    var firstUpdate = true
                    keyguardClockInteractor.clockSize.collect { size ->
                        view.setLargeClock(
                            large = size == ClockSize.LARGE,
                            animate = !firstUpdate,
                        )
                        firstUpdate = false
                    }
                }
            }

            EvolutionLockscreenAndroidView(
                factory = { context ->
                    // The layout expects a parent for its layout params.
                    val view =
                        LayoutInflater.from(context)
                            .inflate(R.layout.keyguard_clock_style, FrameLayout(context), false)
                            as ClockStyle
                    view.id = R.id.clock_ls
                    view.onTimeChanged()
                    clock = view
                    view
                },
                onRelease = { clock = null },
                modifier = Modifier.fillMaxWidth().burnInAware(isClock = true),
            )
        }
    }
}
