/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.evolution.scene.lockscreen

import android.content.Context
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ElementContentScope
import com.android.compose.animation.scene.Key
import com.android.systemui.axdynamicbar.model.IslandEvent
import com.android.systemui.axdynamicbar.shared.ProvideIslandCardStyle
import com.android.systemui.axdynamicbar.shared.ProvideIslandHaptics
import com.android.systemui.axdynamicbar.ui.AxDynamicBarChipViewModel
import com.android.systemui.axdynamicbar.ui.compose.AxDynamicBarKeyguardChip
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.evolution.scene.EvolutionLockscreenKeys
import com.android.systemui.keyguard.domain.interactor.KeyguardClockInteractor
import com.android.systemui.media.MediaViewController
import com.android.systemui.plugins.keyguard.VRectF
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Clock
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.LockIcon
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Smartspace
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.KeyguardIndicationController
import com.android.systemui.util.WallpaperDepthUtils
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val SETTLE_TIMEOUT_MS = 1_000L

/** Where the parts of the lock screen that the Dynamic Bar goes between are, in the window. */
@SysUISingleton
class DynamicBarAnchors @Inject constructor() {
    var lockIconTop by mutableFloatStateOf(0f)
        private set

    var customClockBottom by mutableFloatStateOf(0f)
        private set

    private var clockBottom by mutableFloatStateOf(0f)
    private var dateBottom by mutableFloatStateOf(0f)

    val smallClockBottom: Float
        get() = maxOf(clockBottom, dateBottom)

    fun onElementPositioned(key: Key, rect: VRectF) {
        when (key) {
            LockIcon -> lockIconTop = rect.top
            Clock.Small -> clockBottom = rect.bottom
            Smartspace.DWA.SmallClock.Row -> dateBottom = rect.bottom
            EvolutionLockscreenKeys.ClockStyle -> customClockBottom = rect.bottom
            else -> {}
        }
    }
}

/**
 * The Dynamic Bar on the lock screen: the chip between the shortcuts, or above a low fingerprint
 * sensor, and the open card between the clock and the lock icon. The legacy lock screen adds it in
 * AxDynamicBarKeyguardChipSection.
 */
@SysUISingleton
class DynamicBarElementProvider
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val viewModel: AxDynamicBarChipViewModel,
    private val anchors: DynamicBarAnchors,
    private val keyguardClockInteractor: KeyguardClockInteractor,
    private val indicationController: KeyguardIndicationController,
) : LockscreenElementProvider {
    override val elements: List<LockscreenElement> by lazy { listOf(DynamicBarElement()) }

    private inner class DynamicBarElement : LockscreenElement {
        override val key = EvolutionLockscreenKeys.DynamicBar
        override val context = this@DynamicBarElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<ElementContentScope>.LockscreenElement() {
            val enabled by viewModel.isEnabled.collectAsStateWithLifecycle()
            val keyguardEnabled by viewModel.isKeyguardEnabled.collectAsStateWithLifecycle()
            if (!enabled || !keyguardEnabled) return

            // The chip takes the place of the indication text.
            DisposableEffect(Unit) {
                indicationController.setSuppressIndication(true)
                onDispose { indicationController.setSuppressIndication(false) }
            }

            // The blur behind the chip doesn't fade with the lock screen, so it has to go away.
            if (contentScope.layoutState.currentOverlays.isNotEmpty()) return

            DynamicBar(Modifier.burnInAware(isClock = false))
        }
    }

    @Composable
    private fun DynamicBar(modifier: Modifier) {
        val expanded by viewModel.isKeyguardExpanded.collectAsStateWithLifecycle()
        val chipState by viewModel.chipState.collectAsStateWithLifecycle()
        val lowUdfps by viewModel.isLowUdfps.collectAsStateWithLifecycle()
        val customClock by
            keyguardClockInteractor.isCustomClockEnabled.collectAsStateWithLifecycle()

        // Keep the room of the card until it has shrunk back into the chip.
        var closing by remember { mutableStateOf(false) }
        LaunchedEffect(expanded) {
            if (expanded) {
                closing = true
            } else if (closing) {
                withTimeoutOrNull(SETTLE_TIMEOUT_MS) {
                    viewModel.keyguardExpansion.collapseSettled.first()
                }
                closing = false
            }
        }
        val cardLayout = expanded || closing

        DisposableEffect(expanded) {
            WallpaperDepthUtils.get()?.setDynamicBarExpanded(expanded)
            onDispose { WallpaperDepthUtils.get()?.setDynamicBarExpanded(false) }
        }
        val mediaOpen = expanded && chipState?.event is IslandEvent.Media
        DisposableEffect(mediaOpen) {
            MediaViewController.getOrNull()?.setExpandedMusicOpen(mediaOpen)
            onDispose { MediaViewController.getOrNull()?.setExpandedMusicOpen(false) }
        }

        val sideSpace =
            dimensionResource(R.dimen.keyguard_affordance_horizontal_offset) +
                dimensionResource(R.dimen.keyguard_affordance_fixed_width)
        val bottomSpace = dimensionResource(R.dimen.keyguard_affordance_vertical_offset)
        val extraBottom = dimensionResource(R.dimen.ax_dynamic_bar_keyguard_chip_extra_bottom_margin)

        Box(Modifier.fillMaxSize()) {
            if (expanded) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures { viewModel.keyguardExpansion.collapse() }
                    }
                )
            }
            Box(
                modifier.layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val lockTop =
                        anchors.lockIconTop.roundToInt().takeIf { it in 1..height } ?: height
                    if (cardLayout) {
                        val clockBottom =
                            if (customClock) anchors.customClockBottom else anchors.smallClockBottom
                        val top = clockBottom.roundToInt().coerceIn(0, lockTop)
                        val cardHeight = (lockTop - 16.dp.roundToPx() - top).coerceAtLeast(0)
                        val placeable = measurable.measure(Constraints.fixed(width, cardHeight))
                        layout(width, height) { placeable.place(0, top) }
                    } else {
                        val side = if (lowUdfps) 0 else sideSpace.roundToPx()
                        val placeable =
                            measurable.measure(
                                Constraints(
                                    maxWidth = (width - 2 * side).coerceAtLeast(0),
                                    maxHeight = height,
                                )
                            )
                        val bottom =
                            if (lowUdfps) lockTop - 12.dp.roundToPx()
                            else height - bottomSpace.roundToPx()
                        layout(width, height) {
                            placeable.place(
                                (width - placeable.width) / 2,
                                bottom - extraBottom.roundToPx() - placeable.height,
                            )
                        }
                    }
                }
            ) {
                ProvideIslandCardStyle(viewModel.cardStyle, viewModel.shadeColorStyle) {
                    ProvideIslandHaptics(viewModel.hapticsEnabled) {
                        AxDynamicBarKeyguardChip(viewModel = viewModel)
                    }
                }
            }
        }
    }
}
