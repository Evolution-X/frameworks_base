/*
 * Copyright (C) 2025 Axion OS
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

package com.android.systemui.axion.volume.ui.composable

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.android.systemui.axion.volume.domain.model.AxionAppVolumeModel
import com.android.systemui.axion.volume.domain.model.AxionVolumeStreamModel
import com.android.systemui.axion.volume.domain.model.VolumeSliderItem
import com.android.systemui.axion.volume.ui.viewmodel.AxionVolumeDialogViewModel
import com.android.systemui.haptics.slider.SeekableSliderTrackerConfig
import com.android.systemui.haptics.slider.SliderHapticFeedbackConfig
import com.android.systemui.lifecycle.rememberViewModel

@Composable
fun SliderColumn(
    stream: AxionVolumeStreamModel,
    viewModel: AxionVolumeDialogViewModel,
    sliderHeight: Dp = SliderHeightTarget,
    iconSize: Dp = SliderIconSize,
    showPercentage: Boolean = false
) {
    val muted = stream.isMuted
    val iconAlpha by animateFloatAsState(if (muted) 0.5f else 1f, label = "iconAlpha")

    VolumeSlider(
        value = if (muted) 0f else stream.level,
        onValueChange = { viewModel.setVolume(stream.streamType, it) },
        isMuted = muted,
        modifier = Modifier.height(sliderHeight + if(showPercentage) 20.dp else 0.dp).width(SliderWidthExpanded),
        viewModel = viewModel,
        streamType = stream.streamType,
        icon = {
            Icon(
                imageVector = if (muted) stream.mutedIcon else stream.icon,
                contentDescription = streamLabel(stream.streamType),
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = iconAlpha),
                modifier = Modifier.size(iconSize)
            )
        },
        onIconClick = { viewModel.toggleMute(stream.streamType) },
        iconSize = iconSize,
        showPercentage = showPercentage
    )
}

@Composable
fun AppVolumeSlider(
    appVolume: AxionAppVolumeModel,
    viewModel: AxionVolumeDialogViewModel,
    sliderHeight: Dp,
    iconSize: Dp = SliderIconSize,
    showPercentage: Boolean = false
) {
    val context = LocalContext.current
    val pm = context.packageManager
    val appInfo = remember(appVolume.packageName) {
        try { pm.getApplicationInfo(appVolume.packageName, 0) } catch (e: Exception) { null }
    }
    val label = remember(appInfo) { appInfo?.loadLabel(pm)?.toString() ?: appVolume.packageName }
    val icon = remember(appInfo) { appInfo?.loadIcon(pm) }
    val isMutedOrZero = appVolume.isMuted || appVolume.volume == 0f
    val iconAlpha by animateFloatAsState(if (isMutedOrZero) 0.5f else 1f, label = "appIconAlpha")

    VolumeSlider(
        value = if (appVolume.isMuted) 0f else appVolume.volume,
        onValueChange = { viewModel.setAppVolume(appVolume.packageName, it) },
        isMuted = appVolume.isMuted,
        modifier = Modifier.height(sliderHeight + if(showPercentage) 20.dp else 0.dp).width(SliderWidthExpanded),
        viewModel = viewModel,
        icon = {
            if (icon != null) {
                Image(
                    bitmap = icon.toBitmap().asImageBitmap(),
                    contentDescription = label,
                    colorFilter = if (isMutedOrZero) {
                        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                    } else null,
                    modifier = Modifier.size(iconSize).clip(CircleShape)
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Android,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = iconAlpha),
                    modifier = Modifier.size(iconSize)
                )
            }
        },
        onIconClick = { viewModel.setAppMute(appVolume.packageName, !appVolume.isMuted) },
        iconSize = iconSize,
        showPercentage = showPercentage
    )
}

@Composable
fun VolumeSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    isMuted: Boolean,
    modifier: Modifier = Modifier,
    viewModel: AxionVolumeDialogViewModel,
    streamType: Int? = null,
    icon: @Composable () -> Unit,
    onIconClick: () -> Unit,
    iconSize: Dp = SliderIconSize,
    showPercentage: Boolean = false
) {
    var sliderValue by remember { mutableFloatStateOf(value) }
    var isDragging by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    val isHapticEnabled by viewModel.isHapticEnabled.collectAsState()
    // The gesture blocks below outlive a recomposition, so read the latest from them.
    val haptics by rememberUpdatedState(isHapticEnabled)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    
    LaunchedEffect(value) {
        if (!isDragging) {
            sliderValue = value
        }
    }
    
    val interactionSource = remember { MutableInteractionSource() }
    val hapticsViewModel = key(viewModel) {
        rememberViewModel(traceName = "VolumeSliderHaptics") {
            viewModel.sliderHapticsViewModelFactory.create(
                interactionSource,
                0f..1f,
                Orientation.Vertical,
                SliderHapticFeedbackConfig(),
                SeekableSliderTrackerConfig()
            )
        }
    }

    val animatedValue by
        animateFloatAsState(
            targetValue = sliderValue,
            animationSpec = if (isDragging) snap() else tween(50),
            label = "volume",
        )

    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current

    Column(
        modifier = modifier, 
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showPercentage) {
            Text(
                text = "${(sliderValue * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .wrapContentWidth()
                .padding(top = 8.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val maxHeight = maxHeight
            val expandedWidthPx = with(density) { SliderTrackWidthExpanded.toPx() }
            val maxHeightPx = with(density) { maxHeight.toPx() }
            
            val threshold = if (maxHeightPx > 0) expandedWidthPx / maxHeightPx else 0f
            
            val targetWidth by remember(sliderValue, isDragging, isPressed, threshold) {
                derivedStateOf {
                    if (!isDragging && !isPressed) {
                        SliderTrackWidthCollapsed
                    } else {
                        if (sliderValue >= threshold) {
                            SliderTrackWidthExpanded
                        } else {
                            val fraction = (sliderValue / threshold).coerceIn(0f, 1f)
                            SliderTrackWidthCollapsed + (SliderTrackWidthExpanded - SliderTrackWidthCollapsed) * fraction
                        }
                    }
                }
            }
            
            val animatedWidth by animateDpAsState(
                targetValue = targetWidth,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "width"
            )

            Box(
                modifier = Modifier
                    .width(animatedWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(percent = 50))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                isPressed = true
                                tryAwaitRelease()
                                isPressed = false
                            },
                            onTap = {
                                sliderValue = 1f - (it.y / size.height).coerceIn(0f, 1f)
                                currentOnValueChange(sliderValue)
                                viewModel.rescheduleTimeout()
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                isDragging = true
                                streamType?.let { viewModel.setActiveStream(it) }
                                sliderValue = 1f - (it.y / size.height).coerceIn(0f, 1f)
                                currentOnValueChange(sliderValue)
                                if (haptics) hapticsViewModel.onValueChange(sliderValue)
                                viewModel.isInteracting = true
                            },
                            onDragEnd = { 
                                isDragging = false
                                if (haptics) hapticsViewModel.onValueChangeEnded()
                                viewModel.isInteracting = false
                                viewModel.setOverscrollOffset(0f)
                            },
                            onDragCancel = { 
                                isDragging = false
                                if (haptics) hapticsViewModel.onValueChangeEnded()
                                viewModel.isInteracting = false
                                viewModel.setOverscrollOffset(0f)
                            },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val rawPosition = 1f - (change.position.y / size.height)
                                
                                when {
                                    rawPosition < 0f -> {
                                        sliderValue = 0f
                                        val offset = (-rawPosition * 30f).coerceAtMost(10f)
                                        viewModel.setOverscrollOffset(offset)
                                    }
                                    rawPosition > 1f -> {
                                        sliderValue = 1f
                                        val offset = (-(rawPosition - 1f) * 30f).coerceAtLeast(-10f)
                                        viewModel.setOverscrollOffset(offset)
                                    }
                                    else -> {
                                        sliderValue = rawPosition
                                        viewModel.setOverscrollOffset(0f)
                                    }
                                }
                                if (haptics) {
                                    hapticsViewModel.addVelocityDataPoint(sliderValue)
                                    hapticsViewModel.onValueChange(sliderValue)
                                }
                                currentOnValueChange(sliderValue)
                            }
                        )
                    }
                    .drawBehind {
                        val h = size.height
                        val w = size.width
                        val cx = w / 2
                        val dotRadius = 4f
                        val dotColor = onSurface.copy(alpha = 0.2f)
                        
                        var y = dotRadius + 2f
                        while (y < h - dotRadius) {
                            drawCircle(dotColor, dotRadius, Offset(cx, y))
                            y += 16f
                        }

                        val minHeight = w
                        val ph = minHeight + (h - minHeight) * animatedValue
                        drawRoundRect(primary, Offset(0f, h - ph), Size(w, ph), CornerRadius(w / 2))
                    }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .size(iconSize)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onIconClick
                ),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
    }
}

@Composable
fun VolumeSlidersRow(
    viewModel: AxionVolumeDialogViewModel,
    sliderItems: List<VolumeSliderItem>,
    sliderHeight: Dp,
    iconSize: Dp = SliderIconSize,
    showPercentage: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(sliderHeight + if(showPercentage) 20.dp else 0.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(
                space = SliderSpacing,
                alignment = Alignment.CenterHorizontally
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            sliderItems.forEach { item ->
                when (item) {
                    is VolumeSliderItem.Stream -> {
                        key(item.model.streamType) {
                            SliderColumn(item.model, viewModel, sliderHeight, iconSize, showPercentage)
                        }
                    }
                    is VolumeSliderItem.AppVolume -> {
                        key(item.model.packageName) {
                            AppVolumeSlider(item.model, viewModel, sliderHeight, iconSize, showPercentage)
                        }
                    }
                }
            }
        }
    }
}
