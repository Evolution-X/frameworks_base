/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

private val CosGlassFill = Color(0x73202020)
private val CosGlassEdge = Color(0x33FFFFFF)

/** A translucent dark pane with a thin light edge, for the ColorOS controls. */
fun Modifier.cosGlass(shape: Shape): Modifier =
    clip(shape).background(CosGlassFill).border(1.dp, CosGlassEdge, shape)
