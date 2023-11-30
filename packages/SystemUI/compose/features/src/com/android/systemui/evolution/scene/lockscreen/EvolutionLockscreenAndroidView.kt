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
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.viewinterop.NoOpUpdate

/**
 * Hosts an Evolution X lockscreen view in a lockscreen element. The lockscreen layout measures in a
 * lookahead pass, which keeps the old size when a view resizes itself (Evolution X clocks and widgets
 * do), so a layout change of the view forces the lookahead pass to run again. This is the same
 * workaround Google's SmartspaceElementProvider uses.
 */
@Composable
internal fun <T : View> EvolutionLockscreenAndroidView(
    factory: (Context) -> T,
    modifier: Modifier = Modifier,
    onRelease: (T) -> Unit = NoOpUpdate,
    update: (T) -> Unit = NoOpUpdate,
) {
    var lookaheadInvalidationTrigger by remember { mutableStateOf(IntOffset(0, 0)) }
    val listener = remember {
        View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            lookaheadInvalidationTrigger = IntOffset(view.width, view.height)
        }
    }

    AndroidView(
        factory = { context ->
            factory(context).also { it.addOnLayoutChangeListener(listener) }
        },
        onRelease = { view ->
            onRelease(view)
            view.removeOnLayoutChangeListener(listener)
        },
        update = update,
        modifier =
            Modifier.layout { measurable, constraints ->
                    if (isLookingAhead) {
                        @Suppress("UNUSED_EXPRESSION") lookaheadInvalidationTrigger
                    }
                    measurable.measure(constraints).run {
                        layout(width, height) { place(IntOffset.Zero) }
                    }
                }
                .then(modifier),
    )
}
