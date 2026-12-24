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

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelSettings
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.viewmodel.AccessibilityUiState
import com.android.systemui.qs.ui.compose.borderOnFocus

val LocalTileScale = staticCompositionLocalOf { 1f }

@Composable
fun computeTileScale(): Float {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    val displayMetrics = Resources.getSystem().displayMetrics
    val physicalWidthPx = minOf(displayMetrics.widthPixels, displayMetrics.heightPixels)
    val qsRenderDensity = physicalWidthPx / 420f
    return if (configuration.smallestScreenWidthDp >= 600) {
        1.0f
    } else if (density > 0f) {
        (qsRenderDensity / density).coerceIn(0.85f, 1.15f)
    } else {
        1.0f
    }
}

object AxTileDefaults {
    val LargeIconSize = 24.dp
    val LargeIconContainerSize = 48.dp
    val IconSize = 24.dp
    val TileHeight = 72.dp
    val TileSpacing: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.spacing
    val InactiveCornerRadius = 50.dp
    val DividerWidth = 1.dp
    val DividerHeight = 16.dp
    val IconDividerSpacing = 11.dp
    val DividerLabelSpacing = 11.dp
    val LargeTilePadding = 14.dp
    val PillIconContainerSize: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.pillIconContainer

    val PillStartPadding: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.pillStartPadding

    val PillLabelSpacing = 10.dp
    val LargeTileEndPadding = 16.dp

    @Composable
    fun dividerColor(state: Int): Color {
        return when (state) {
            STATE_ACTIVE -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f)
            STATE_INACTIVE -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f)
        }
    }

    @Composable
    fun backgroundColor(): Color {
        return ModularQsColors.surface()
    }
}

@Composable
fun AxLargeTileContent(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    sideDrawable: Drawable?,
    colors: TileColors,
    squishiness: () -> Float,
    tileState: Int,
    span: AxQsSpan,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    accessibilityUiState: AccessibilityUiState? = null,
    iconShape: RoundedCornerShape = RoundedCornerShape(CommonTileDefaults.InactiveTileCornerRadius),
    textScale: () -> Float = { 1f },
    toggleClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val scale = LocalTileScale.current
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val longPressLabel = longPressLabelSettings().takeIf { onLongClick != null }
    val chipColor by
        animateColorAsState(
            targetValue = colors.iconBackground,
            label = "AxLargeTileChipColor",
        )
    val chipIconColor by
        animateColorAsState(
            targetValue = colors.icon,
            label = "AxLargeTileChipIconColor",
        )

    if (span.rows == 1) {
        val isDualTarget = toggleClick != null
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                modifier.padding(
                    start = AxTileDefaults.PillStartPadding * scale,
                    end = AxTileDefaults.LargeTileEndPadding * scale,
                ),
        ) {
            Box(
                modifier =
                    Modifier.size(AxTileDefaults.PillIconContainerSize * scale)
                        .background(chipColor, CircleShape)
                        .thenIf(isDualTarget) {
                            Modifier.borderOnFocus(color = focusBorderColor, CircleShape.topEnd)
                                .combinedClickable(
                                    onClick = toggleClick!!,
                                    onLongClick = onLongClick,
                                    onLongClickLabel = longPressLabel,
                                    hapticFeedbackEnabled = !Flags.msdlFeedback(),
                                )
                        },
                contentAlignment = Alignment.Center,
            ) {
                SmallTileContent(
                    iconProvider = iconProvider,
                    color = chipIconColor,
                    size = { AxTileDefaults.LargeIconSize * scale },
                )
            }

            Spacer(Modifier.width(AxTileDefaults.PillLabelSpacing * scale))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!secondaryLabel.isNullOrBlank()) {
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        return
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(AxTileDefaults.LargeTilePadding * scale),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            AxLargeTileIcon(
                iconProvider = iconProvider,
                colors = colors,
                scale = scale,
                toggleClick = toggleClick,
                onLongClick = onLongClick,
                tileState = tileState,
                modifier = Modifier.size(AxTileDefaults.LargeIconContainerSize * scale),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!secondaryLabel.isNullOrBlank()) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AxLargeTileIcon(
    iconProvider: Context.() -> Icon,
    colors: TileColors,
    scale: Float,
    toggleClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    tileState: Int = STATE_INACTIVE,
    modifier: Modifier = Modifier,
) {
    val longPressLabel = longPressLabelSettings().takeIf { onLongClick != null }
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val chipColor by
        animateColorAsState(
            targetValue = colors.iconBackground,
            label = "AxLargeTileIconBackground",
        )
    val chipIconColor by
        animateColorAsState(
            targetValue = colors.icon,
            label = "AxLargeTileIconTint",
        )
    Box(
        modifier =
            modifier.background(chipColor, CircleShape).thenIf(toggleClick != null) {
                Modifier.borderOnFocus(color = focusBorderColor, CircleShape.topEnd)
                    .combinedClickable(
                        onClick = toggleClick!!,
                        onLongClick = onLongClick,
                        onLongClickLabel = longPressLabel,
                        hapticFeedbackEnabled = !Flags.msdlFeedback(),
                    )
            },
        contentAlignment = Alignment.Center,
    ) {
        SmallTileContent(
            iconProvider = iconProvider,
            color = chipIconColor,
            size = { AxTileDefaults.LargeIconSize * scale },
        )
    }
}
