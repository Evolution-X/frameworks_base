/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.systemui.qs.tiles.ringer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.android.systemui.qs.panels.ui.compose.AxTileDefaults
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
import com.android.systemui.qs.panels.ui.compose.ModularQsColors
import com.android.systemui.qs.panels.ui.compose.modularSurface
import kotlin.math.roundToInt

@Composable
fun RingerSliderTileContent(
    modifier: Modifier = Modifier.fillMaxSize(),
    interactable: Boolean = true,
    shape: Shape = CircleShape,
    viewModel: RingerSliderViewModel = LocalRingerSliderViewModel.current,
) {
    var currentRingerMode by remember { mutableIntStateOf(viewModel.currentMode) }
    val isZenMuted by viewModel.isZenMuted.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.ringerModeChanges.collect { currentRingerMode = it }
    }

    val targetPosition = remember(currentRingerMode) {
        viewModel.targetPosition(currentRingerMode)
    }

    val animatedPosition = remember { Animatable(targetPosition) }

    LaunchedEffect(targetPosition) {
        if (animatedPosition.value != targetPosition) {
            animatedPosition.animateTo(
                targetValue = targetPosition,
                animationSpec = tween(durationMillis = 250, easing = LinearOutSlowInEasing)
            )
        }
    }

    val activeBg = MaterialTheme.colorScheme.primary
    val activeIcon = ModularQsColors.palette.ringerIcon
    val showIcons = LocalModularQsLook.current.ringerIcons

    val neutralBg = AxTileDefaults.backgroundColor()

    val neutralDot = MaterialTheme.colorScheme.onSurface

    val canInteract = interactable && !isZenMuted

    val interactionModifier = if (canInteract) {
        Modifier
            .pointerInput(viewModel.availableModes, viewModel.numModes) {
                detectTapGestures { tapOffset ->
                    val sectionWidth = size.width / viewModel.numModes.toFloat()
                    val maxModeIndex = (viewModel.numModes - 1).coerceAtLeast(0)
                    val tappedIndex = (tapOffset.x / sectionWidth)
                        .toInt()
                        .coerceIn(0, maxModeIndex)
                    viewModel.setRingerMode(viewModel.availableModes[tappedIndex].mode)
                }
            }
    } else {
        Modifier
    }

    val zenAlpha = if (isZenMuted) 0.5f else 1f

    BoxWithConstraints(
        modifier = modifier
            .modularSurface(shape)
            .graphicsLayer { alpha = zenAlpha }
            .background(neutralBg, shape)
            .clip(shape)
            .then(interactionModifier),
        contentAlignment = Alignment.CenterStart
    ) {
        val controlWidth = maxWidth
        val outerPadding = RINGER_OUTER_PADDING
        val availableHeight = (maxHeight - outerPadding * 2).coerceAtLeast(0.dp)
        val availableWidth = (controlWidth - outerPadding * 2).coerceAtLeast(0.dp)
        val slotSize = minOf(availableHeight, availableWidth)
        val iconSize = (slotSize * 0.42f).coerceIn(minOf(12.dp, slotSize), 28.dp)
        val maxModeIndex = (viewModel.numModes - 1).coerceAtLeast(0)
        val currentIndex = animatedPosition.value.roundToInt().coerceIn(0, maxModeIndex)
        val travelWidth = (controlWidth - outerPadding * 2 - slotSize).coerceAtLeast(0.dp)
        val step = if (viewModel.numModes > 1) travelWidth / (viewModel.numModes - 1) else 0.dp
        val indicatorOffset = outerPadding + step * animatedPosition.value

        val minCenter = outerPadding + slotSize / 2
        val maxCenter = (controlWidth - outerPadding - slotSize / 2).coerceAtLeast(minCenter)
        val dotStep =
            if (viewModel.numModes > 1) {
                (maxCenter - minCenter) / (viewModel.numModes - 1)
            } else {
                0.dp
            }

        viewModel.availableModes.forEachIndexed { index, option ->
            key(option.mode) {
                val dotAlpha by
                    animateFloatAsState(
                        targetValue = if (currentIndex == index) 0f else 0.4f,
                        animationSpec = tween(durationMillis = 200),
                        label = "RingerModeDotAlpha",
                    )
                if (showIcons) {
                    Icon(
                        imageVector = option.icon,
                        contentDescription = null,
                        tint = neutralDot,
                        modifier =
                            Modifier.offset(x = minCenter + dotStep * index - iconSize / 2)
                                .size(iconSize),
                    )
                } else {
                    val dotOffset =
                        (minCenter + dotStep * index - RINGER_DOT_SIZE / 2).coerceAtLeast(0.dp)
                    Box(
                        modifier =
                            Modifier.offset(x = dotOffset)
                                .size(RINGER_DOT_SIZE)
                                .align(Alignment.CenterStart)
                                .graphicsLayer { alpha = dotAlpha }
                                .background(neutralDot, CircleShape)
                    )
                }
            }
        }

        Box(
            modifier =
                Modifier.offset(x = indicatorOffset)
                    .size(slotSize)
                    .background(activeBg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = viewModel.availableModes[currentIndex].icon,
                contentDescription = null,
                tint = activeIcon,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

private val RINGER_OUTER_PADDING = 8.dp
private val RINGER_DOT_SIZE = 6.dp
