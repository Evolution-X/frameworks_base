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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.compose.animation.scene.ElementContentScope
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.evolution.scene.EvolutionLockscreenKeys
import com.android.systemui.keyguard.ui.view.KeyguardIndicationAreaTop
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject

/**
 * The face unlock icon as a lockscreen element. The view binds itself when attached; the legacy
 * lockscreen adds it in DefaultIndicationAreaTopSection.
 */
@SysUISingleton
class FaceUnlockIconElementProvider
@Inject
constructor(@param:ShadeDisplayAware private val context: Context) : LockscreenElementProvider {
    override val elements: List<LockscreenElement> by lazy { listOf(FaceUnlockIconElement()) }

    private inner class FaceUnlockIconElement : LockscreenElement {
        override val key = EvolutionLockscreenKeys.FaceUnlockIcon
        override val context = this@FaceUnlockIconElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<ElementContentScope>.LockscreenElement() {
            EvolutionLockscreenAndroidView(
                factory = { context -> KeyguardIndicationAreaTop(context, null) },
                modifier = Modifier.nonAuthUI(),
            )
        }
    }
}
