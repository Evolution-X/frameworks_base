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
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.android.systemui.common.ui.compose.load
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.rememberCosFeature
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.Flags
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.mobile.ui.model.DualSim
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.BarBaseHeightFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.BarBaseHeightFourBarsSp
import com.android.systemui.statusbar.connectivity.ThemeIconController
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
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconPaddingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconSpacingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconWidthFiveBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.IconWidthFourBarsSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RatIndicatorPaddingSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RoamingIconHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RoamingIconPaddingTopSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.SecondaryBarHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RatLabelFontSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RatLabelHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ActivityChevronWidthSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ActivityChevronHeightSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ActivityChevronGapSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.ActivityChevronStrokeSp
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StackedMobileIconDimensions.RatLabelEndPaddingSp
import kotlin.math.max

/**
 * The dual sim icon that shows both connections stacked vertically with the active connection on
 * top
 */
@Composable
fun StackedMobileIcon(viewModel: StackedMobileIconViewModel, modifier: Modifier = Modifier) {
    val dualSim = viewModel.dualSim ?: return

    val contentColor = LocalContentColor.current
    // The refreshed status bar container supplies the spacing between icon groups, just like it
    // does for the non-stacked legacy mobile views, so the row itself needs no outer padding.
    val padding =
        if (Flags.statusIconsInComposeRefresh()) {
            0.dp
        } else {
            with(LocalDensity.current) { IconPaddingSp.toDp() }
        }
    val horizontalArrangement = with(LocalDensity.current) { spacedBy(IconSpacingSp.toDp()) }

    Row(
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(horizontal = padding),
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

        if (rememberCosFeature(CosFeature.MobileIcons)) {
            CosNetworkTypeLabel(
                networkTypeIcon = viewModel.networkTypeIcon,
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
                CompositionLocalProvider(LocalContext provides ratContext) {
                    val height = with(LocalDensity.current) { IconHeightSp.toDp() }
                    val paddingEnd = with(LocalDensity.current) { RatIndicatorPaddingSp.toDp() }
                    Image(
                        painter = painterResource(it.resId),
                        contentDescription = it.contentDescription?.load(),
                        modifier = Modifier.height(height).padding(end = paddingEnd),
                        colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
                        contentScale = ContentScale.FillHeight,
                    )
                }
            }
        }

        StackedMobileIcon(
            viewModel = dualSim,
            color = contentColor,
            contentDescription = viewModel.contentDescription,
        )

        if (viewModel.isRoamingVisible) {
            val height = with(LocalDensity.current) { RoamingIconHeightSp.toDp() }
            val paddingTop = with(LocalDensity.current) { RoamingIconPaddingTopSp.toDp() }
            Image(
                painter = painterResource(R.drawable.stat_sys_roaming_updated),
                contentDescription = stringResource(R.string.data_connection_roaming),
                modifier = Modifier.height(height).offset(y = paddingTop),
                colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
                contentScale = ContentScale.FillHeight,
            )
        }
    }
}

@Composable
private fun StackedMobileIcon(
    viewModel: DualSim,
    color: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val themeVer = ThemeIconController.themeVersion.collectAsStateWithLifecycle()
    val hasThemedSignal = remember(themeVer.value) {
        ThemeIconController.hasThemedSignalIcons(context)
    }
    if (hasThemedSignal) {
        StackedMobileIconOverlay(viewModel, color, contentDescription, themeVer.value, modifier)
    } else {
        StackedMobileIconCanvas(viewModel, color, contentDescription, modifier)
    }
}

