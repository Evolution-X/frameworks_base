/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

/**
 * A Quick Settings panel style drawn by the modular panel, in which every tile and control can be
 * moved and resized. A style is a look with a layout of its own, and keeps the changes made to that
 * layout to itself. Any other value of the setting is the AOSP panel.
 *
 * @property settingValue the value of [android.provider.Settings.System.QS_PANEL_STYLE]
 * @property id the name of the style in the keys its layout is stored under
 * @property controls the default controls of the open panel, in the order they are packed in
 * @property compactControls the default controls above the notifications in the combined shade
 * @property spans the default sizes of the controls that take more than one cell
 * @property tileRows the rows of a page of the tile grid, null to show all tiles at once
 */
enum class ModularQsStyle(
    val settingValue: Int,
    val id: String,
    val controls: List<String>,
    val compactControls: List<String>,
    val spans: Map<String, AxQsSpan>,
    val sliderStyle: AxQsVerticalSliderStyle,
    val showTileLabels: Boolean,
    val tileRows: Int? = null,
) {
    NOTHING_OS(
        settingValue = 3,
        id = "nothing",
        controls =
            listOf(
                "wifi",
                "internet",
                "bt",
                "cell",
                "dnd",
                "flashlight",
                "rotation",
                AxQsControl.VOLUME.id,
                AxQsControl.BRIGHTNESS.id,
                "airplane",
                "screenrecord",
                "battery",
                "cast",
                AxQsControl.RINGER.id,
            ),
        compactControls = listOf("wifi", "internet", "bt", "flashlight", "rotation"),
        spans =
            mapOf(
                "wifi" to AxQsSpan(2, 1),
                "internet" to AxQsSpan(2, 1),
                "bt" to AxQsSpan(2, 2),
                "cell" to AxQsSpan(2, 1),
                "dnd" to AxQsSpan(2, 1),
                AxQsControl.VOLUME.id to AxQsSpan(1, 2),
                AxQsControl.BRIGHTNESS.id to AxQsSpan(1, 2),
                AxQsControl.RINGER.id to AxQsSpan(2, 1),
            ),
        sliderStyle = AxQsVerticalSliderStyle.FLAT,
        showTileLabels = false,
    ),
    COLOR_OS(
        settingValue = 2,
        id = "coloros",
        controls =
            listOf(
                "wifi",
                "internet",
                "bt",
                AxQsControl.MEDIA.id,
                AxQsControl.BRIGHTNESS.id,
                AxQsControl.VOLUME.id,
                AxQsControl.DEVICES.id,
                AxQsControl.RINGER.id,
            ),
        compactControls =
            listOf("wifi", "internet", "bt", "flashlight", "rotation", "dnd", "airplane"),
        spans =
            mapOf(
                "wifi" to AxQsSpan(2, 1),
                "internet" to AxQsSpan(2, 1),
                "bt" to AxQsSpan(2, 1),
                AxQsControl.RINGER.id to AxQsSpan(2, 1),
            ),
        sliderStyle = AxQsVerticalSliderStyle.FLAT,
        showTileLabels = true,
        tileRows = 3,
    ),
    MY_UI(
        settingValue = 5,
        id = "myui",
        controls =
            listOf(
                AxQsControl.CONNECTIVITY.id,
                AxQsControl.VOLUME.id,
                AxQsControl.BRIGHTNESS.id,
                AxQsControl.MEDIA.id,
            ),
        compactControls =
            listOf(
                AxQsControl.CONNECTIVITY.id,
                AxQsControl.VOLUME.id,
                AxQsControl.BRIGHTNESS.id,
            ),
        spans = mapOf(AxQsControl.MEDIA.id to AxQsSpan(4, 1)),
        sliderStyle = AxQsVerticalSliderStyle.FLAT,
        showTileLabels = false,
        tileRows = 3,
    ),
    HARMONY(
        settingValue = 6,
        id = "harmony",
        controls =
            listOf(
                AxQsControl.MEDIA.id,
                "wifi",
                "internet",
                "bt",
                "dnd",
                AxQsControl.BRIGHTNESS.id,
                AxQsControl.VOLUME.id,
                "flashlight",
                AxQsControl.TILES.id,
            ),
        compactControls = listOf(AxQsControl.MEDIA.id, "wifi", "internet", "bt"),
        spans =
            mapOf(
                "wifi" to AxQsSpan(2, 1),
                "internet" to AxQsSpan(2, 1),
                "bt" to AxQsSpan(2, 1),
                "dnd" to AxQsSpan(2, 1),
                "flashlight" to AxQsSpan(2, 1),
            ),
        sliderStyle = AxQsVerticalSliderStyle.FLAT,
        showTileLabels = false,
    ),
    ONE_UI(
        settingValue = 7,
        id = "oneui",
        controls =
            listOf(
                "wifi",
                "internet",
                "bt",
                AxQsControl.TILES.id,
                AxQsControl.BRIGHTNESS_HORIZONTAL.id,
                AxQsControl.DARK_MODE.id,
                AxQsControl.VOLUME_HORIZONTAL.id,
                AxQsControl.SOUND_MODE.id,
                AxQsControl.MEDIA.id,
            ),
        compactControls =
            listOf("wifi", "internet", "bt", "flashlight", "rotation", "dnd", "airplane"),
        spans =
            mapOf(
                "wifi" to AxQsSpan(2, 1),
                "internet" to AxQsSpan(2, 1),
                "bt" to AxQsSpan(2, 1),
                AxQsControl.BRIGHTNESS_HORIZONTAL.id to AxQsSpan(3, 1),
                AxQsControl.VOLUME_HORIZONTAL.id to AxQsSpan(3, 1),
                AxQsControl.MEDIA.id to AxQsSpan(4, 1),
            ),
        sliderStyle = AxQsVerticalSliderStyle.FLAT,
        showTileLabels = false,
    );

    companion object {
        fun fromSetting(value: Int): ModularQsStyle? =
            entries.firstOrNull { it.settingValue == value }
    }
}

/**
 * Colors of [ModularQsStyle.NOTHING_OS].
 *
 * @see android.provider.Settings.System.QS_NOTHING_COLOR_STYLE
 */
enum class NothingQsPalette {
    /** Dark grey tiles in both themes, over the shade of the system. */
    CLASSIC,
    /** The Nothing OS 5 colors on its flat panel. */
    FLAT,
    /** The Nothing OS 5 colors over the shade of the system. */
    TRANSLUCENT;

    companion object {
        fun fromSetting(value: Int): NothingQsPalette = entries.getOrElse(value) { FLAT }
    }
}

/** What the user changed in the layout of a style. Everything that is null is at its default. */
data class ModularQsConfig(
    val controls: List<String>? = null,
    val tiles: List<String>? = null,
    val spans: Map<String, AxQsSpan> = emptyMap(),
    val positions: Map<String, AxQsGridPosition> = emptyMap(),
    val sliderStyles: Map<AxQsControl, AxQsVerticalSliderStyle> = emptyMap(),
    val controlColumns: Int? = null,
    val tileColumns: Int? = null,
    val showTileLabels: Boolean? = null,
)

/** The tiles [AxQsControl.CONNECTIVITY] has a row for, the first three that are there. */
val CONNECTIVITY_TILE_SPECS = listOf("wifi", "internet", "cell", "bt")
