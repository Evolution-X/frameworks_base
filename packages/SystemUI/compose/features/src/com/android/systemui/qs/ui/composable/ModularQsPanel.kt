/*
 * Copyright (C) 2026 The YugenAOSP Project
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

package com.android.systemui.qs.ui.composable

import android.media.AudioManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.android.compose.animation.scene.ContentScope
import com.android.compose.lifecycle.LaunchedEffectWithLifecycle
import com.android.settingslib.volume.shared.model.AudioStream
import com.android.systemui.bluetooth.connecteddevices.ConnectedBluetoothDevicesInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.panels.data.repository.AxQsSettingsRepository
import com.android.systemui.qs.panels.domain.interactor.EditTilesResetInteractor
import com.android.systemui.qs.panels.domain.interactor.RemixQsInteractor
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.qs.panels.ui.compose.AxQsControlPreview
import com.android.systemui.qs.panels.ui.compose.AxQsMixedGrid
import com.android.systemui.qs.panels.ui.compose.LocalConnectedBluetoothDevices
import com.android.systemui.qs.panels.ui.compose.ModularQsTheme
import com.android.systemui.qs.panels.ui.edit.AxQsEditUi
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.tiles.ringer.LocalRingerSliderViewModel
import com.android.systemui.qs.tiles.ringer.RingerSliderViewModel
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What the modular panel needs beyond the view models of the scene or overlay that shows it. */
class ModularQsPanel
internal constructor(
    val axQsViewModel: AxQsViewModel,
    val axMediaViewModel: AxMediaViewModel,
    val toolbarViewModel: ToolbarViewModel,
    val volumeSliderViewModel: AudioStreamSliderViewModel,
    val ringerSliderViewModel: RingerSliderViewModel,
    val editTilesResetInteractor: EditTilesResetInteractor,
    val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    val bluetoothDevicesInteractor: ConnectedBluetoothDevicesInteractor,
)

/** Creates the modular panel. Nothing of it is created while the AOSP panel is used. */
@SysUISingleton
class ModularQsPanelFactory
@Inject
constructor(
    settingsRepository: AxQsSettingsRepository,
    private val axQsViewModelFactory: AxQsViewModel.Factory,
    private val axMediaViewModel: Provider<AxMediaViewModel>,
    private val toolbarViewModelFactory: ToolbarViewModel.Factory,
    private val volumeSliderViewModelFactory: AudioStreamSliderViewModel.Factory,
    private val ringerSliderViewModel: Provider<RingerSliderViewModel>,
    private val editTilesResetInteractor: Provider<EditTilesResetInteractor>,
    private val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    private val bluetoothDevicesInteractor: Provider<ConnectedBluetoothDevicesInteractor>,
    /** The Remix style, which the AOSP panel draws. */
    val remixQsInteractor: RemixQsInteractor,
) {
    val style: StateFlow<ModularQsStyle?> = settingsRepository.style

    // Shared by the scenes and overlays, so that they agree on what was dismissed.
    private val mediaViewModel by lazy { axMediaViewModel.get() }

    internal fun create(style: ModularQsStyle, coroutineScope: CoroutineScope): ModularQsPanel {
        return ModularQsPanel(
            axQsViewModel = axQsViewModelFactory.create(style),
            axMediaViewModel = mediaViewModel,
            toolbarViewModel = toolbarViewModelFactory.create(),
            volumeSliderViewModel =
                volumeSliderViewModelFactory.create(
                    AudioStreamSliderViewModel.FactoryAudioStreamWrapper(
                        AudioStream(AudioManager.STREAM_MUSIC)
                    ),
                    coroutineScope,
                ),
            ringerSliderViewModel = ringerSliderViewModel.get(),
            editTilesResetInteractor = editTilesResetInteractor.get(),
            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
            bluetoothDevicesInteractor = bluetoothDevicesInteractor.get(),
        )
    }
}

