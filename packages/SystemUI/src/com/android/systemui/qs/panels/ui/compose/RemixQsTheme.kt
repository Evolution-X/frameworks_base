/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import com.android.systemui.qs.panels.domain.interactor.RemixQsInteractor
import com.android.systemui.qs.panels.domain.interactor.RemixQsPanel
import com.android.systemui.qs.panels.shared.model.LocalQsGlass
import com.android.systemui.qs.panels.shared.model.LocalQsMediaStyle
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsGlass
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalRemixQsStyle
import com.android.systemui.qs.shared.style.shadeGlassOn

/** The Remix panel that is shown, null while another panel style is selected. */
val LocalRemixQsPanel = compositionLocalOf<RemixQsPanel?> { null }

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
        LocalRemixQsStyle provides (panel != null),
        LocalQsStyle provides (panel?.look ?: QsStyle.STOCK),
        LocalQsTweaks provides (panel?.tweaks ?: QsTweaks()),
        LocalQsMediaStyle provides panel?.tweaks?.mediaFrom,
        LocalQsGlass provides
            (if (panel != null && shadeGlassOn) QsGlass.LIQUID else QsGlass.SOLID),
        content = content,
    )
}
