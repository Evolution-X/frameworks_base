/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.ui.composable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.brightness.ui.compose.BrightnessSliderContainer
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.media.remedia.ui.compose.Media
import com.android.systemui.media.remedia.ui.compose.MediaPresentationStyle
import com.android.systemui.qs.panels.shared.model.QsMediaPlace
import com.android.systemui.qs.panels.shared.model.QsMediaTileSize
import com.android.systemui.qs.panels.ui.compose.EditMode
import com.android.systemui.qs.panels.ui.compose.LocalQsEditPreview
import com.android.systemui.qs.panels.ui.compose.LocalQsPreviewTiles
import com.android.systemui.qs.panels.ui.compose.LocalRemixQsInteractor
import com.android.systemui.qs.panels.ui.compose.LocalRemixQsPanel
import com.android.systemui.qs.panels.ui.compose.QsCirclesMediaRow
import com.android.systemui.qs.panels.ui.compose.QsPreviewCover
import com.android.systemui.qs.panels.ui.compose.TileGrid
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsBrightness
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsSearchFocus
import com.android.systemui.qs.panels.ui.compose.remixSliderPlace
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import com.android.systemui.res.R
import com.android.systemui.user.useraware.ui.compose.SelectedUserAwareInputConnection

/**
 * The tile editor. With the Remix style it is the panel itself, which is drawn again over the
 * customizer to show its changes.
 */
@Composable
fun ContentScope.QsEditMode(
    containerViewModel: QuickSettingsContainerViewModel,
    modifier: Modifier = Modifier,
    isDualShade: Boolean = false,
) {
    val interactor = LocalRemixQsInteractor.current
    if (LocalRemixQsPanel.current == null || interactor == null) {
        EditMode(containerViewModel.editModeViewModel, modifier)
        return
    }

    val userId by interactor.chipTilesViewModel.userId.collectAsStateWithLifecycle()
    val onSearchFocus = remember(interactor) { interactor::setSearchFocused }
    // The shade gives the keyboard back also when the editor goes away while typing.
    DisposableEffect(interactor) { onDispose { interactor.setSearchFocused(false) } }
    val preview: @Composable () -> Unit =
        remember(this, containerViewModel, isDualShade) {
            @Composable { RemixPanelPreview(containerViewModel, isDualShade) }
        }
    CompositionLocalProvider(
        LocalQsEditPreview provides preview,
        LocalQsSearchFocus provides onSearchFocus,
    ) {
        SelectedUserAwareInputConnection(userId) {
            EditMode(containerViewModel.editModeViewModel, modifier)
        }
    }
}

/** The open panel for the editor: a tap on a tile picks it, and the sliders do nothing. */
@Composable
private fun ContentScope.RemixPanelPreview(
    viewModel: QuickSettingsContainerViewModel,
    isDualShade: Boolean,
) {
    val remix = LocalRemixQsPanel.current ?: return
    val slider =
        remixSliderPlace(
            isSupported = viewModel.isBrightnessSliderSupportedOnDisplay,
            isVisible = viewModel.isBrightnessSliderVisible,
            isAtBottom = viewModel.isBrightnessSliderAtBottom,
        )
    val showMedia = viewModel.showMedia && !remix.mediaInGrid
    val slidersByMedia = !isDualShade && remixSlidersByMedia(showMedia)
    val isMediaAbove = remix.tweaks.mediaPlaceIn(remix.look) == QsMediaPlace.ABOVE

    val brightness: @Composable () -> Unit = {
        if (slider.isVisible && !slidersByMedia) {
            QsPreviewCover {
                BrightnessSliderContainer(
                    viewModel.brightnessSliderViewModel,
                    containerColors =
                        ContainerColors(Color.Transparent, ContainerColors.defaultContainerColor),
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(vertical = dimensionResource(R.dimen.qs_brightness_margin_top)),
                )
            }
        }
    }
    val media: @Composable () -> Unit = {
        if (showMedia) {
            val card: @Composable () -> Unit = {
                Media(
                    viewModelFactory = viewModel.mediaViewModelFactory,
                    presentationStyle =
                        if (isDualShade) MediaPresentationStyle.Compact
                        else MediaPresentationStyle.Default,
                    behavior = QuickSettingsContainerViewModel.mediaUiBehavior,
                    onDismissed = {},
                    location = Media.Location.QS,
                )
            }
            val preview = LocalQsPreviewTiles.current
            QsPreviewCover(
                onTap = { preview?.onTap(TileSpec.create(QsMediaTileSize.TILE_SPEC)) }
            ) {
                if (slidersByMedia) {
                    RemixMediaRow(
                        media = card,
                        brightness =
                            viewModel.brightnessSliderViewModel.takeIf { slider.isVisible },
                    )
                } else {
                    card()
                }
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(QuickSettingsShade.Dimensions.VerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (!slider.isAtBottom) brightness()
        if (isMediaAbove) media()
        CompositionLocalProvider(LocalQsBrightness provides viewModel.brightnessSliderViewModel) {
            TileGrid(
                viewModel.tileGridViewModel,
                modifier = Modifier.fillMaxWidth(),
                listening = { false },
            )
        }
        if (slider.isAtBottom) brightness()
        if (!isMediaAbove) media()
    }
}

/** Whether the Remix panel has upright sliders next to the player, when that [canShow]. */
@Composable
internal fun remixSlidersByMedia(canShow: Boolean): Boolean {
    val remix = LocalRemixQsPanel.current ?: return false
    return canShow && remix.tweaks.slidersByMediaIn(remix.look)
}

/** The player with upright sliders beside it: [brightness], and volume unless it is a tile. */
@Composable
internal fun RemixMediaRow(media: @Composable () -> Unit, brightness: BrightnessSliderViewModel?) {
    val volumeInGrid = LocalRemixQsPanel.current?.volumeInGrid == true
    QsCirclesMediaRow(
        media = media,
        brightness = brightness,
        volume = LocalRemixQsInteractor.current?.audioVolumeInteractor.takeIf { !volumeInGrid },
    )
}
