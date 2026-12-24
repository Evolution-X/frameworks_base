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

import com.android.compose.animation.scene.DefaultElementContentPicker
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.MovableElementKey
import com.android.compose.animation.scene.util.ImmutableArraySet.Companion.immutableArraySetOf
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenMovableParentKeys

/**
 * Lockscreen element keys owned by Evolution X. They sit next to Google's
 * [com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys] and are
 * placed into Google's lockscreen regions with `LockscreenElement(EvolutionLockscreenKeys.X)`. A
 * key without a bound provider renders nothing.
 */
object EvolutionLockscreenKeys {
    private val nestedInLockscreen = immutableArraySetOf(LockscreenMovableParentKeys.Lockscreen)

    private val upperRegionContents =
        immutableArraySetOf(
            LockscreenMovableParentKeys.UpperRegion.NarrowLayout.LargeClock,
            LockscreenMovableParentKeys.UpperRegion.NarrowLayout.SmallClock,
            LockscreenMovableParentKeys.UpperRegion.WideLayout.CenteredClock,
            LockscreenMovableParentKeys.UpperRegion.WideLayout.TwoColumn.LargeClock,
            LockscreenMovableParentKeys.UpperRegion.WideLayout.TwoColumn.SmallClock,
        )

    /**
     * A key for an Evolution X view that is a single instance (it binds a controller or a widget host)
     * and moves between the large and small clock layouts of the upper region.
     */
    private fun upperRegionMovable(name: String) =
        MovableElementKey(
            name,
            DefaultElementContentPicker(
                contents = upperRegionContents,
                nestedInContents = nestedInLockscreen,
            ),
        )

    /** The lock screen clock styles. */
    val ClockStyle = upperRegionMovable("EvolutionClockStyle")

    /** Lock screen info widgets below the clock. */
    val InfoWidgets = upperRegionMovable("EvolutionInfoWidgets")

    /** Lock screen widgets (shortcut buttons) under the info widgets. */
    val Widgets = upperRegionMovable("EvolutionLockscreenWidgets")

    /** OmniJaws weather below the clock. The view binds itself, so copies are fine. */
    val Weather = ElementKey("EvolutionWeather")

    /** The AOD style at the top of the lock screen; it shows itself while dozing. */
    val AodStyle = ElementKey("EvolutionAodStyle")

    /** The Dynamic Bar chip and its open card. */
    val DynamicBar = ElementKey("EvolutionDynamicBar")

    /** Face unlock icon at the top of the lock screen. */
    val FaceUnlockIcon = ElementKey("EvolutionFaceUnlockIcon")
}
