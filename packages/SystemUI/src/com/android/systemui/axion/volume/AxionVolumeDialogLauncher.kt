/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.axion.volume

import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.axion.volume.dagger.AxionVolumeComponent
import com.android.systemui.axion.volume.ui.viewmodel.AxionVolumeDialogViewModel
import com.android.systemui.axion.volume.ui.viewmodel.VisibilityState
import com.android.systemui.volume.Events
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialogPlugin
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialogPluginScope
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogCallbacksInteractor
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogVisibilityInteractor
import com.android.systemui.volume.dialog.domain.model.VolumeDialogEventModel
import com.android.systemui.volume.dialog.shared.model.VolumeDialogVisibilityModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shows the volume panels made in Compose in place of the stock dialog. When to show and dismiss,
 * the timeout and the safety warnings all stay with the volume dialog plugin.
 */
@VolumeDialogPluginScope
class AxionVolumeDialogLauncher
@Inject
constructor(
    private val componentFactory: AxionVolumeComponent.Factory,
    @VolumeDialogPlugin private val pluginScope: CoroutineScope,
    private val visibilityInteractor: VolumeDialogVisibilityInteractor,
    private val callbacksInteractor: VolumeDialogCallbacksInteractor,
) {
    // Kept between shows, so the panel opens with the volumes at hand.
    private val component by lazy { componentFactory.create(pluginScope) }

    /** Shows the panel and returns once it is gone. */
    suspend fun show() = coroutineScope {
        val viewModel = component.viewModel()
        viewModel.resetState()
        // The first time the volumes are still loading, and the panel would open without them.
        withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            viewModel.uiState.first { it.dialogState.volumeStreams.isNotEmpty() }
        }

        val dialog = component.volumeDialog()
        viewModel.visibilityState = VisibilityState.SHOWING
        val work =
            launch("[Volume]axion") {
                launch("state") {
                    viewModel.uiState.collect { state ->
                        dialog.isExpanded = state.isExpanded
                        dialog.isLeftSide = state.isLeftSide
                        dialog.updateWindowGravity(state.isLeftSide)
                    }
                }
                launch("interaction") {
                    viewModel.uiState
                        .map { it.isInteracting }
                        .distinctUntilChanged()
                        .collectLatest { interacting ->
                            dialog.isWakeLockAcquired = interacting
                            while (interacting) {
                                visibilityInteractor.resetDismissTimeout()
                                delay(KEEP_ALIVE_MS)
                            }
                            visibilityInteractor.resetDismissTimeout()
                        }
                }
                launch("timeout") {
                    viewModel.rescheduleTimeoutTrigger.collect {
                        visibilityInteractor.resetDismissTimeout()
                    }
                }
                launch("dismiss") {
                    viewModel.dismissRequests.collect { visibilityInteractor.dismissDialog(it) }
                }
                launch("key") {
                    callbacksInteractor.event
                        .filterIsInstance<VolumeDialogEventModel.VolumeChangedFromKey>()
                        .collect { viewModel.triggerVolumeKeyHaptic() }
                }
            }
        try {
            dialog.show()
            awaitHidden(viewModel)
        } finally {
            work.cancel()
            dialog.isWakeLockAcquired = false
            dialog.dismiss()
            viewModel.visibilityState = VisibilityState.DISMISSED
            viewModel.resetState()
        }
    }

    private suspend fun awaitHidden(viewModel: AxionVolumeDialogViewModel) {
        while (true) {
            val hidden =
                visibilityInteractor.dialogVisibility.first {
                    it !is VolumeDialogVisibilityModel.Visible
                }
            viewModel.visibilityState = VisibilityState.DISMISSED
            val reason = (hidden as? VolumeDialogVisibilityModel.Dismissed)?.reason
            if (reason == Events.DISMISS_REASON_SCREEN_OFF) return
            // Turn back when a volume key is pressed while the panel is on its way out.
            withTimeoutOrNull(EXIT_MS) {
                visibilityInteractor.dialogVisibility.first {
                    it is VolumeDialogVisibilityModel.Visible
                }
            } ?: return
            viewModel.visibilityState = VisibilityState.SHOWING
        }
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 200L
        const val EXIT_MS = 250L
        const val KEEP_ALIVE_MS = 1000L
    }
}
