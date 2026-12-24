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

package com.android.systemui.statusbar.quickactions.screenrecord.ui.compose

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupActionModel
import com.android.systemui.statusbar.quickactions.screenrecord.shared.model.ScreenRecordPopupModel
import com.android.systemui.statusbar.quickactions.popups.ui.compose.IslandAccents
import com.android.systemui.statusbar.quickactions.popups.ui.compose.IslandGlassCard
import com.android.systemui.statusbar.quickactions.popups.ui.compose.rememberElapsedDurationText

/** Expanded screen-recording status card for the dynamic island. */
@Composable
fun ScreenRecordPopup(
    model: ScreenRecordPopupModel,
    modifier: Modifier = Modifier,
) {
    val accent = IslandAccents.Recording
    val pulse = rememberInfiniteTransition(label = "rec_pulse")
    val pulseScale by
        pulse.animateFloat(
            initialValue = 0.9f,
            targetValue = 1.15f,
            animationSpec =
                infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "rec_scale",
        )
    val pulseAlpha by
        pulse.animateFloat(
            initialValue = 0.3f,
            targetValue = 0.95f,
            animationSpec =
                infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "rec_alpha",
        )
    IslandGlassCard(
        primary =
            when (model) {
                is ScreenRecordPopupModel.Starting -> model.secondsUntilStarted.toString()
                is ScreenRecordPopupModel.Recording ->
                    rememberElapsedDurationText(model.startElapsedRealtimeMs)
            },
        secondary = stringResource(R.string.screenrecord_ongoing_screen_only),
        glyph = {
            Box(
                modifier =
                    Modifier.size(18.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                            alpha = pulseAlpha
                        }
                        .background(accent, CircleShape)
            )
        },
        modifier = modifier,
        primaryAction =
            (model as? ScreenRecordPopupModel.Recording)?.let {
                PopupActionModel(
                    label = stringResource(R.string.screenrecord_stop_label),
                    onClick = it.stopRecording,
                    vector = Icons.Rounded.Stop,
                )
            },
        primaryActionColor = accent,
    )
}
