/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

enum class PushDirection {
    RIGHT,
    DOWN,
    LEFT,
    UP;

    val opposite: PushDirection
        get() = entries[(ordinal + 2) % entries.size]

    val horizontal: Boolean
        get() = this == RIGHT || this == LEFT
}

data class TileMetrics(
    val cellWidth: Float,
    val cellHeight: Float,
    val gapX: Float,
    val gapY: Float,
)

data class TileGhost(val left: Float, val top: Float, val right: Float, val bottom: Float)

fun <K> TileMetrics.snapTile(
    layout: Map<K, TilePlacement>,
    ghost: TileGhost,
    tile: TileCells,
    columns: Int,
    rows: Int,
): TilePlacement {
    val bottom = layout.values.maxOfOrNull { it.row + it.rows } ?: 0
    val column =
        snap(ghost.left, ghost.right, tile.columns, cellWidth, gapX, columns - tile.columns)
    val last = minOf(bottom + tile.rows, rows - tile.rows)
    val row = snap(ghost.top, ghost.bottom, tile.rows, cellHeight, gapY, last)
    val target = TilePlacement(column, row, tile.columns, tile.rows)
    if (layout.values.any { it.row < row + tile.rows && row < it.row + it.rows }) return target
    val floor = layout.values.filter { it.row < row }.maxOfOrNull { it.row + it.rows } ?: 0
    return target.copy(row = minOf(row, floor))
}

fun <K> TileMetrics.dragTile(
    layout: Map<K, TilePlacement>,
    from: TilePlacement?,
    to: TilePlacement,
    ghost: TileGhost,
    columns: Int,
    rows: Int,
): Map<K, TilePlacement>? {
    val hit = layout.values.filter { it.overlaps(to) }
    if (hit.isEmpty()) return layout.takeIf { to.fits(columns, rows) }
    val box = hit.reduce { a, b -> a.union(b) }
    val dx = centerX(box) - (ghost.left + ghost.right) / 2
    val dy = centerY(box) - (ghost.top + ghost.bottom) / 2
    val moved =
        if (from == null) {
            directionOf(dx, dy)
        } else {
            directionOf(centerX(to) - centerX(from), centerY(to) - centerY(from))
        }
    return pushTiles(layout, to, moved.awayFrom(dx, dy), columns, rows)
}

fun <K> pushTiles(
    layout: Map<K, TilePlacement>,
    target: TilePlacement,
    direction: PushDirection,
    columns: Int,
    rows: Int,
): Map<K, TilePlacement>? {
    if (!target.fits(columns, rows)) return null
    if (layout.values.none { it.overlaps(target) }) return layout
    val tries =
        if (direction.horizontal) {
            listOf(direction, direction.opposite, PushDirection.UP, PushDirection.DOWN)
        } else {
            listOf(direction, direction.opposite)
        }
    return tries.firstNotNullOfOrNull { layout.pushed(target, it, columns, rows) }
}

fun <K> resizeTile(
    layout: Map<K, TilePlacement>,
    tile: K,
    cells: TileCells,
    columns: Int,
    rows: Int,
): Map<K, TilePlacement>? {
    val place = layout[tile] ?: return null
    val sized = place.copy(columns = cells.columns, rows = cells.rows)
    val direction = if (sized.columns > place.columns) PushDirection.RIGHT else PushDirection.DOWN
    return pushTiles(layout - tile, sized, direction, columns, rows)
        ?.plus(tile to sized)
        ?.closeRows()
}

fun <K> pageLayout(places: Map<K, TilePlacement>, page: Collection<K>): Map<K, TilePlacement> {
    val top = page.mapNotNull { places[it]?.row }.minOrNull() ?: 0
    return page
        .mapNotNull { key -> places[key]?.let { key to it.copy(row = it.row - top) } }
        .toMap()
}

fun <K> placePage(
    places: Map<K, TilePlacement>,
    page: Collection<K>,
    layout: Map<K, TilePlacement>,
): Map<K, TilePlacement> {
    val old = page.mapNotNull { places[it] }
    val top = old.minOfOrNull { it.row } ?: return places
    val end = old.maxOf { it.row + it.rows }
    val bottom = layout.values.maxOfOrNull { top + it.row + it.rows } ?: end
    val grow = (bottom - end).coerceAtLeast(0)
    return places
        .mapValues { (key, place) ->
            layout[key]?.let { it.copy(row = top + it.row) }
                ?: if (place.row >= end) place.copy(row = place.row + grow) else place
        }
        .closeRows()
}

