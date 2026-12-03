/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.stopwatch.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.statusbar.quickactions.stopwatch.shared.model.StopwatchPopupModel
import com.android.systemui.statusbar.quickactions.popups.ui.compose.IslandAccents
import com.android.systemui.statusbar.quickactions.popups.ui.compose.IslandGlassCard
import com.android.systemui.statusbar.quickactions.popups.ui.compose.rememberElapsedDurationText

/** Expanded stopwatch card surfaced in the dynamic island. */
@Composable
fun StopwatchPopup(
    model: StopwatchPopupModel,
    modifier: Modifier = Modifier,
) {
    val accent = IslandAccents.Stopwatch
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(model.isRunning) {
        if (model.isRunning) {
            rotation.animateTo(
                targetValue = rotation.value + 360f,
                animationSpec =
                    infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Restart),
            )
        }
    }
    IslandGlassCard(
        primary =
            model.elapsedTimeText ?: rememberElapsedDurationText(model.baseElapsedRealtimeMs),
        secondary = model.title,
        glyph = {
            model.icon?.let { icon ->
                Icon(
                    icon = icon,
                    modifier = Modifier.size(32.dp).graphicsLayer { rotationZ = rotation.value },
                    tint = accent,
                )
            }
        },
        modifier = modifier,
        onClick = model.onOpen,
        primaryAction = model.actions.getOrNull(0),
        secondaryAction = model.actions.getOrNull(1),
    )
}
