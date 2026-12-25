/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import com.android.systemui.qs.panels.domain.interactor.RemixQsInteractor
import com.android.systemui.qs.panels.domain.interactor.RemixQsPanel
import com.android.systemui.qs.panels.shared.model.LocalQsGlass
import com.android.systemui.qs.panels.shared.model.LocalQsMediaStyle
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsGlass
import com.android.systemui.qs.panels.shared.model.QsSliderPlace
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsChipTiles
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalRemixQsStyle
import com.android.systemui.qs.shared.style.shadeGlassOn

/** The Remix panel that is shown, null while another panel style is selected. */
val LocalRemixQsPanel = compositionLocalOf<RemixQsPanel?> { null }

/** The parts behind the Remix panel, null outside of [RemixQsTheme]. */
val LocalRemixQsInteractor = staticCompositionLocalOf<RemixQsInteractor?> { null }

/**
 * Gives the panel in [content] the look of the Remix style while that is selected. The AOSP panel
 * draws the Remix one, so its scenes and overlays only have to be in here. Goes inside the shade's
 * glass, which the look depends on.
 */
@Composable
fun RemixQsTheme(interactor: RemixQsInteractor, content: @Composable () -> Unit) {
    val panel by interactor.panel.collectAsState()
    CompositionLocalProvider(
        LocalRemixQsPanel provides panel,
        LocalRemixQsInteractor provides interactor,
        LocalQsChipTiles provides interactor.chipTilesViewModel,
        LocalRemixQsStyle provides (panel != null),
        LocalQsStyle provides (panel?.look ?: QsStyle.STOCK),
        LocalQsTweaks provides (panel?.tweaks ?: QsTweaks()),
        LocalQsMediaStyle provides panel?.tweaks?.mediaFrom,
        LocalQsGlass provides
            (if (panel != null && shadeGlassOn) QsGlass.LIQUID else QsGlass.SOLID),
        content = content,
    )
}

/** Whether tiles stay where they were put. In landscape the panel has other columns, so not there. */
@Composable
fun remixFreePlacement(): Boolean =
    LocalQsTweaks.current.freePlacement &&
        LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE

/** Whether the brightness bar shows and where. */
data class RemixSliderPlace(val isVisible: Boolean, val isAtBottom: Boolean)

/**
 * The place of the brightness bar. What was picked in the Remix editor wins over Settings, whose
 * choices are [isVisible] and [isAtBottom], and the Brightness tile takes the bar's place.
 *
 * @param isSupported whether the display of the shade can have the bar
 */
@Composable
fun remixSliderPlace(
    isSupported: Boolean,
    isVisible: Boolean,
    isAtBottom: Boolean,
): RemixSliderPlace {
    val remix = LocalRemixQsPanel.current ?: return RemixSliderPlace(isVisible, isAtBottom)
    if (remix.brightnessInGrid) return RemixSliderPlace(false, isAtBottom)
    return when (remix.tweaks.sliderPlace) {
        null -> RemixSliderPlace(isVisible, isAtBottom)
        QsSliderPlace.OFF -> RemixSliderPlace(false, isAtBottom)
        QsSliderPlace.TOP -> RemixSliderPlace(isSupported, false)
        QsSliderPlace.UNDER -> RemixSliderPlace(isSupported, true)
    }
}
