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
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * "Quick Settings on lockscreen" for the scene container. When the user turns it off
 * ([Settings.Secure.ENABLE_LOCKSCREEN_QUICK_SETTINGS] = 0), the shade can still be pulled down on
 * the lockscreen but Quick Settings can not be opened until the device is entered.
 */
@SysUISingleton
class LockscreenQuickSettingsInteractor
@Inject
constructor(
    @Application applicationScope: CoroutineScope,
    secureSettingsRepository: SecureSettingsRepository,
) {
    val isAllowed: StateFlow<Boolean> =
        secureSettingsRepository
            .intSetting(Settings.Secure.ENABLE_LOCKSCREEN_QUICK_SETTINGS, 1)
            .map { it != 0 }
            .stateIn(applicationScope, SharingStarted.Eagerly, true)

    /**
     * Removes the ways to open Quick Settings from [actions]. A swipe that would have opened the
     * Quick Settings scene opens the shade instead.
     */
    fun restrict(
        actions: List<Pair<UserAction, UserActionResult>>
    ): List<Pair<UserAction, UserActionResult>> =
        actions.mapNotNull { (action, result) ->
            when {
                result is UserActionResult.ChangeScene && result.toScene == Scenes.QuickSettings ->
                    action to UserActionResult(Scenes.Shade)
                result is UserActionResult.ShowOverlay &&
                    result.overlay == Overlays.QuickSettingsShade -> null
                else -> action to result
            }
        }
}
