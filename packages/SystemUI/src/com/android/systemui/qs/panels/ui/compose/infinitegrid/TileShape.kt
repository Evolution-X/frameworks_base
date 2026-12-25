/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.ActiveTileCornerRadius
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.InactiveTileCornerRadius

private const val SHAPE_ROUNDED = 1
private const val SHAPE_ROUNDED_SQUARE = 2
private const val SHAPE_SQUARE = 3
/** Small tiles are a circle instead of filling their cell. The others are rounded. */
internal const val SHAPE_CIRCLE = 4

/** The shape the user picked for the tiles, [Settings.System.QS_TILE_SHAPE]. */
@Composable
internal fun rememberTileShapeMode(): Int {
    val context = LocalContext.current
    val resolver = context.contentResolver

    fun read(): Int =
        Settings.System.getIntForUser(
            resolver,
            Settings.System.QS_TILE_SHAPE,
            0,
            UserHandle.USER_CURRENT,
        )

    var mode by remember(resolver) { mutableIntStateOf(read()) }
    DisposableEffect(resolver) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    mode = read()
                }
            }
        resolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.QS_TILE_SHAPE),
            false,
            observer,
            UserHandle.USER_ALL,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return mode
}

/** The corner radius of the shape [mode], or [default] when it follows the state of the tile. */
@Composable
internal fun tileCornerRadius(mode: Int, default: Dp): Dp =
    when (mode) {
        SHAPE_ROUNDED,
        SHAPE_CIRCLE -> InactiveTileCornerRadius
        SHAPE_ROUNDED_SQUARE -> ActiveTileCornerRadius
        SHAPE_SQUARE -> 0.dp
        else -> default
    }
