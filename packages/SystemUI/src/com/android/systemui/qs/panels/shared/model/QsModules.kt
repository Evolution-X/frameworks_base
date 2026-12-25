/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.systemui.media.remedia.ui.compose.QsMediaTile
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.panels.ui.compose.infinitegrid.QsModuleBody
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberBrightnessTile
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberNetworkCard
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberSoundMode
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberVolumeTile
import com.android.systemui.qs.pipeline.shared.TileSpec

internal enum class QsPanelPiece {
    BRIGHTNESS_SLIDER,
    VOLUME_SLIDER,
    MEDIA_CARD,
}

internal enum class QsModuleSheet {
    MEDIA,
    VOLUME,
    SLIDERS,
    NETWORK,
    FOCUS,
}

internal object QsNetworkCard {
    const val TILE_SPEC = "remixnetwork"
    val CHIPS = listOf("internet", "wifi", "cell", "bt", "airplane", "nfc", "hotspot")
    val DEFAULT_CHIPS = listOf("wifi", "cell", "bt", "airplane", "nfc", "hotspot")
}

internal object QsFocusPill {
    const val TILE_SPEC = "remixfocus"
}

internal class QsModuleSlot(
    val columns: Int,
    val rows: Int,
    val cut: Boolean,
    val gridColumns: Int,
    val modifier: Modifier,
    val squishGaps: () -> Int,
    val squishiness: () -> Float,
    val mediaViewModelFactory: MediaViewModel.Factory,
)

internal class QsModule<S : Any>(
    val spec: String,
    private val defaultSize: S,
    private val stored: QsTweaks.() -> S?,
    private val store: QsTweaks.(S?) -> QsTweaks,
    private val cells: QsTweaks.(size: S, columns: Int, tall: Int) -> TileCells,
    private val snap: (columns: Int, rows: Int, gridColumns: Int, tall: Int) -> S,
    val draw: (@Composable (QsModuleSlot) -> Unit)? = null,
    val body:
        (@Composable (
            tweaks: QsTweaks,
            iconOnly: Boolean,
            listening: () -> Boolean,
        ) -> QsModuleBody?)? =
        null,
    val sheet: QsModuleSheet? = null,
    val hides: Set<QsPanelPiece> = emptySet(),
    private val inGrid: QsTweaks.(theme: QsStyle) -> Boolean = { true },
) {
    fun cellsIn(tweaks: QsTweaks, shape: QsStyle, columns: Int): TileCells =
        tweaks.cells(tweaks.stored() ?: defaultSize, columns, tweaks.blockRows(shape))

    fun resized(
        tweaks: QsTweaks,
        shape: QsStyle,
        columns: Int,
        rows: Int,
        gridColumns: Int,
    ): QsTweaks {
        val size = snap(columns, rows, gridColumns, tweaks.blockRows(shape))
        return tweaks.store(size.takeIf { it != defaultSize })
    }

    fun isInGrid(tweaks: QsTweaks, theme: QsStyle): Boolean = tweaks.inGrid(theme)
}

internal object QsModules {
    private val Media =
        QsModule(
            spec = QsMediaTileSize.TILE_SPEC,
            defaultSize = QsMediaTileSize.SQUARE,
            stored = { mediaSize },
            store = { copy(mediaSize = it) },
            cells = { size, columns, tall ->
                val block = if (columns >= 5) 3 else 2.coerceAtMost(columns)
                when (size) {
                    QsMediaTileSize.SMALL -> TileCells(1, 1)
                    QsMediaTileSize.WIDE -> TileCells(columns, 1)
                    QsMediaTileSize.SQUARE -> TileCells(block, tall)
                    QsMediaTileSize.TALL -> TileCells(block, tall + 1)
                    QsMediaTileSize.FULL -> TileCells(columns, tall)
                }
            },
            snap = { columns, rows, gridColumns, tall ->
                when {
                    rows == 1 && columns == 1 -> QsMediaTileSize.SMALL
                    rows == 1 -> QsMediaTileSize.WIDE
                    columns >= gridColumns -> QsMediaTileSize.FULL
                    rows > tall -> QsMediaTileSize.TALL
                    else -> QsMediaTileSize.SQUARE
                }
            },
            draw = { slot ->
                QsMediaTile(
                    viewModelFactory = slot.mediaViewModelFactory,
                    size =
                        when {
                            !slot.cut -> LocalQsTweaks.current.mediaSize ?: QsMediaTileSize.SQUARE
                            slot.rows > 1 && slot.columns >= slot.gridColumns ->
                                QsMediaTileSize.FULL
                            slot.rows > 1 -> QsMediaTileSize.SQUARE
                            slot.columns > 1 -> QsMediaTileSize.WIDE
                            else -> QsMediaTileSize.SMALL
                        },
                    modifier = slot.modifier,
                    squishGaps = slot.squishGaps,
                    squishiness = slot.squishiness,
                )
            },
            sheet = QsModuleSheet.MEDIA,
            hides = setOf(QsPanelPiece.MEDIA_CARD),
            inGrid = { theme -> mediaPlaceIn(theme) == QsMediaPlace.GRID },
        )

