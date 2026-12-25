/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

private const val OriginColumns = 4

private val OriginCells =
    mapOf(
        QsNetworkCard.TILE_SPEC to TileCells(2, 2),
        QsMediaTileSize.TILE_SPEC to TileCells(2, 2),
        QsVolumeSize.SOUND_SPEC to TileCells(2, 1),
        QsVolumeSize.TILE_SPEC to TileCells(1, 2),
        QsVolumeSize.BRIGHTNESS_SPEC to TileCells(1, 2),
        QsFocusPill.TILE_SPEC to TileCells(2, 1),
    )

val OriginModules: List<String> = OriginCells.keys.toList()

fun QsTweaks.withOriginLayout(theme: QsStyle, order: List<String>): QsTweaks {
    val base =
        withoutSlots()
            .copy(
                columns = OriginColumns,
                scroll = true,
                freePlacement = true,
                sizing = QsTileSizing.ICON,
                mediaPlace = QsMediaPlace.GRID,
                volumeLook = volumeLook.takeIf { it != QsVolumeLook.STACK },
                sliderLayout = null,
            )
    val sized =
        order.fold(base) { tweaks, spec ->
            val cells = OriginCells[spec]
            if (cells == null) {
                tweaks.withTile(spec) { it.copy(columns = null, rows = null) }
            } else {
                tweaks.resized(spec, theme, cells.columns, cells.rows, OriginColumns)
            }
        }
    fun cells(spec: String) = sized.cellsOf(spec, theme, false, 1, OriginColumns)
    val network = cells(QsNetworkCard.TILE_SPEC)
    val sound = cells(QsVolumeSize.SOUND_SPEC)
    val volume = cells(QsVolumeSize.TILE_SPEC)
    val top = maxOf(network.rows, cells(QsMediaTileSize.TILE_SPEC).rows)
    val slots =
        mapOf(
            QsNetworkCard.TILE_SPEC to TileSlot(0, 0),
            QsMediaTileSize.TILE_SPEC to TileSlot(network.columns, 0),
            QsVolumeSize.SOUND_SPEC to TileSlot(0, top),
            QsVolumeSize.TILE_SPEC to TileSlot(sound.columns, top),
            QsVolumeSize.BRIGHTNESS_SPEC to TileSlot(sound.columns + volume.columns, top),
            QsFocusPill.TILE_SPEC to TileSlot(0, top + sound.rows),
        )
    val places = placeTiles(order.map(::cells), order.map { slots[it] }, OriginColumns)
    return sized.withSlots(order.zip(places).associate { (spec, place) -> spec to place.slot })
}

fun QsTweaks.withLayoutOf(before: QsTweaks): QsTweaks =
    (tiles.keys + before.tiles.keys).fold(
        copy(
            columns = before.columns,
            scroll = before.scroll,
            freePlacement = before.freePlacement,
            sizing = before.sizing,
            mediaSize = before.mediaSize,
            mediaPlace = before.mediaPlace,
            volumeSize = before.volumeSize,
            volumeLook = before.volumeLook.takeIf { it == QsVolumeLook.STACK } ?: volumeLook,
            brightnessSize = before.brightnessSize,
            soundSize = before.soundSize,
            sliderLayout = before.sliderLayout,
        )
    ) { tweaks, spec ->
        val was = before.tiles[spec]
        tweaks.withTile(spec) {
            it.copy(columns = was?.columns, rows = was?.rows, slot = was?.slot)
        }
    }