@Composable
private fun StackedMobileIconOverlay(
    viewModel: DualSim,
    color: Color,
    contentDescription: String?,
    themeVersion: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val iconHeight = with(density) { IconHeightSp.toDp() }
    val paddingTop = with(density) { RoamingIconPaddingTopSp.toDp() }

    val primaryDrawable = remember(viewModel.primary.level, viewModel.primary.numberOfLevels, themeVersion) {
        ThemeIconController.getThemedSignalIcon(
            context, viewModel.primary.level, viewModel.primary.numberOfLevels
        )
    }
    val secondaryDrawable = remember(viewModel.secondary.level, viewModel.secondary.numberOfLevels, themeVersion) {
        ThemeIconController.getThemedSignalIcon(
            context, viewModel.secondary.level, viewModel.secondary.numberOfLevels
        )
    }

    if (primaryDrawable == null) {
        StackedMobileIconCanvas(viewModel, color, contentDescription, modifier)
        return
    }

    val spacing = with(density) { spacedBy(IconSpacingSp.toDp()) }

    Row(
        horizontalArrangement = spacing,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(top = paddingTop),
    ) {
        Image(
            painter = rememberDrawablePainter(primaryDrawable),
            contentDescription = contentDescription,
            modifier = Modifier.height(iconHeight),
            colorFilter = ColorFilter.tint(color, BlendMode.SrcIn),
            contentScale = ContentScale.FillHeight,
        )
        Image(
            painter = rememberDrawablePainter(secondaryDrawable),
            contentDescription = null,
            modifier = Modifier.height(iconHeight),
            colorFilter = ColorFilter.tint(color, BlendMode.SrcIn),
            contentScale = ContentScale.FillHeight,
        )
    }
}

@Composable
private fun StackedMobileIconCanvas(
    viewModel: DualSim,
    color: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    // Removing 1 to get the real number of bars
    val numberOfBars = max(viewModel.primary.numberOfLevels, viewModel.secondary.numberOfLevels) - 1
    val cos = rememberCosFeature(CosFeature.MobileIcons)
    val dimensions =
        if (cos) {
            if (numberOfBars == 5) CosFiveBarsDimensions else CosFourBarsDimensions
        } else {
            if (numberOfBars == 5) FiveBarsDimensions else FourBarsDimensions
        }
    val iconSize =
        with(LocalDensity.current) { dimensions.totalWidth.toDp() to IconHeightSp.toDp() }

    Canvas(
        modifier
            .width(iconSize.first)
            .height(iconSize.second)
            .semantics { contentDescription?.let { this.contentDescription = it } }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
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

// The ColorOS bars take their heights from their width, see StackedMobileIconCanvas.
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
    val IconPaddingSp = 4.sp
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

    // Dimensions dependant on the number of total bars
    val IconWidthFiveBarsSp = 18.5.sp
    val IconWidthFourBarsSp = 16.sp
    val HorizontalPaddingFiveBarsSp = 1.5.sp
    val HorizontalPaddingFourBarsSp = 2.sp
    val CosIconWidthFiveBarsSp = 15.5.sp
    val CosIconWidthFourBarsSp = 13.8.sp
    val CosHorizontalPaddingFiveBarsSp = 1.25.sp
    val CosHorizontalPaddingFourBarsSp = 1.5.sp

    // ColorOS-style network type label
    val RatLabelFontSp = 6.5.sp
    val RatLabelHeightSp = 6.sp
    val ActivityChevronWidthSp = 4.sp
    val ActivityChevronHeightSp = 2.2.sp
    val ActivityChevronGapSp = 0.6.sp
    val ActivityChevronStrokeSp = 1.sp
    val RatLabelEndPaddingSp = 1.5.sp
    val BarBaseHeightFiveBarsSp = 3.5.sp
    val BarBaseHeightFourBarsSp = 4.5.sp
}

/**
 * ColorOS 17 network type: a small bold label ("4G", "5G++") at the top with the up and down
 * activity chevrons under it, together as tall as the bars.
 */
@Composable
internal fun CosNetworkTypeLabel(
    networkTypeIcon: com.android.systemui.common.shared.model.Icon.Resource?,
    ratContext: android.content.Context,
    activityVisible: Boolean,
    activityIn: Boolean,
    activityOut: Boolean,
    color: Color,
) {
    if (networkTypeIcon == null && !activityVisible) return
    val density = LocalDensity.current
    val label =
        remember(networkTypeIcon?.resId, ratContext) {
            networkTypeIcon?.let { cosNetworkTypeText(ratContext, it.resId) }
        }
    val description = networkTypeIcon?.contentDescription?.load()
    androidx.compose.foundation.layout.Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        modifier =
            Modifier.height(with(density) { IconHeightSp.toDp() })
                .padding(end = with(density) { RatLabelEndPaddingSp.toDp() })
                .semantics { description?.let { contentDescription = it } },
    ) {
        if (label != null) {
            androidx.compose.material3.Text(
                text = label,
                color = color,
                maxLines = 1,
                softWrap = false,
                style =
                    androidx.compose.ui.text.TextStyle(
                        fontSize = RatLabelFontSp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        letterSpacing = (-0.02).sp,
                        lineHeight = RatLabelHeightSp,
                        platformStyle =
                            androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle =
                            androidx.compose.ui.text.style.LineHeightStyle(
                                alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Top,
                                trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                            ),
                    ),
            )
        } else if (networkTypeIcon != null) {
            // Unknown network type: keep the stock drawable, at label height.
            CompositionLocalProvider(LocalContext provides ratContext) {
                Image(
                    painter = painterResource(networkTypeIcon.resId),
                    contentDescription = null,
                    modifier = Modifier.height(with(density) { RatLabelHeightSp.toDp() }),
                    colorFilter = ColorFilter.tint(color, BlendMode.SrcIn),
                    contentScale = ContentScale.FillHeight,
                )
            }
        }
        if (activityVisible) {
            ActivityChevrons(activityIn = activityIn, activityOut = activityOut, color = color)
        }
    }
}

