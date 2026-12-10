/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_PADDING
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_PADDING_MAX
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_SIDE_MARGIN
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_SIDE_MARGIN_DEFAULT
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_SIDE_MARGIN_MAX
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_TOP_OFFSET
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_TOP_OFFSET_MAX
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.CARD_TOP_OFFSET_MIN
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.COVER_CUTOUT
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.observeDynamicIslandInt
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandInt

/** Where opened island cards sit and how much room they leave, from the island settings. */
data class IslandCardLayout(
    val coverCutout: Boolean = false,
    val topOffset: Dp = 0.dp,
    val sideMargin: Dp = CARD_SIDE_MARGIN_DEFAULT.dp,
    val padding: Dp = 0.dp,
)

/** Extra padding inside island cards; provided by the island popup. */
val LocalIslandCardPadding = compositionLocalOf { 0.dp }

@Composable
fun rememberIslandCardLayout(): IslandCardLayout {
    val cover by rememberIslandInt(COVER_CUTOUT, 0)
    val top by rememberIslandInt(CARD_TOP_OFFSET, 0)
    val side by rememberIslandInt(CARD_SIDE_MARGIN, CARD_SIDE_MARGIN_DEFAULT)
    val padding by rememberIslandInt(CARD_PADDING, 0)
    return IslandCardLayout(
        coverCutout = cover != 0,
        topOffset = top.coerceIn(CARD_TOP_OFFSET_MIN, CARD_TOP_OFFSET_MAX).dp,
        sideMargin = side.coerceIn(0, CARD_SIDE_MARGIN_MAX).dp,
        padding = padding.coerceIn(0, CARD_PADDING_MAX).dp,
    )
}

@Composable
internal fun rememberIslandInt(key: String, default: Int) =
    LocalContext.current.let { context ->
        remember(context, key) { observeDynamicIslandInt(context, key, default) }
            .collectAsState(
                initial = remember(context, key) {
                    context.contentResolver.readDynamicIslandInt(key, default)
                }
            )
    }
