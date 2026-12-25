/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.statusbar.pipeline.shared.ui.cosNetworkTypeParts

/**
 * ColorOS 17 network type: a small bold label ("4G", "5G++") at the top with the up and down
 * activity chevrons under it, together as tall as the bars.
 */
@Composable
internal fun CosNetworkTypeLabel(
    networkTypeIcon: Icon.Resource?,
    ratContext: Context,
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
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier =
            Modifier.height(with(density) { IconHeightSp.toDp() })
                .padding(end = with(density) { RatLabelEndPaddingSp.toDp() })
                .semantics { description?.let { contentDescription = it } },
    ) {
        if (label != null) {
            Text(
                text = label,
                color = color,
                maxLines = 1,
                softWrap = false,
                style =
                    TextStyle(
                        fontSize = RatLabelFontSp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.02).sp,
                        lineHeight = RatLabelHeightSp,
                        platformStyle =
                            PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle =
                            LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Top,
                                trim = LineHeightStyle.Trim.Both,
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
            Stroke(
                width = stroke,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
        // Up chevron: data going out.
        val up =
            Path().apply {
                moveTo(inset, chevron - inset)
                lineTo(size.width / 2, inset)
                lineTo(size.width - inset, chevron - inset)
            }
        drawPath(up, if (activityOut) color else off, style = style)
        // Down chevron: data coming in.
        val top = size.height - chevron
        val down =
            Path().apply {
                moveTo(inset, top + inset)
                lineTo(size.width / 2, size.height - inset)
                lineTo(size.width - inset, top + inset)
            }
        drawPath(down, if (activityIn) color else off, style = style)
    }
}

private val IconHeightSp = 12.sp
private val RatLabelFontSp = 6.5.sp
private val RatLabelHeightSp = 6.sp
private val RatLabelEndPaddingSp = 1.5.sp
private val ActivityChevronWidthSp = 4.sp
private val ActivityChevronHeightSp = 2.2.sp
private val ActivityChevronGapSp = 0.6.sp
private val ActivityChevronStrokeSp = 1.sp
private const val ACTIVITY_CHEVRON_OFF_ALPHA = 0.35f

/** The ColorOS label for a RAT drawable, or null when it has no text form. */
private fun cosNetworkTypeText(
    context: Context,
    resId: Int,
): AnnotatedString? {
    val (base, sup) = cosNetworkTypeParts(context, resId) ?: return null
    return buildAnnotatedString {
        append(base)
        if (sup.isNotEmpty()) {
            pushStyle(
                SpanStyle(
                    fontSize = 0.8f.em,
                    baselineShift = BaselineShift(0.06f),
                )
            )
            append(sup)
            pop()
        }
    }
}
