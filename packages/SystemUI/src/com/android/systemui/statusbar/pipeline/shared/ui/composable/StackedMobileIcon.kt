/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.android.systemui.common.ui.compose.load
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.mobile.ui.compose.MobileSignalIcon
import com.android.systemui.statusbar.pipeline.mobile.ui.compose.TextIcon
import com.android.systemui.statusbar.pipeline.mobile.ui.model.DualSim
import com.android.systemui.statusbar.pipeline.mobile.ui.model.NetworkType
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.BarBaseHeightFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.BarBaseHeightFourBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.BarsLevelIncrementSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.BarsVerticalPaddingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.CosBarsVerticalPaddingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.CosHorizontalPaddingFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.CosHorizontalPaddingFourBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.CosIconWidthFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.CosIconWidthFourBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ExclamationCutoutRadiusSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ExclamationDiameterSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ExclamationHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ExclamationHorizontalOffset
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ExclamationVerticalSpacing
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.HdCallingBadgePaddingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.HorizontalPaddingFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.HorizontalPaddingFourBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconSpacingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconWidthFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconWidthFourBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RatIndicatorPaddingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RoamingIconHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RoamingIconPaddingTopSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.SecondaryBarHeightSp
import kotlin.math.max

/**
 * The dual sim icon that shows both connections stacked vertically with the active connection on
 * top
 */
@Composable
fun StackedMobileIcon(viewModel: StackedMobileIconViewModel, modifier: Modifier = Modifier) {
    val dualSim = viewModel.dualSim ?: return

    val contentColor = LocalContentColor.current
    val horizontalArrangement = with(LocalDensity.current) { spacedBy(IconSpacingSp.toDp()) }

    Row(
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier.clearAndSetSemantics {
                viewModel.contentDescription?.let { contentDescription = it }
            },
    ) {
        viewModel.hdCallingBadge?.let {
            val height = with(LocalDensity.current) { IconHeightSp.toDp() }
            val paddingEnd = with(LocalDensity.current) { HdCallingBadgePaddingSp.toDp() }
            Image(
                painter = painterResource(it.resId),
                contentDescription = it.contentDescription?.load(),
                modifier = Modifier.padding(end = paddingEnd).height(height),
                colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
                contentScale = ContentScale.FillHeight,
            )
        }

        val networkTypeIcon = viewModel.networkTypeIcon
        // A type that is a text of the carrier has no ColorOS label
        if (rememberCosFeature(CosFeature.MobileIcons) && networkTypeIcon !is NetworkType.Text) {
            CosNetworkTypeLabel(
                networkTypeIcon = (networkTypeIcon as? NetworkType.Drawable)?.wrapped,
                ratContext = viewModel.mobileContext ?: LocalContext.current,
                activityVisible = viewModel.activityContainerVisible,
                activityIn = viewModel.activityInVisible,
                activityOut = viewModel.activityOutVisible,
                color = contentColor,
            )
        } else {
            if (viewModel.activityContainerVisible) {
                ActivityIndicators(
                    isActivityInVisible = viewModel.activityInVisible,
                    isActivityOutVisible = viewModel.activityOutVisible,
                    color = contentColor,
                )
            }

            viewModel.networkTypeIcon?.let {
                // Provide the RAT context needed for the resource overlays
                val ratContext = viewModel.mobileContext ?: LocalContext.current
                key(ratContext) {
                    CompositionLocalProvider(LocalContext provides ratContext) {
                        val height = with(LocalDensity.current) { IconHeightSp.toDp() }
                        val paddingEnd = with(LocalDensity.current) { RatIndicatorPaddingSp.toDp() }
                        when (it) {
                            is NetworkType.Drawable -> {
                                Image(
                                    painter = painterResource(it.wrapped.resId),
                                    contentDescription = null, // content description is set above
                                    modifier =
                                        Modifier.height(height)
                                            .padding(end = paddingEnd)
                                            .clearAndSetSemantics {},
                                    colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
                                    contentScale = ContentScale.FillHeight,
                                )
                            }

                            is NetworkType.Text -> {
                                it.text.load()?.let { text ->
                                    TextIcon(text = text, modifier = Modifier.padding(end = paddingEnd))
                                }
                            }
                        }
                    }
                }
            }
        }

        // A style has no stacked icon, show one icon for each SIM
        if (themedSignalIcon(dualSim.primary.level, dualSim.primary.numberOfLevels) != null) {
            MobileSignalIcon(viewModel = dualSim.primary, color = contentColor)
            MobileSignalIcon(viewModel = dualSim.secondary, color = contentColor)
        } else {
            StackedMobileIcon(viewModel = dualSim, color = contentColor)
        }

        if (viewModel.isRoamingVisible) {
            val height = with(LocalDensity.current) { RoamingIconHeightSp.toDp() }
            val paddingTop = with(LocalDensity.current) { RoamingIconPaddingTopSp.toDp() }
            Image(
                painter = painterResource(R.drawable.stat_sys_roaming_updated),
                contentDescription = null, // set on the top level Row
                modifier = Modifier.height(height).offset(y = paddingTop).clearAndSetSemantics {},
                colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
                contentScale = ContentScale.FillHeight,
            )
        }
    }
}