@Composable
private fun ActivityChevrons(activityIn: Boolean, activityOut: Boolean, color: Color) {
    val density = LocalDensity.current
    val width = with(density) { ActivityChevronWidthSp.toDp() }
    val height =
        with(density) {
            (ActivityChevronHeightSp.toPx() * 2 + ActivityChevronGapSp.toPx()).toDp()
        }
    Canvas(Modifier.width(width).height(height)) {
        val stroke = ActivityChevronStrokeSp.toPx()
        val chevron = ActivityChevronHeightSp.toPx()
        val inset = stroke / 2
        val off = color.copy(alpha = ACTIVITY_CHEVRON_OFF_ALPHA)
        val style =
            androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            )
        // Up chevron: data going out.
        val up =
            androidx.compose.ui.graphics.Path().apply {
                moveTo(inset, chevron - inset)
                lineTo(size.width / 2, inset)
                lineTo(size.width - inset, chevron - inset)
            }
        drawPath(up, if (activityOut) color else off, style = style)
        // Down chevron: data coming in.
        val top = size.height - chevron
        val down =
            androidx.compose.ui.graphics.Path().apply {
                moveTo(inset, top + inset)
                lineTo(size.width / 2, size.height - inset)
                lineTo(size.width - inset, top + inset)
            }
        drawPath(down, if (activityIn) color else off, style = style)
    }
}

private const val ACTIVITY_CHEVRON_OFF_ALPHA = 0.35f

/** The ColorOS label for a RAT drawable, or null when it has no text form. */
private fun cosNetworkTypeText(
    context: android.content.Context,
    resId: Int,
): androidx.compose.ui.text.AnnotatedString? {
    val (base, sup) =
        com.android.systemui.statusbar.pipeline.shared.ui.cosNetworkTypeParts(context, resId)
            ?: return null
    return androidx.compose.ui.text.buildAnnotatedString {
        append(base)
        if (sup.isNotEmpty()) {
            pushStyle(
                androidx.compose.ui.text.SpanStyle(
                    fontSize = 0.8f.em,
                    baselineShift = androidx.compose.ui.text.style.BaselineShift(0.06f),
                )
            )
            append(sup)
            pop()
        }
    }
}
