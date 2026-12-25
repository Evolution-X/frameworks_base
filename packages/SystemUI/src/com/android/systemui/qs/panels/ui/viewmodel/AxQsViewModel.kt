/*
 * Copyright 2025-2026 AxionOS
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.getValue
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.Hydrator
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.panels.data.repository.AxQsSettingsRepository
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
import com.android.systemui.qs.panels.shared.model.ModularQsConfig
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.shade.ShadeDisplayAware
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** The layout of the modular Quick Settings panel in one [style]. */
class AxQsViewModel
@AssistedInject
constructor(
    @Assisted val style: ModularQsStyle,
    private val repository: AxQsSettingsRepository,
    @ShadeDisplayAware context: Context,
) : ExclusiveActivatable() {
    private val hydrator = Hydrator("AxQsViewModel")
    private val defaultTileIds = QSHost.getDefaultSpecs(context.resources)

    private val config: ModularQsConfig by
        hydrator.hydratedStateOf(
            traceName = "config",
            initialValue = repository.config.value,
            source = repository.config,
        )

    val nothingPalette: NothingQsPalette by
        hydrator.hydratedStateOf(
            traceName = "nothingPalette",
            initialValue = repository.nothingPalette.value,
            source = repository.nothingPalette,
        )

    val colorOsArtFill: Boolean by
        hydrator.hydratedStateOf(
            traceName = "colorOsArtFill",
            initialValue = repository.colorOsArtFill.value,
            source = repository.colorOsArtFill,
        )

    fun columns(layout: AxQsGridLayout): Int {
        val saved =
            if (layout.section == AxQsGridSection.CONTROLS) config.controlColumns
            else config.tileColumns
        return (saved ?: DEFAULT_COLUMNS).coerceIn(columnRange(layout))
    }

    fun columnRange(layout: AxQsGridLayout): IntRange =
        if (layout.section == AxQsGridSection.CONTROLS) 2..4 else 3..5

    fun showTileLabels(): Boolean = config.showTileLabels ?: style.showTileLabels

    fun setTileLabels(show: Boolean) = repository.setTileLabels(show)

    /**
     * The controls or tiles to show, in order. The panel above the notifications of the combined
     * shade shows the first rows of the open one, unless that one was never changed: then it has
     * the default the style has for it.
     */
    fun orderedIds(
        layout: AxQsLayout,
        section: AxQsGridSection,
        availableIds: List<String>,
        defaultIds: List<String>,
    ): List<String> {
        val available = availableIds.toSet()
        order(section)?.let { order ->
            return order.filter(available::contains)
        }
        if (layout == AxQsLayout.QQS && section == AxQsGridSection.CONTROLS) {
            return style.compactControls.available(available)
        }
        // Everything that is not a control by default is a tile, also when only the tiles were
        // never changed.
        val controls = config.controls ?: style.controls
        if (section == AxQsGridSection.CONTROLS) return controls.available(available)
        val taken =
            if (AxQsControl.CONNECTIVITY.id in controls) controls + CONNECTIVITY_TILE_SPECS
            else controls
        return (defaultIds + defaultTileIds).distinct().filter { it in available && it !in taken }
    }

    private fun List<String>.available(ids: Set<String>): List<String> {
        val network = NETWORK_TILE_IDS.firstOrNull(ids::contains)
        return filter { it in ids && (it !in NETWORK_TILE_IDS || it == network) }
    }

    /** The saved order of a section, null when it was never changed. */
    fun order(section: AxQsGridSection): List<String>? =
        if (section == AxQsGridSection.CONTROLS) config.controls else config.tiles

    fun setOrder(order: List<String>, section: AxQsGridSection) =
        repository.setOrder(order, section)

    fun spans(): Map<String, AxQsSpan> = style.spans + config.spans

    fun span(id: String, default: AxQsSpan): AxQsSpan = spans()[id] ?: default

    fun setSpan(id: String, span: AxQsSpan, columns: Int) {
        val control = AxQsControl.entries.firstOrNull { it.id == id }
        repository.setSpan(
            id,
            control?.coerceSpan(span, columns) ?: span.coerceForControlTile(columns),
        )
    }

    fun controlPositions(): Map<String, AxQsGridPosition> = config.positions

    fun setControlPositions(positions: Map<String, AxQsGridPosition>) =
        repository.setPositions(positions)

    fun verticalSliderStyle(control: AxQsControl): AxQsVerticalSliderStyle =
        config.sliderStyles[control] ?: style.sliderStyle

    fun setVerticalSliderStyle(control: AxQsControl, sliderStyle: AxQsVerticalSliderStyle) =
        repository.setSliderStyle(control, sliderStyle)

    fun setColumns(layout: AxQsGridLayout, columns: Int) =
        repository.setColumns(layout.section, columns.coerceIn(columnRange(layout)))

    fun resetLayout() = repository.resetLayout()

    override suspend fun onActivated(): Nothing = hydrator.activate()

    @AssistedFactory
    interface Factory {
        fun create(style: ModularQsStyle): AxQsViewModel
    }

    private companion object {
        const val DEFAULT_COLUMNS = 4
        val NETWORK_TILE_IDS = listOf("wifi", "internet")
    }
}
