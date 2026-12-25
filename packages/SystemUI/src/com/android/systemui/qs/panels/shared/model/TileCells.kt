/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

/** The grid cells a tile takes. */
data class TileCells(val columns: Int, val rows: Int)

data class TileSlot(val column: Int, val row: Int)

/** Where a tile sits in the grid. */
data class TilePlacement(val column: Int, val row: Int, val columns: Int, val rows: Int) {
    val slot: TileSlot
        get() = TileSlot(column, row)
}

/** Tracks the taken cells of a grid and finds the first free spot for a tile. */
private class CellGrid(private val columns: Int) {
    private val taken = ArrayList<BooleanArray>()

    fun place(tile: TileCells, maxRows: Int): TilePlacement? {
        var row = 0
        while (row + tile.rows <= maxRows) {
            for (column in 0..columns - tile.columns) {
                if (isFree(column, row, tile)) {
                    take(column, row, tile)
                    return TilePlacement(column, row, tile.columns, tile.rows)
                }
            }
            row++
        }
        return null
    }

    private fun isFree(column: Int, row: Int, tile: TileCells): Boolean {
        for (y in row until row + tile.rows) {
            val cells = taken.getOrNull(y) ?: return true
            for (x in column until column + tile.columns) {
                if (cells[x]) return false
            }
        }
        return true
    }

    fun take(column: Int, row: Int, tile: TileCells) {
        while (taken.size < row + tile.rows) taken.add(BooleanArray(columns))
        for (y in row until row + tile.rows) {
            for (x in column until column + tile.columns) taken[y][x] = true
        }
    }
}

/** Places each tile in the first free spot, so smaller tiles fill the gaps next to bigger ones. */
fun packTiles(tiles: List<TileCells>, columns: Int): List<TilePlacement> {
    val grid = CellGrid(columns)
    return tiles.map { checkNotNull(grid.place(it, Int.MAX_VALUE)) }
}

fun placeTiles(tiles: List<TileCells>, slots: List<TileSlot?>, columns: Int): List<TilePlacement> {
    val fixed = HashMap<Int, TilePlacement>()
    tiles.forEachIndexed { index, tile ->
        val slot = slots[index] ?: return@forEachIndexed
        val place =
            TilePlacement(
                slot.column.coerceIn(0, columns - tile.columns),
                slot.row.coerceAtLeast(0),
                tile.columns,
                tile.rows,
            )
        if (fixed.values.none { it.overlaps(place) }) fixed[index] = place
    }
    val room = tiles.indices.sumOf { if (it in fixed) 0L else tiles[it].rows.toLong() }
    val placed = HashMap(fixed.closeRows(room))
    val grid = CellGrid(columns)
    placed.values.forEach { grid.take(it.column, it.row, TileCells(it.columns, it.rows)) }
    tiles.forEachIndexed { index, tile ->
        if (index !in placed) placed[index] = checkNotNull(grid.place(tile, Int.MAX_VALUE))
    }
    val closed = placed.closeRows()
    return tiles.indices.map { closed.getValue(it) }
}

internal fun TilePlacement.overlaps(other: TilePlacement): Boolean =
    column < other.column + other.columns &&
        other.column < column + columns &&
        row - other.row < other.rows &&
        other.row - row < rows

internal fun <K> Map<K, TilePlacement>.closeRows(keep: Long = 0): Map<K, TilePlacement> {
    var end = 0L
    var closed = 0L
    return entries
        .sortedBy { it.value.row }
        .associate { (key, place) ->
            if (place.row - end > keep) closed += place.row - end - keep
            end = maxOf(end, place.row.toLong() + place.rows)
            key to place.copy(row = (place.row - closed).toInt())
        }
}

fun List<TilePlacement>.isBeside(index: Int, other: Int): Boolean {
    val a = getOrNull(minOf(index, other)) ?: return false
    val b = getOrNull(maxOf(index, other)) ?: return false
    return a.row == b.row && a.rows == b.rows && a.column + a.columns == b.column
}

/** Splits [tiles] into pages of [rows] rows. The result holds the tile indexes of each page. */
fun paginateTiles(tiles: List<TileCells>, columns: Int, rows: Int): List<List<Int>> {
    if (tiles.isEmpty()) return emptyList()
    val pages = mutableListOf(mutableListOf<Int>())
    var grid = CellGrid(columns)
    tiles.forEachIndexed { index, tile ->
        val fitted = tile.copy(rows = tile.rows.coerceAtMost(rows))
        if (grid.place(fitted, rows) == null) {
            grid = CellGrid(columns)
            grid.place(fitted, rows)
            pages.add(mutableListOf())
        }
        pages.last().add(index)
    }
    return pages
}

