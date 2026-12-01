/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.cosTileLottie
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent

/**
 * The icon of a tile of the modular panel. A style with [ModularQsLook.tileClips] plays the clip of
 * the tile [spec] when [active] changes, everything else shows what [iconProvider] has.
 */
@Composable
internal fun ModularTileIcon(
    spec: String?,
    active: Boolean,
    iconProvider: Context.() -> Icon,
    color: Color,
    size: @Composable () -> Dp,
    modifier: Modifier = Modifier,
) {
    val drawn =
        LocalModularQsLook.current.tileClips &&
            cosTileLottie(
                spec = spec,
                active = active,
                color = color,
                offColor = MaterialTheme.colorScheme.onSurface,
                size = size(),
                modifier = modifier,
            )
    if (!drawn) {
        SmallTileContent(
            iconProvider = iconProvider,
            color = color,
            size = size,
            modifier = modifier,
        )
    }
}
