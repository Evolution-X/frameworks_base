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

import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.util.WallpaperDepthUtils
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Tells the depth wallpaper when the lockscreen is showing with the scene container.
 *
 * In legacy mode [WallpaperDepthUtils] shows the subject while the scrims are in the KEYGUARD
 * state. The scene container has no ScrimController, so the same answer comes from the scenes:
 * the lockscreen scene is idle and no overlay (shade, quick settings or bouncer) is on top.
 */
@SysUISingleton
class DepthWallpaperSceneStartable
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    private val sceneInteractor: LegacySceneInteractor,
) : CoreStartable {

    override fun start() {
        if (!SceneContainerFlag.isEnabled) return

        applicationScope.launch {
            sceneInteractor.transitionStateFlow
                .map { state ->
                    state is ObservableTransitionState.Idle &&
                        state.currentScene == Scenes.Lockscreen &&
                        state.currentOverlays.isEmpty()
                }
                .distinctUntilChanged()
                .collect { idle -> WallpaperDepthUtils.get()?.setSceneLockscreenIdle(idle) }
        }
    }
}