    private val Volume =
        QsModule(
            spec = QsVolumeSize.TILE_SPEC,
            defaultSize = QsVolumeSize.TALL,
            stored = { volumeSize },
            store = { copy(volumeSize = it) },
            cells = { size, columns, tall -> levelCells(size, columns, tall, volumeLook) },
            snap = { columns, rows, gridColumns, _ -> levelSize(columns, rows, gridColumns) },
            body = { tweaks, _, _ -> rememberVolumeTile(tweaks) },
            sheet = QsModuleSheet.VOLUME,
            hides = setOf(QsPanelPiece.VOLUME_SLIDER),
        )

    private val Brightness =
        QsModule(
            spec = QsVolumeSize.BRIGHTNESS_SPEC,
            defaultSize = QsVolumeSize.TALL,
            stored = { brightnessSize },
            store = { copy(brightnessSize = it) },
            cells = { size, columns, tall -> levelCells(size, columns, tall, null) },
            snap = { columns, rows, gridColumns, _ -> levelSize(columns, rows, gridColumns) },
            body = { tweaks, _, _ -> rememberBrightnessTile(tweaks) },
            sheet = QsModuleSheet.SLIDERS,
            hides = setOf(QsPanelPiece.BRIGHTNESS_SLIDER),
        )

    private val Sound =
        QsModule(
            spec = QsVolumeSize.SOUND_SPEC,
            defaultSize = QsVolumeSize.HALF,
            stored = { soundSize },
            store = { copy(soundSize = it) },
            cells = { size, columns, _ ->
                when (size) {
                    QsVolumeSize.SMALL -> TileCells(1, 1)
                    QsVolumeSize.WIDE -> TileCells(columns, 1)
                    else -> TileCells(2.coerceAtMost(columns), 1)
                }
            },
            snap = { columns, _, gridColumns, _ ->
                when {
                    columns == 1 -> QsVolumeSize.SMALL
                    columns >= gridColumns -> QsVolumeSize.WIDE
                    else -> QsVolumeSize.HALF
                }
            },
            body = { _, iconOnly, _ -> if (iconOnly) null else rememberSoundMode() },
            sheet = QsModuleSheet.SLIDERS,
        )

    private val Network =
        QsModule(
            spec = QsNetworkCard.TILE_SPEC,
            defaultSize = TileCells(2, 2),
            stored = {
                tiles[QsNetworkCard.TILE_SPEC]?.let { TileCells(it.columns ?: 2, it.rows ?: 2) }
            },
            store = { size ->
                withTile(QsNetworkCard.TILE_SPEC) {
                    it.copy(columns = size?.columns, rows = size?.rows)
                }
            },
            cells = { size, columns, _ ->
                TileCells(size.columns.coerceIn(1, columns), size.rows.coerceAtLeast(1))
            },
            snap = { columns, rows, _, _ -> TileCells(columns, rows) },
            body = { tweaks, _, listening -> rememberNetworkCard(tweaks, listening) },
            sheet = QsModuleSheet.NETWORK,
        )

    private val Focus =
        QsModule(
            spec = QsFocusPill.TILE_SPEC,
            defaultSize = 2,
            stored = { tiles[QsFocusPill.TILE_SPEC]?.columns },
            store = { size -> withTile(QsFocusPill.TILE_SPEC) { it.copy(columns = size) } },
            cells = { size, columns, _ ->
                TileCells(if (size == 1) 1 else 2.coerceAtMost(columns), 1)
            },
            snap = { columns, _, _, _ -> if (columns == 1) 1 else 2 },
            sheet = QsModuleSheet.FOCUS,
        )

    private val bySpec =
        listOf(Media, Volume, Brightness, Sound, Network, Focus).associateBy { it.spec }

    operator fun get(spec: String): QsModule<*>? = bySpec[spec]
}

private fun QsTweaks.blockRows(shape: QsStyle): Int =
    if ((tileHeight ?: if (shape == QsStyle.COMPACT) 48 else 64) < 56) 3 else 2

private fun levelCells(
    size: QsVolumeSize,
    columns: Int,
    tall: Int,
    look: QsVolumeLook?,
): TileCells {
    val half = 2.coerceAtMost(columns)
    if (look == QsVolumeLook.STACK) {
        return TileCells(if (size == QsVolumeSize.WIDE) columns else half, tall)
    }
    return when (size) {
        QsVolumeSize.SMALL -> TileCells(1, 1)
        QsVolumeSize.HALF -> TileCells(half, 1)
        QsVolumeSize.WIDE -> TileCells(columns, 1)
        QsVolumeSize.TALL -> TileCells(1, tall)
        QsVolumeSize.SQUARE -> TileCells(half, tall)
    }
}

private fun levelSize(columns: Int, rows: Int, gridColumns: Int): QsVolumeSize =
    when {
        rows == 1 && columns == 1 -> QsVolumeSize.SMALL
        rows == 1 && columns >= gridColumns -> QsVolumeSize.WIDE
        rows == 1 -> QsVolumeSize.HALF
        columns == 1 -> QsVolumeSize.TALL
        else -> QsVolumeSize.SQUARE
    }

/** Whether the grid has the tile. The player leaves it when it is above or below the tiles. */
fun QsTweaks.isInGrid(spec: TileSpec, theme: QsStyle): Boolean =
    QsModules[spec.spec]?.isInGrid(this, theme) != false