/** The modular panel to show in place of the AOSP one, null while that one is used. */
@Composable
fun rememberModularQsPanel(factory: ModularQsPanelFactory): ModularQsPanel? {
    // Followed also while nothing is visible, so that the panel is there when the shade opens.
    val style by factory.style.collectAsState()
    return style?.let { style ->
        key(style) {
            val coroutineScope = rememberCoroutineScope()
            val panel =
                remember(factory, coroutineScope) { factory.create(style, coroutineScope) }
            LaunchedEffectWithLifecycle(panel) {
                coroutineScope {
                    launch { panel.axQsViewModel.activate() }
                    launch { panel.toolbarViewModel.activate() }
                }
            }
            panel
        }
    }
}

/**
 * The grid of the modular panel, as high as its content.
 *
 * @param compact whether these are the rows above the notifications of the combined shade
 * @param inset the space that the host already leaves at each side
 */
@Composable
fun ContentScope.ModularQsGrid(
    panel: ModularQsPanel,
    containerViewModel: QuickSettingsContainerViewModel,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    inset: Dp = 0.dp,
) {
    // The scenes are always composed, so the tiles have to be told when they are visible.
    var listening by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        listening = true
        onStopOrDispose { listening = false }
    }
    ModularQsLocals(panel) {
        Box(modifier.fillMaxWidth()) {
            GridAnchor()
            AxQsMixedGrid(
                tiles = containerViewModel.tileGridViewModel.tileViewModels,
                toolbarViewModel = panel.toolbarViewModel,
                axQsViewModel = panel.axQsViewModel,
                mediaViewModel = panel.axMediaViewModel,
                mediaViewModelFactory = containerViewModel.mediaViewModelFactory,
                tileHapticsViewModelFactory = panel.tileHapticsViewModelFactory,
                detailsViewModel = containerViewModel.detailsViewModel,
                brightnessSliderViewModel = containerViewModel.brightnessSliderViewModel,
                volumeSliderViewModel = panel.volumeSliderViewModel,
                compact = compact,
                listening = { listening },
                inset = inset,
                modifier =
                    if (compact) Modifier else Modifier.element(Elements.QuickSettingsContent),
            )
        }
    }
}

@Composable
fun ModularQsEdit(
    panel: ModularQsPanel,
    containerViewModel: QuickSettingsContainerViewModel,
    modifier: Modifier = Modifier,
) {
    // The dark grey palette has white labels in both themes, which the cards of the editor don't
    // suit in the light one.
    val palette =
        panel.axQsViewModel.nothingPalette.takeUnless {
            it == NothingQsPalette.CLASSIC && !isSystemInDarkTheme()
        } ?: NothingQsPalette.TRANSLUCENT
    ModularQsLocals(panel, palette) {
        AxQsEditUi(
            editModeViewModel = containerViewModel.editModeViewModel,
            axQsViewModel = panel.axQsViewModel,
            controlPreview = { control, span, columns, style ->
                AxQsControlPreview(
                    control = control,
                    span = span,
                    maxColumns = columns,
                    verticalSliderStyle = style,
                    brightnessViewModel = containerViewModel.brightnessSliderViewModel,
                    volumeViewModel = panel.volumeSliderViewModel,
                    mediaViewModel = panel.axMediaViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            },
            animateItemBounds = true,
            onResetTiles = { panel.editTilesResetInteractor.reset() },
            modifier = modifier,
        )
    }
}

@Composable
private fun ModularQsLocals(
    panel: ModularQsPanel,
    nothingPalette: NothingQsPalette = panel.axQsViewModel.nothingPalette,
    content: @Composable () -> Unit,
) {
    QuickSettingsTheme {
        ModularQsTheme(
            style = panel.axQsViewModel.style,
            nothingPalette = nothingPalette,
            colorOsArtFill = panel.axQsViewModel.colorOsArtFill,
        ) {
            CompositionLocalProvider(
                LocalRingerSliderViewModel provides panel.ringerSliderViewModel,
                LocalConnectedBluetoothDevices provides panel.bluetoothDevicesInteractor.devices,
                content = content,
            )
        }
    }
}