fun packPages(tiles: List<TileCells>, columns: Int, rows: Int): List<TilePlacement> {
    val places = HashMap<Int, TilePlacement>()
    var top = 0
    paginateTiles(tiles, columns, rows).forEach { page ->
        val packed = packTiles(page.map { tiles[it] }, columns)
        page.forEachIndexed { at, index ->
            places[index] = packed[at].copy(row = top + packed[at].row)
        }
        top += packed.maxOf { it.row + it.rows }
    }
    return tiles.indices.map { places.getValue(it) }
}

fun pageTiles(placements: List<TilePlacement>, rows: Int): List<List<Int>> {
    val total = placements.maxOfOrNull { it.row + it.rows } ?: 0
    val order =
        placements.indices.sortedWith(compareBy({ placements[it].row }, { placements[it].column }))
    val pages = mutableListOf<List<Int>>()
    var start = 0
    while (start < total) {
        val full = if (total - start > rows) start + rows.coerceAtLeast(1) else total
        var end = full
        while (end > start && placements.crossed(end)) end--
        if (end == start) {
            end = full
            while (placements.crossed(end)) end++
        }
        pages.add(order.filter { placements[it].row in start until end })
        start = end
    }
    return pages
}

private fun List<TilePlacement>.crossed(row: Int): Boolean =
    any { it.row < row && row < it.row + it.rows }

fun List<TilePlacement>.freeSpot(tile: TileCells, columns: Int): TilePlacement {
    val grid = CellGrid(columns)
    forEach { grid.take(it.column, it.row, TileCells(it.columns, it.rows)) }
    return checkNotNull(grid.place(tile, Int.MAX_VALUE))
}

/** The cells of the tile [spec], on a grid of [columns] columns. */
fun QsTweaks.cellsOf(
    spec: String,
    theme: QsStyle,
    isLarge: Boolean,
    largeSpan: Int,
    columns: Int,
): TileCells {
    val shape = shapeFrom ?: theme
    val module = QsModules[spec]
    if (module != null) return module.cellsIn(this, shape, columns)
    val long = TileCells(largeSpan.coerceAtMost(columns), 1)
    val own = tiles[spec]
    val auto =
        when {
            sizing == QsTileSizing.LONG -> long
            sizing == QsTileSizing.ICON -> TileCells(1, 1)
            !shape.uniformTiles && isLarge -> long
            else -> TileCells(1, 1)
        }
    return TileCells(
        (own?.columns ?: auto.columns).coerceIn(1, columns),
        (own?.rows ?: auto.rows).coerceAtLeast(1),
    )
}

/**
 * The tweaks after [spec]'s corner was dragged to [columns] by [rows] cells on a grid of
 * [gridColumns]. The player and the slider tiles keep their named sizes, so the nearest one is picked.
 */
fun QsTweaks.resized(
    spec: String,
    theme: QsStyle,
    columns: Int,
    rows: Int,
    gridColumns: Int,
): QsTweaks {
    val module = QsModules[spec]
    if (module != null) return module.resized(this, shapeFrom ?: theme, columns, rows, gridColumns)
    return withTile(spec) { it.copy(columns = columns, rows = rows.takeIf { r -> r > 1 }) }
}

/**
 * The columns of the Remix grid: the columns tweak wins over the count of the look the tiles take
 * their shape from. The grid and the pager both use it, so they cut the same rows.
 */
fun QsTweaks.remixColumns(theme: QsStyle, base: Int): Int =
    columns ?: (shapeFrom ?: theme).columns(base)

/**
 * The rows of a Remix QS page: everything on one page when the panel scrolls, else the rows tweak,
 * else [base], the rows set in Settings. The pager and the collapsed panel both use it, so the
 * collapsed panel keeps showing the first rows of the first page.
 */
fun QsTweaks.remixRowsPerPage(base: Int): Int =
    if (scroll) ONE_PAGE_ROWS else (rowsPerPage ?: base).coerceAtLeast(1)

/** The rows of a page that holds every tile. */
const val ONE_PAGE_ROWS = 1000
