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

package com.android.systemui.evolution.scene

import com.android.systemui.CoreStartable
import com.android.systemui.evolution.scene.lockscreen.DepthWallpaperSceneStartable
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

/**
 * Entry point for everything Evolution X adds to the scene container (flexiglass).
 *
 * Google's scene modules only get a one line hook that includes this module. The features
 * themselves live in their own packages and are bound here, for example as extra
 * [com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider]s.
 */
@Module(includes = [EvolutionLockscreenElementsModule::class])
interface EvolutionSceneModule {

    /** Depth wallpaper visibility from the lockscreen scene: see [DepthWallpaperSceneStartable]. */
    @Binds
    @IntoMap
    @ClassKey(DepthWallpaperSceneStartable::class)
    fun depthWallpaperSceneStartable(impl: DepthWallpaperSceneStartable): CoreStartable
}
