/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.viewmodel

import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractor
import com.android.systemui.qs.pipeline.domain.model.TileModel
import com.android.systemui.qs.pipeline.shared.TileSpec
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@SysUISingleton
class QsChipTilesViewModel
@Inject
constructor(
    private val currentTilesInteractor: CurrentTilesInteractor,
    val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
) {
    val currentTiles: StateFlow<List<TileModel>> = currentTilesInteractor.currentTiles

    val userId: StateFlow<Int> = currentTilesInteractor.userId

    private class Held(val tile: QSTile?, val viewModel: TileViewModel?) {
        var users = 0
    }

    private val held = HashMap<Pair<TileSpec, Int>, Held>()

    fun hold(spec: TileSpec, user: Int): TileViewModel? {
        val entry = held.getOrPut(spec to user) { create(spec) }
        entry.users++
        return entry.viewModel
    }

    fun drop(spec: TileSpec, user: Int) {
        val key = spec to user
        val entry = held[key] ?: return
        entry.users--
        if (entry.users == 0) {
            held.remove(key)
            entry.tile?.destroy()
        }
    }

    private fun create(spec: TileSpec): Held {
        val tile = currentTilesInteractor.createTileSync(spec) ?: return Held(null, null)
        if (!tile.isAvailable) {
            tile.destroy()
            return Held(null, null)
        }
        return Held(tile, TileViewModel(tile, spec, Expandable.empty()))
    }
}
