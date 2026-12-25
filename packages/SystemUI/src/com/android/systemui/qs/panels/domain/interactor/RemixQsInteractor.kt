/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.domain.interactor

import com.android.settingslib.volume.domain.interactor.AudioVolumeInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.qs.panels.data.repository.RemixStyleRepository
import com.android.systemui.qs.panels.shared.model.QsMediaPlace
import com.android.systemui.qs.panels.shared.model.QsMediaTileSize
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.shared.model.QsVolumeSize
import com.android.systemui.qs.panels.ui.viewmodel.QsChipTilesViewModel
import com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractor
import com.android.systemui.statusbar.NotificationShadeWindowController
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The Remix panel to draw. */
data class RemixQsPanel(
    val look: QsStyle,
    val tweaks: QsTweaks,
    /** The Brightness tile slides brightness in the grid, so the bar above the tiles hides. */
    val brightnessInGrid: Boolean,
    /** The same for the Volume tile and the volume slider of the Dual Shade overlay. */
    val volumeInGrid: Boolean,
    /**
     * The Media tile is a player in the grid, so the media card hides. A look that puts the player
     * above or below the tiles keeps the card and leaves the tile out of the grid.
     */
    val mediaInGrid: Boolean,
)

@SysUISingleton
class RemixQsInteractor
@Inject
constructor(
    @Application scope: CoroutineScope,
    val repository: RemixStyleRepository,
    /** The tiles inside the Network card. */
    val chipTilesViewModel: QsChipTilesViewModel,
    /** The volume that the upright slider next to the player sets. */
    val audioVolumeInteractor: AudioVolumeInteractor,
    private val shadeWindowController: Lazy<NotificationShadeWindowController>,
    currentTilesInteractor: CurrentTilesInteractor,
    defaultTilesInteractor: RemixDefaultTilesInteractor,
) {
    private val specs =
        currentTilesInteractor.currentTiles
            .map { tiles -> tiles.map { it.spec.spec }.toSet() }
            .distinctUntilChanged()

    /** The Remix panel, null while another panel style is selected. */
    val panel: StateFlow<RemixQsPanel?> =
        combine(repository.isRemix, repository.remixStyle, repository.tweaks, specs) {
                isRemix,
                look,
                tweaks,
                specs ->
                if (isRemix) {
                    RemixQsPanel(
                        look = look,
                        tweaks = tweaks,
                        brightnessInGrid = QsVolumeSize.BRIGHTNESS_SPEC in specs,
                        volumeInGrid = QsVolumeSize.TILE_SPEC in specs,
                        mediaInGrid =
                            tweaks.mediaPlaceIn(look) == QsMediaPlace.GRID &&
                                QsMediaTileSize.TILE_SPEC in specs,
                    )
                } else {
                    null
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** Lets the shade have the keyboard while the tile search of the editor has the focus. */
    fun setSearchFocused(isFocused: Boolean) {
        shadeWindowController.get().setQsSearchFocused(isFocused)
    }

    init {
        defaultTilesInteractor.start()
    }
}
