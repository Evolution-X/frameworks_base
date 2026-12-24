/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.flashlight.ui.viewmodel

import androidx.compose.runtime.getValue
import android.content.Context
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.flashlight.domain.interactor.FlashlightInteractor
import com.android.systemui.flashlight.shared.model.FlashlightModel
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.statusbar.quickactions.flashlight.shared.model.FlashlightPopupModel
import com.android.systemui.statusbar.quickactions.popups.ui.viewmodel.StatusBarPopupChipViewModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.ChipContent
import com.android.systemui.statusbar.quickactions.popups.shared.model.ChipIcon
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupContentModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine

/** ViewModel backing the flashlight page inside the dynamic island. */
class FlashlightPopupChipViewModel
@AssistedInject
constructor(
    @Application private val context: Context,
    private val flashlightController: FlashlightController,
    private val flashlightInteractor: FlashlightInteractor,
    private val hapticsViewModelFactory: SliderHapticsViewModel.Factory,
) : StatusBarPopupChipViewModel, HydratedActivatable() {

    private var callbackScope: ProducerScope<FlashlightState>? = null

    private val flashlightListener =
        object : FlashlightController.FlashlightListener {
            override fun onFlashlightChanged(enabled: Boolean) {
                callbackScope?.trySend(readFlashlightState(enabled = enabled))
            }

            override fun onFlashlightError() {
                callbackScope?.trySend(readFlashlightState())
            }

            override fun onFlashlightAvailabilityChanged(available: Boolean) {
                callbackScope?.trySend(readFlashlightState())
            }

            override fun onFlashlightStrengthChanged(level: Int) {
                callbackScope?.trySend(readFlashlightState())
            }
        }

    override val chip: QuickActionChipModel by
        callbackFlow {
                callbackScope = this
                flashlightController.addCallback(flashlightListener)
                trySend(readFlashlightState())
                awaitClose {
                    flashlightController.removeCallback(flashlightListener)
                    callbackScope = null
                }
            }
            .combine(flashlightInteractor.state) { state, flashlightModel ->
                toPopupChipModel(state, flashlightModel)
            }
            .combine(
                DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                    context,
                    DynamicIslandFeatureSettings.FLASHLIGHT,
                )
            ) { model, enabled ->
                if (enabled) model else QuickActionChipModel.Hidden(QuickActionChipId.Flashlight)
            }
            .hydratedStateOf(
                traceName = "chip",
                initialValue = QuickActionChipModel.Hidden(QuickActionChipId.Flashlight),
            )

    private fun toPopupChipModel(
        state: FlashlightState,
        flashlightModel: FlashlightModel,
    ): QuickActionChipModel {
        if (!state.hasFlashlight || !state.isAvailable || !state.isEnabled) {
            return QuickActionChipModel.Hidden(QuickActionChipId.Flashlight)
        }

        val levelState = flashlightModel as? FlashlightModel.Available.Level
        val model =
            FlashlightPopupModel(
                level = levelState?.level,
                maxLevel = levelState?.max,
                turnOff = { flashlightController.setFlashlight(false) },
                setLevelTemporary = { flashlightInteractor.setTemporaryLevel(it) },
                setLevel = { flashlightInteractor.setLevel(it) },
            )

        val contentDescription =
            ContentDescription.Resource(R.string.quick_settings_flashlight_label)

        return QuickActionChipModel.PopupChip(
            chipId = QuickActionChipId.Flashlight,
            icons =
                listOf(
                    ChipIcon(
                        icon =
                            Icon.Resource(
                                resId = R.drawable.ic_dynamic_island_flashlight,
                                contentDescription = contentDescription,
                            ),
                    )
                ),
            // With an adjustable strength, the percentage goes after the lens and "ON" before it.
            chipContent =
                ChipContent.Text(
                    model.strengthPercent?.let { "$it%" }
                        ?: context.getString(R.string.dynamic_island_flashlight_short)
                ),
            startText =
                context.getString(R.string.dynamic_island_flashlight_short).takeIf {
                    model.strengthPercent != null
                },
            colors = ChipColors.DynamicIsland,
            contentDescription = contentDescription,
            popupContent =
                PopupContentModel.Flashlight(
                    model = model,
                    hapticsViewModelFactory = hapticsViewModelFactory,
                ),
        )
    }

    private fun readFlashlightState(enabled: Boolean? = null): FlashlightState {
        return FlashlightState(
            hasFlashlight = flashlightController.hasFlashlight(),
            isAvailable = flashlightController.isAvailable(),
            isEnabled = enabled ?: flashlightController.isEnabled(),
        )
    }

    @AssistedFactory
    interface Factory {
        fun create(): FlashlightPopupChipViewModel
    }
}

private data class FlashlightState(
    val hasFlashlight: Boolean,
    val isAvailable: Boolean,
    val isEnabled: Boolean,
)