private fun <K> Map<K, TilePlacement>.pushed(
    target: TilePlacement,
    direction: PushDirection,
    columns: Int,
    rows: Int,
): Map<K, TilePlacement>? {
    val moved = LinkedHashMap<K, TilePlacement>()
    val queue = ArrayDeque<K>()
    val order = compareBy(direction.order()) { key: K -> getValue(key) }
    fun shove(keys: List<K>, by: TilePlacement): Boolean {
        for (key in keys.sortedWith(order)) {
            var place = getValue(key).clearOf(by, direction)
            var tries = moved.size + 1
            while (tries-- > 0) {
                val hit = moved.values.firstOrNull { it.overlaps(place) } ?: break
                place = place.clearOf(hit, direction)
            }
            if (!place.fits(columns, rows)) return false
            moved[key] = place
            queue.addLast(key)
        }
        return true
    }
    if (!shove(keys.filter { getValue(it).overlaps(target) }, target)) return null
    var steps = 0
    while (queue.isNotEmpty()) {
        if (++steps > MaxPushSteps) return null
        val key = queue.removeFirst()
        val to = moved.getValue(key)
        val swept = getValue(key).union(to)
        if (!shove(keys.filter { it !in moved && getValue(it).overlaps(swept) }, to)) return null
    }
    val result = this + moved
    val placed = result.values + target
    val clash =
        placed.indices.any { a -> (a + 1 until placed.size).any { placed[a].overlaps(placed[it]) } }
    return if (clash) null else result
}

private fun PushDirection.order(): Comparator<TilePlacement> =
    when (this) {
        PushDirection.RIGHT -> compareBy<TilePlacement>({ it.column }, { it.row })
        PushDirection.LEFT -> compareBy<TilePlacement>({ -it.column }, { it.row })
        PushDirection.DOWN -> compareBy<TilePlacement>({ it.row }, { it.column })
        PushDirection.UP -> compareBy<TilePlacement>({ -it.row }, { it.column })
    }

private fun PushDirection.awayFrom(dx: Float, dy: Float): PushDirection {
    val against =
        when (this) {
            PushDirection.RIGHT -> dx < 0f
            PushDirection.LEFT -> dx > 0f
            PushDirection.DOWN -> dy < 0f
            PushDirection.UP -> dy > 0f
        }
    return if (against) opposite else this
}

private fun directionOf(dx: Float, dy: Float): PushDirection {
    val angle = (atan2(dy, dx) * 180f / PI.toFloat() + 360f) % 360f
    return when {
        angle < 45f -> PushDirection.RIGHT
        angle < 135f -> PushDirection.DOWN
        angle < 225f -> PushDirection.LEFT
        angle < 315f -> PushDirection.UP
        else -> PushDirection.RIGHT
    }
}

private fun snap(start: Float, end: Float, span: Int, cell: Float, gap: Float, last: Int): Int {
    val length = span * cell + (span - 1) * gap
    val slots = 0..last.coerceAtLeast(0)
    val best = slots.maxBy { covered(start, end, it * (cell + gap), length) }
    if (covered(start, end, best * (cell + gap), length) > length / 2) return best
    return slots.minBy {
        val from = it * (cell + gap)
        minOf(abs(start - from), abs(end - from - length))
    }
}

private fun covered(start: Float, end: Float, from: Float, length: Float): Float =
    minOf(end, from + length) - maxOf(start, from)

private fun TileMetrics.centerX(place: TilePlacement): Float =
    place.column * (cellWidth + gapX) + (place.columns * (cellWidth + gapX) - gapX) / 2

private fun TileMetrics.centerY(place: TilePlacement): Float =
    place.row * (cellHeight + gapY) + (place.rows * (cellHeight + gapY) - gapY) / 2

private fun TilePlacement.clearOf(other: TilePlacement, direction: PushDirection): TilePlacement =
    when (direction) {
        PushDirection.RIGHT -> copy(column = maxOf(column, other.column + other.columns))
        PushDirection.LEFT -> copy(column = minOf(column, other.column - columns))
        PushDirection.DOWN -> copy(row = maxOf(row, other.row + other.rows))
        PushDirection.UP -> copy(row = minOf(row, other.row - rows))
    }

private fun TilePlacement.union(other: TilePlacement): TilePlacement {
    val left = minOf(column, other.column)
    val top = minOf(row, other.row)
    return TilePlacement(
        left,
        top,
        maxOf(column + columns, other.column + other.columns) - left,
        maxOf(row + rows, other.row + other.rows) - top,
    )
}

private fun TilePlacement.fits(gridColumns: Int, gridRows: Int): Boolean =
    column >= 0 &&
        row >= 0 &&
        column + columns <= gridColumns &&
        (row == 0 || row + rows <= gridRows)

private const val MaxPushSteps = 50
