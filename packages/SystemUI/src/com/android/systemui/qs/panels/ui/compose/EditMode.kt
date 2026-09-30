/*
 * Copyright (C) 2024 The Android Open Source Project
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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.qs.composefragment.ColorOSEditor
import com.android.systemui.qs.composefragment.HarmonyEditor
import com.android.systemui.qs.composefragment.OneUiEditor
import com.android.systemui.qs.composefragment.RemixEditor
import com.android.systemui.qs.panels.shared.model.QsPanelStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalColorOSQsStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsPanelStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalRemixQsStyle
import com.android.systemui.qs.panels.ui.viewmodel.EditModeViewModel

@Composable
fun EditMode(viewModel: EditModeViewModel, modifier: Modifier = Modifier) {
    // The ColorOS panel has its own editor, the other styles keep the stock one unless noted.
    if (LocalColorOSQsStyle.current) {
        ColorOSEditor(viewModel, modifier)
        return
    }
    // The Remix panel has an editor of its own too, with the customizer under the tiles.
    if (LocalRemixQsStyle.current) {
        RemixEditor(viewModel, modifier)
        return
    }

    // The One UI panel edits its round toggles in an editor of its own, which leads to the stock
    // one for the rest of the tiles.
    if (LocalQsPanelStyle.current == QsPanelStyle.ONEUI) {
        OneUiEditor(viewModel, stockEditor = { StockEditMode(viewModel, modifier) }, modifier = modifier)
        return
    }
    // So does the Harmony panel, with its round toggles in one card. MyUI keeps the stock editor.
    if (LocalQsPanelStyle.current == QsPanelStyle.HARMONY) {
        HarmonyEditor(viewModel, modifier)
        return
    }

    StockEditMode(viewModel, modifier)
}

@Composable
private fun StockEditMode(viewModel: EditModeViewModel, modifier: Modifier) {
    val gridLayout by viewModel.gridLayout.collectAsStateWithLifecycle()
    val tiles by viewModel.tiles.collectAsStateWithLifecycle(emptyList())

    BackHandler { viewModel.stopEditing() }

    DisposableEffect(Unit) { onDispose { viewModel.stopEditing() } }

    Column(modifier) {
        gridLayout.EditTileGrid(
            tiles,
            Modifier,
            viewModel::addTile,
            viewModel::removeTile,
            viewModel::setTiles,
            viewModel::stopEditing,
        )
    }
}