@Composable
private fun StackedMobileIcon(viewModel: DualSim, color: Color, modifier: Modifier = Modifier) {
    // Removing 1 to get the real number of bars
    val numberOfBars = max(viewModel.primary.numberOfLevels, viewModel.secondary.numberOfLevels) - 1
    val cos = rememberCosFeature(CosFeature.MobileIcons)
    val dimensions =
        when {
            cos -> if (numberOfBars == 5) CosFiveBarsDimensions else CosFourBarsDimensions
            numberOfBars == 5 -> FiveBarsDimensions
            else -> FourBarsDimensions
        }
    val iconSize =
        with(LocalDensity.current) { dimensions.totalWidth.toDp() to IconHeightSp.toDp() }

    Canvas(
        modifier.width(iconSize.first).height(iconSize.second).graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
    ) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        scale(if (rtl) -1f else 1f, 1f) {
            val verticalPaddingPx: Float
            val horizontalPaddingPx: Float
            if (cos) {
                verticalPaddingPx = CosBarsVerticalPaddingSp.toPx()
                horizontalPaddingPx = dimensions.barsHorizontalPadding.toPx()
            } else {
                verticalPaddingPx = BarsVerticalPaddingSp.roundToPx().toFloat()
                horizontalPaddingPx = dimensions.barsHorizontalPadding.roundToPx().toFloat()
            }
            val totalPaddingWidthPx = horizontalPaddingPx * (numberOfBars - 1)

            val barWidthPx = (size.width - totalPaddingWidthPx) / numberOfBars
            val dotHeightPx: Float
            val baseBarHeightPx: Float
            val barStepPx: Float
            if (cos) {
                // ColorOS: square dots, and bars that step up from a square to the full height.
                dotHeightPx = barWidthPx
                baseBarHeightPx = barWidthPx
                val tallestBarHeightPx = size.height - dotHeightPx - verticalPaddingPx
                barStepPx =
                    if (numberOfBars > 1) {
                        (tallestBarHeightPx - baseBarHeightPx) / (numberOfBars - 1)
                    } else {
                        0f
                    }
            } else {
                dotHeightPx = SecondaryBarHeightSp.toPx()
                baseBarHeightPx = dimensions.barBaseHeight.toPx()
                barStepPx = BarsLevelIncrementSp.toPx()
            }
            // Rounded squares on ColorOS rather than full pills, so the dots read as dots.
            val cornerRadius = CornerRadius(barWidthPx * if (cos) 0.42f else 0.5f)

            var xOffsetPx = 0f
            for (bar in 1..numberOfBars) {
                // Bottom dots representing secondary sim
                val dotYOffsetPx = size.height - dotHeightPx
                if (bar <= viewModel.secondary.numberOfLevels) {
                    drawMobileIconBar(
                        level = viewModel.secondary.level,
                        bar = bar,
                        topLeft = Offset(xOffsetPx, dotYOffsetPx),
                        size = Size(barWidthPx, dotHeightPx),
                        activeColor = color,
                        cornerRadius = cornerRadius,
                    )
                }

                // Top bars representing primary sim
                if (bar <= viewModel.primary.numberOfLevels) {
                    val barHeightPx = baseBarHeightPx + barStepPx * (bar - 1)
                    val barYOffsetPx = dotYOffsetPx - verticalPaddingPx - barHeightPx
                    drawMobileIconBar(
                        level = viewModel.primary.level,
                        bar = bar,
                        topLeft = Offset(xOffsetPx, barYOffsetPx),
                        size = Size(barWidthPx, barHeightPx),
                        activeColor = color,
                        cornerRadius = cornerRadius,
                    )
                }

                xOffsetPx += barWidthPx + horizontalPaddingPx
            }

            if (viewModel.primary.showExclamationMark) {
                drawExclamationCutout(color)
            }
        }
    }
}

