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

import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.viewmodel.SceneContainerArea
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.util.settings.repository.LineageSystemSettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import lineageos.providers.LineageSettings

/**
 * Quick pulldown for the scene container: a one finger swipe down on the status bar opens Quick
 * Settings directly instead of the notification shade.
 *
 * The legacy shade used a quarter of the width; the scene container splits gestures into the start
 * and end halves of the display (the same split Dual Shade uses), so the side options map to those
 * halves.
 */
@SysUISingleton
class QuickPulldownInteractor
@Inject
constructor(
    @Application applicationScope: CoroutineScope,
    lineageSystemSettingsRepository: LineageSystemSettingsRepository,
) {
    val mode: StateFlow<QuickPulldownMode> =
        lineageSystemSettingsRepository
            .intSetting(LineageSettings.System.STATUS_BAR_QUICK_QS_PULLDOWN, 0)
            .map { QuickPulldownMode.fromSetting(it) }
            .stateIn(applicationScope, SharingStarted.Eagerly, QuickPulldownMode.Off)

    /**
     * Extra user actions for the scenes the shade is pulled from while the device is unlocked
     * ([Scenes.Gone] and the occluded scene). Only the single shade has a separate Quick Settings
     * scene, so the other shade modes get nothing.
     */
    fun actions(
        shadeMode: ShadeMode,
        mode: QuickPulldownMode,
    ): List<Pair<UserAction, UserActionResult>> {
        if (shadeMode !is ShadeMode.Single) return emptyList()
        val toQs = UserActionResult(Scenes.QuickSettings)
        val areas =
            when (mode) {
                QuickPulldownMode.Off -> return emptyList()
                QuickPulldownMode.End ->
                    listOf(SceneContainerArea.EndHalf, SceneContainerArea.TopEdgeEndHalf)
                QuickPulldownMode.Start ->
                    listOf(SceneContainerArea.StartHalf, SceneContainerArea.TopEdgeStartHalf)
                QuickPulldownMode.Anywhere -> return listOf(Swipe.Down to toQs)
            }
        return areas.map { area -> Swipe.Down(fromSource = area) to toQs }
    }
}

/** Values of [LineageSettings.System.STATUS_BAR_QUICK_QS_PULLDOWN]. */
enum class QuickPulldownMode {
    Off,
    /** "Right" in the setting; the end side in RTL is mirrored like the legacy shade. */
    End,
    /** "Left" in the setting. */
    Start,
    Anywhere;

    companion object {
        fun fromSetting(value: Int): QuickPulldownMode =
            when (value) {
                1 -> End
                2 -> Start
                3 -> Anywhere
                else -> Off
            }
    }
}
