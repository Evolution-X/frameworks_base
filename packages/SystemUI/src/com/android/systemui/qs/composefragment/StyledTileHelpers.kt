/*
 * Copyright (C) 2026 The PenguinOS Project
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

package com.android.systemui.qs.composefragment

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.panels.ui.viewmodel.IconProvider
import com.android.systemui.qs.panels.ui.viewmodel.TileUiState
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toIconProvider
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.shared.style.LiquidGlassGlyphs
import com.android.systemui.qs.shared.style.LiquidGlassSurface
import com.android.systemui.qs.shared.style.liquidGlassCos
import com.android.systemui.qs.shared.style.liquidGlassOn
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.res.R

private const val GlassSurfaceAlpha = 0.45f

/** The surface of a styled panel's cards: clear under the COS glass, a frost otherwise. */
@Composable
internal fun glassSurface(): Color =
    if (liquidGlassCos) Color.Transparent
    else if (liquidGlassOn) LiquidGlassSurface
    else LocalAndroidColorScheme.current.surfaceEffect1.copy(alpha = GlassSurfaceAlpha)

/** The state and icon of a tile, following the tile. */
@Composable
internal fun rememberTileState(tile: TileViewModel): Pair<TileUiState, Icon> {
    val context = LocalContext.current
    val resources = context.resources
    val state by
        produceState(
            tile.currentState.let { it.toUiState(resources) to it.toIconProvider() },
            tile,
            resources,
        ) {
            tile.state.collect { value = it.toUiState(resources) to it.toIconProvider() }
        }
    val icon = context.folderIcon(state.second)
    return state.first to if (liquidGlassOn) LiquidGlassGlyphs.swap(tile.spec.spec, icon) else icon
}

internal fun Context.folderIcon(icon: IconProvider): Icon {
    return icon.icon?.let {
        if (it is QSTileImpl.ResourceIcon) {
            Icon.Resource(it.resId, null)
        } else {
            Icon.Loaded(it.getDrawable(this), null)
        }
    } ?: Icon.Resource(R.drawable.ic_error_outline, null)
}

/** Toggles a toggle tile; any other tile does its own click. */
internal fun TileViewModel.primaryAction(uiState: TileUiState) {
    if (uiState.handlesToggleClick) toggleClick() else mainClick(null)
}

/** The long-press: a dual target tile opens its dialog, any other tile its settings page. */
internal fun TileViewModel.detailsOrSettings(uiState: TileUiState) {
    if (uiState.handlesToggleClick) mainClick(null) else settingsClick(null)
}

/** The height of a module that spans [rows] rows of tiles. */
@Composable
internal fun qsModuleHeight(rows: Int): Dp {
    val tile = dimensionResource(id = R.dimen.common_tile_default_tile_height)
    val gap = dimensionResource(id = R.dimen.qs_tile_margin_vertical)
    return tile * rows + gap * (rows - 1)
}
