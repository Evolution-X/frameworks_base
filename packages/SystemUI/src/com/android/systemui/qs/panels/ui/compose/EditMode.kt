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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.qs.composefragment.ColorOSEditor
import com.android.systemui.qs.composefragment.HarmonyEditor
import com.android.systemui.qs.composefragment.OneUiEditor
import com.android.systemui.qs.composefragment.RemixEditor
import com.android.systemui.qs.composefragment.myUiPinnedSpecs
import com.android.systemui.qs.composefragment.oneUiPinnedSpecs
import com.android.systemui.qs.panels.shared.model.QsPanelStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalColorOSQsStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsPanelStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalRemixQsStyle
import com.android.systemui.qs.panels.ui.viewmodel.AvailableEditActions.REMOVE
import com.android.systemui.qs.panels.ui.viewmodel.EditModeViewModel
import com.android.systemui.qs.pipeline.shared.TileSpec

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
    val allTiles by viewModel.tiles.collectAsStateWithLifecycle(emptyList())
    // The MyUI and One UI panels place some tiles by themselves, in cards and controls the panel
    // is built around, so those stay in the panel: the editor can move them but not remove them,
    // as the Harmony editor leaves its pinned cards alone.
    val style = LocalQsPanelStyle.current
    val pinned =
        remember(allTiles, style) {
            val present = allTiles.filter { it.isCurrent }.map { it.tileSpec.spec }
            when (style) {
                QsPanelStyle.MYUI -> myUiPinnedSpecs(present)
                QsPanelStyle.ONEUI -> oneUiPinnedSpecs(present)
                else -> emptySet()
            }
        }
    val tiles =
        remember(allTiles, pinned) {
            if (pinned.isEmpty()) {
                allTiles
            } else {
                allTiles.map {
                    if (it.tileSpec.spec in pinned) {
                        it.copy(availableEditActions = it.availableEditActions - REMOVE)
                    } else {
                        it
                    }
                }
            }
        }
    val removeTile: (TileSpec) -> Unit = { if (it.spec !in pinned) viewModel.removeTile(it) }
    val setTiles: (List<TileSpec>) -> Unit = { specs ->
        // Keep the pinned tiles if a move would drop them, at the end, where the panel does not
        // mind them.
        val kept = specs.map { it.spec }.toSet()
        viewModel.setTiles(specs + allTiles.filter {
            it.isCurrent && it.tileSpec.spec in pinned && it.tileSpec.spec !in kept
        }.map { it.tileSpec })
    }

    BackHandler { viewModel.stopEditing() }

    DisposableEffect(Unit) { onDispose { viewModel.stopEditing() } }

    Column(modifier) {
        gridLayout.EditTileGrid(
            tiles,
            Modifier,
            viewModel::addTile,
            removeTile,
            setTiles,
            viewModel::stopEditing,
        )
    }
}
