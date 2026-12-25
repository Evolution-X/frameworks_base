/*
 * Copyright 2025-2026 AxionOS
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.data.repository

import android.provider.Settings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.ModularQsConfig
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import com.android.systemui.util.settings.SystemSettings
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The style of the modular Quick Settings panel, and the layout the user gave to it. */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class AxQsSettingsRepository
@Inject
constructor(
    private val systemSettings: SystemSettings,
    private val secureSettings: SecureSettings,
    private val userRepository: UserRepository,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    /** The style to draw, null for the AOSP panel. */
    val style: StateFlow<ModularQsStyle?> =
        systemSetting(Settings.System.QS_PANEL_STYLE, 0)
            .map { ModularQsStyle.fromSetting(it) }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, null)

    val nothingPalette: StateFlow<NothingQsPalette> =
        systemSetting(Settings.System.QS_NOTHING_COLOR_STYLE, NothingQsPalette.FLAT.ordinal)
            .map { NothingQsPalette.fromSetting(it) }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, NothingQsPalette.FLAT)

    /** Whether the album art fills the media card of ColorOS instead of its corner. */
    val colorOsArtFill: StateFlow<Boolean> =
        systemSetting(COLOROS_ART_FILL, 0)
            .map { it != 0 }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, false)

    val config: StateFlow<ModularQsConfig> =
        combine(userRepository.selectedUserInfo, style) { user, style -> user.id to style }
            .distinctUntilChanged()
            .flatMapLatest { (userId, style) ->
                if (style == null) {
                    flowOf(ModularQsConfig())
                } else {
                    val keys = ALL_FIELDS.map { key(style, it) }.toTypedArray()
                    secureSettings
                        .observerFlow(userId, *keys)
                        .onStart { emit(Unit) }
                        .map { readConfig(style, userId) }
                }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, ModularQsConfig())

    fun setOrder(order: List<String>, section: AxQsGridSection) {
        val field = if (section == AxQsGridSection.CONTROLS) CONTROLS else TILES
        write { style, userId ->
            put(style, userId, field, order.distinct().joinToString(",").ifEmpty { NONE })
        }
    }

    fun setSpan(id: String, span: AxQsSpan) = write { style, userId ->
        put(style, userId, SPANS, (readConfig(style, userId).spans + (id to span)).serialize())
    }

    fun setPositions(positions: Map<String, AxQsGridPosition>) = write { style, userId ->
        put(style, userId, POSITIONS, positions.serialize())
    }

    fun setSliderStyle(control: AxQsControl, sliderStyle: AxQsVerticalSliderStyle) =
        write { style, userId ->
            val field = SLIDER_FIELDS[control] ?: return@write
            put(style, userId, field, sliderStyle.settingValue.toString())
        }

    fun setColumns(section: AxQsGridSection, columns: Int) = write { style, userId ->
        val field = if (section == AxQsGridSection.CONTROLS) CONTROL_COLUMNS else TILE_COLUMNS
        put(style, userId, field, columns.toString())
    }

    fun setTileLabels(show: Boolean) = write { style, userId ->
        put(style, userId, LABELS, if (show) "1" else "0")
    }

    /** Goes back to the default layout of the current style. The other styles keep theirs. */
    fun resetLayout() = write { style, userId -> ALL_FIELDS.forEach { put(style, userId, it, "") } }

    private fun readConfig(style: ModularQsStyle, userId: Int): ModularQsConfig {
        fun get(field: String): String? =
            secureSettings.getStringForUser(key(style, field), userId)?.takeIf(String::isNotBlank)
        return ModularQsConfig(
            controls = get(CONTROLS)?.toOrder(),
            tiles = get(TILES)?.toOrder(),
            spans = get(SPANS).toMap { AxQsSpan.parse(it) },
            positions = get(POSITIONS).toMap { AxQsGridPosition.parse(it) },
            sliderStyles =
                buildMap {
                    SLIDER_FIELDS.forEach { (control, field) ->
                        get(field)?.toIntOrNull()?.let {
                            put(control, AxQsVerticalSliderStyle.fromSetting(it))
                        }
                    }
                },
            controlColumns = get(CONTROL_COLUMNS)?.toIntOrNull(),
            tileColumns = get(TILE_COLUMNS)?.toIntOrNull(),
            showTileLabels = get(LABELS)?.let { it == "1" },
        )
    }

    private fun write(block: (ModularQsStyle, Int) -> Unit) {
        val style = this.style.value ?: return
        val userId = userRepository.getSelectedUserInfo().id
        applicationScope.launch(writeDispatcher) { block(style, userId) }
    }

    /** One write at a time, since [setSpan] adds to what is stored. */
    private val writeDispatcher = backgroundDispatcher.limitedParallelism(1)

    private fun put(style: ModularQsStyle, userId: Int, field: String, value: String) {
        secureSettings.putStringForUser(key(style, field), value, userId)
    }

    private fun systemSetting(key: String, default: Int): Flow<Int> =
        userRepository.selectedUserInfo
            .flatMapLatest { user ->
                systemSettings
                    .observerFlow(user.id, key)
                    .onStart { emit(Unit) }
                    .map { systemSettings.getIntForUser(key, default, user.id) }
            }
            .flowOn(backgroundDispatcher)

    private fun String.toOrder(): List<String> =
        if (this == NONE) {
            emptyList()
        } else {
            split(',').map(String::trim).filter(String::isNotEmpty).distinct()
        }

    private fun <V : Any> String?.toMap(parse: (String) -> V?): Map<String, V> = buildMap {
        this@toMap?.split(',')?.forEach { entry ->
            val id = entry.substringBeforeLast('=', "").trim()
            val value = parse(entry.substringAfterLast('=').trim())
            if (id.isNotEmpty() && value != null) put(id, value)
        }
    }

    private fun Map<String, Any>.serialize(): String =
        entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }

    private companion object {
        const val COLOROS_ART_FILL = "qs_coloros_media_art_fill"
        const val NONE = "none"
        const val CONTROLS = "controls"
        const val TILES = "tiles"
        const val SPANS = "spans"
        const val POSITIONS = "positions"
        const val CONTROL_COLUMNS = "control_columns"
        const val TILE_COLUMNS = "tile_columns"
        const val LABELS = "tile_labels"
        val SLIDER_FIELDS =
            mapOf(
                AxQsControl.BRIGHTNESS to "brightness_slider_style",
                AxQsControl.VOLUME to "volume_slider_style",
            )
        val ALL_FIELDS =
            listOf(CONTROLS, TILES, SPANS, POSITIONS, CONTROL_COLUMNS, TILE_COLUMNS, LABELS) +
                SLIDER_FIELDS.values

        fun key(style: ModularQsStyle, field: String) = "modular_qs_${style.id}_$field"
    }
}