private fun DrawScope.drawMobileIconBar(
    level: Int,
    bar: Int,
    topLeft: Offset,
    size: Size,
    activeColor: Color,
    inactiveColor: Color = activeColor.copy(alpha = .3f),
    cornerRadius: CornerRadius = CornerRadius(size.width / 2),
) {
    drawRoundRect(
        color = if (level >= bar) activeColor else inactiveColor,
        topLeft = topLeft,
        size = size,
        cornerRadius = cornerRadius,
    )
}

private fun DrawScope.drawExclamationCutout(color: Color) {
    // Exclamation mark is bottom aligned with the canvas
    val exclamationDiameterPx = ExclamationDiameterSp.toPx()
    val exclamationRadiusPx = ExclamationDiameterSp.toPx() / 2
    val exclamationTotalHeight =
        ExclamationHeightSp.toPx() + ExclamationVerticalSpacing.toPx() + exclamationDiameterPx
    val exclamationDotCenter =
        Offset(size.width - ExclamationHorizontalOffset.toPx(), size.height - exclamationRadiusPx)
    val exclamationMarkTopLeft =
        Offset(exclamationDotCenter.x - exclamationRadiusPx, size.height - exclamationTotalHeight)
    val exclamationCornerRadius = CornerRadius(exclamationRadiusPx)
    val cutoutCenter = Offset(exclamationDotCenter.x, size.height - (exclamationTotalHeight / 2))

    // Transparent cutout
    drawCircle(
        color = Color.Transparent,
        radius = ExclamationCutoutRadiusSp.toPx(),
        center = cutoutCenter,
        blendMode = BlendMode.SrcIn,
    )

    // Top bar for the exclamation mark
    drawRoundRect(
        color = color,
        topLeft = exclamationMarkTopLeft,
        size = Size(exclamationDiameterPx, ExclamationHeightSp.toPx()),
        cornerRadius = exclamationCornerRadius,
    )

    // Bottom circle for the exclamation mark
    drawCircle(color = color, center = exclamationDotCenter, radius = exclamationRadiusPx)
}

private abstract class BarsDependentDimensions(
    val totalWidth: TextUnit,
    val barsHorizontalPadding: TextUnit,
    val barBaseHeight: TextUnit,
)

private object FourBarsDimensions :
    BarsDependentDimensions(
        IconWidthFourBarsSp,
        HorizontalPaddingFourBarsSp,
        BarBaseHeightFourBarsSp,
    )

private object FiveBarsDimensions :
    BarsDependentDimensions(
        IconWidthFiveBarsSp,
        HorizontalPaddingFiveBarsSp,
        BarBaseHeightFiveBarsSp,
    )

private object CosFourBarsDimensions :
    BarsDependentDimensions(
        CosIconWidthFourBarsSp,
        CosHorizontalPaddingFourBarsSp,
        BarBaseHeightFourBarsSp,
    )

private object CosFiveBarsDimensions :
    BarsDependentDimensions(
        CosIconWidthFiveBarsSp,
        CosHorizontalPaddingFiveBarsSp,
        BarBaseHeightFiveBarsSp,
    )

private object StackedMobileIconDimensions {
    // Common dimensions
    val IconHeightSp = 12.sp
    val IconSpacingSp = 2.sp
    val BarsVerticalPaddingSp = 1.5.sp
    val CosBarsVerticalPaddingSp = 1.2.sp
    val BarsLevelIncrementSp = 1.sp
    val SecondaryBarHeightSp = 3.sp
    val RatIndicatorPaddingSp = 4.sp // 6.sp total between RAT and bars
    val HdCallingBadgePaddingSp = 4.sp // 6.sp total after the HD calling badge
    val RoamingIconHeightSp = 10.sp
    val RoamingIconPaddingTopSp = 1.sp

    // Exclamation cutout dimensions
    val ExclamationCutoutRadiusSp = 5.sp
    val ExclamationDiameterSp = 1.5.sp
    val ExclamationHeightSp = 4.5.sp
    val ExclamationVerticalSpacing = 1.sp
    val ExclamationHorizontalOffset = 1.sp

    // Dimensions dependent on the number of total bars
    val IconWidthFiveBarsSp = 18.5.sp
    val IconWidthFourBarsSp = 16.sp
    val HorizontalPaddingFiveBarsSp = 1.5.sp
    val HorizontalPaddingFourBarsSp = 2.sp
    val CosIconWidthFiveBarsSp = 15.5.sp
    val CosIconWidthFourBarsSp = 13.8.sp
    val CosHorizontalPaddingFiveBarsSp = 1.25.sp
    val CosHorizontalPaddingFourBarsSp = 1.5.sp
    val BarBaseHeightFiveBarsSp = 3.5.sp
    val BarBaseHeightFourBarsSp = 4.5.sp
}
