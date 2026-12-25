/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.android.compose.modifiers.thenIf
import com.android.systemui.qs.panels.shared.model.TileCells
import com.android.systemui.qs.panels.shared.model.TileGhost
import com.android.systemui.qs.panels.shared.model.TileMetrics
import com.android.systemui.qs.panels.shared.model.TilePlacement
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.res.R
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** The open panel, for the customizer in edit mode to show its changes on. */
val LocalQsEditPreview = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/** What the customizer does with the tiles of the preview. */
interface QsPreviewHost {
    fun onTap(spec: TileSpec)

    /** The plus tile was tapped. */
    fun onAdd()

    fun onDragStart(spec: TileSpec)

    /** The finger holding a tile moved to [pointer], in root coordinates. */
    fun onDragTo(pointer: Offset)

    fun onDragEnd(cancelled: Boolean)

    fun onResizeStart(spec: TileSpec)

    /** The corner of [spec] was dragged to [columns] by [rows] cells. */
    fun onResize(spec: TileSpec, columns: Int, rows: Int)
}

/**
 * The tiles inside the preview: which one is picked, their order while one is dragged, and where
 * each sits on screen. The customizer owns it; the grid reads it and reports gestures.
 */
@Stable
class QsPreviewTiles {
    lateinit var host: QsPreviewHost

    /** The tile whose sheet is open. */
    var selected by mutableStateOf<TileSpec?>(null)

    /** A tile the pager should scroll to once, such as one just added. */
    var reveal by mutableStateOf<TileSpec?>(null)

    /** The tiles in the order the panel shows them, moved live while one is dragged. */
    var order by mutableStateOf<List<TileSpec>>(emptyList())

    var dragging by mutableStateOf<TileSpec?>(null)

    /** A drag or a handle resize is on or just ended: the other tiles glide to their places. */
    var settling by mutableStateOf(false)

    /** Where the dragged tile's top start corner is drawn, in root coordinates. */
    var dragCorner by mutableStateOf(Offset.Unspecified)

    /** How far the finger was from that corner when the tile was lifted. */
    var grab = Offset.Zero

    /** The finger is over the top bar: letting go removes the tile. */
    var removeArmed by mutableStateOf(false)

    /** Page flips asked for while a drag waits at an edge: 1 for the next page, -1 for the last. */
    val flips = Channel<Int>(Channel.CONFLATED)

    /** Root bounds of every composed tile, to find the one under a finger. */
    val bounds = HashMap<TileSpec, Rect>()

    /** Root bounds of the pager: its edges flip pages, and only tiles inside it are targets. */
    var pager = Rect.Zero

    var handle = Rect.Zero

    var places by mutableStateOf<Map<TileSpec, TilePlacement>>(emptyMap())

    val grids = ArrayList<QsPreviewGrid>()

    var canFlip: (Int) -> Boolean = { true }

    fun onTap(spec: TileSpec) = host.onTap(spec)

    fun tileAt(point: Offset): TileSpec? =
        if (handle.contains(point) || !pager.contains(point)) {
            null
        } else {
            bounds.entries.firstOrNull { it.value.contains(point) }?.key
        }
}

val LocalQsPreviewTiles = compositionLocalOf<QsPreviewTiles?> { null }

class QsPreviewGrid {
    var coordinates: LayoutCoordinates? = null
    var tiles: List<TileSpec> = emptyList()
    var columns = 0
    var rows = 0
    var metrics = TileMetrics(0f, 0f, 0f, 0f)
    var rtl = false
    var pushed by mutableStateOf<Map<TileSpec, TilePlacement>?>(null)
    var pushedFrom = emptyMap<TileSpec, TilePlacement>()

    val bounds: Rect
        get() =
            coordinates
                ?.takeIf { it.isAttached }
                ?.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }
                ?: Rect.Zero

    fun ghost(corner: Offset, tile: TileCells): TileGhost? {
        val here = coordinates?.takeIf { it.isAttached } ?: return null
        val at = here.localPositionOf(here.findRootCoordinates(), corner)
        if (metrics.cellWidth <= 0f || metrics.cellHeight <= 0f || !at.isFinite) return null
        val pitch = metrics.cellWidth + metrics.gapX
        val width = tile.columns * pitch - metrics.gapX
        val height = tile.rows * (metrics.cellHeight + metrics.gapY) - metrics.gapY
        val left = if (rtl) columns * pitch - metrics.gapX - at.x - width else at.x
        return TileGhost(left, at.y, left + width, at.y + height)
    }
}

/** The page a grid is drawn on, so only the last one ends with the plus tile. */
class QsPreviewPage(val last: Boolean, val rows: Int)

val LocalQsPreviewPage = compositionLocalOf<QsPreviewPage?> { null }

/** Covers [content], so a tap does [onTap] and not what it does in the panel. */
@Composable
fun QsPreviewCover(
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Box {
        content()
        Box(
            Modifier.matchParentSize()
                .then(modifier)
                .clickable(interactionSource = null, indication = null, onClick = onTap)
        )
    }
}

/**
 * One tile of the preview: a tap picks it, a hold lifts it to move, and its corner resizes it.
 * [cellWidth] and [rowHeight] are one grid cell with its gap, in this layout's pixels.
 */
@Composable
fun QsPreviewTile(
    preview: QsPreviewTiles,
    spec: TileSpec,
    columns: Int,
    rows: Int,
    maxColumns: Int,
    cellWidth: Float,
    rowHeight: Float,
    radius: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val selected = preview.selected == spec
    val dragging = preview.dragging == spec
    var tile by remember { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(preview, spec) { onDispose { preview.bounds.remove(spec) } }
    val ring = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(radius)
    Box(
        modifier
            .onGloballyPositioned {
                tile = it
                preview.bounds[spec] =
                    it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    val corner = preview.dragCorner
                    val here = coordinates
                    if (dragging && corner.isSpecified && here != null && here.isAttached) {
                        val at = here.localPositionOf(here.findRootCoordinates(), corner)
                        placeable.placeWithLayer(0, 0) {
                            translationX = at.x
                            translationY = at.y
                            scaleX = LiftScale
                            scaleY = LiftScale
                            shadowElevation = LiftElevation.toPx()
                            this.shape = shape
                        }
                    } else {
                        placeable.place(0, 0)
                    }
                }
            }
            .thenIf(selected && !dragging) { Modifier.border(2.dp, ring, shape) }
    ) {
        content()
        Box(
            Modifier.matchParentSize().pointerInput(preview, spec) {
                detectTapGestures(onTap = { preview.host.onTap(spec) })
            }
        )
        if (selected && !dragging) {
            ResizeHandle(
                preview = preview,
                spec = spec,
                columns = columns,
                rows = rows,
                maxColumns = maxColumns,
                cellWidth = cellWidth,
                rowHeight = rowHeight,
                tile = { tile },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/** The dot in the tile's corner. Dragging it snaps the tile to whole cells. */
@Composable
private fun ResizeHandle(
    preview: QsPreviewTiles,
    spec: TileSpec,
    columns: Int,
    rows: Int,
    maxColumns: Int,
    cellWidth: Float,
    rowHeight: Float,
    tile: () -> LayoutCoordinates?,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(columns to rows)
    val cell by rememberUpdatedState(cellWidth to rowHeight)
    val fill = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onPrimary
    val label = stringResource(R.string.qs_custom_resize)
    var handle by remember { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(preview) { onDispose { preview.handle = Rect.Zero } }
    Box(
        modifier
            .padding(4.dp)
            .size(HandleSize)
            .clip(CircleShape)
            .background(fill)
            .semantics { contentDescription = label }
            .onGloballyPositioned {
                handle = it
                preview.handle = it.boundsInRoot()
            }
            .pointerInput(preview, spec, maxColumns) {
                // Measured from where the tile was when the drag began, so the tile moving or
                // growing under the finger doesn't feed back into the size.
                var origin = Offset.Zero
                var scale = 1f
                var reach = Offset.Zero
                detectDragGestures(
                    onDragStart = { start ->
                        preview.host.onResizeStart(spec)
                        val t = tile()
                        val h = handle
                        if (t != null && h != null) {
                            val bounds = t.boundsInRoot()
                            origin = bounds.topLeft
                            scale = if (t.size.width > 0) bounds.width / t.size.width else 1f
                            val finger = (h.localToRoot(start) - origin) / scale
                            reach = Offset(t.size.width - finger.x, t.size.height - finger.y)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val h = handle ?: return@detectDragGestures
                        val (cellW, rowH) = cell
                        if (cellW > 0f && rowH > 0f) {
                            val finger = (h.localToRoot(change.position) - origin) / scale + reach
                            val wanted =
                                (finger.x / cellW).roundToInt().coerceIn(1, maxColumns) to
                                    (finger.y / rowH).roundToInt().coerceIn(1, MaxRows)
                            if (wanted != current) {
                                preview.host.onResize(spec, wanted.first, wanted.second)
                            }
                        }
                    },
                )
            }
            .drawBehind {
                val inset = 9.dp.toPx()
                val tip = 5.dp.toPx()
                val width = 2.dp.toPx()
                val low = Offset(inset, size.height - inset)
                val high = Offset(size.width - inset, inset)
                drawLine(ink, low, high, width, StrokeCap.Round)
                drawLine(ink, high, Offset(high.x - tip, high.y), width, StrokeCap.Round)
                drawLine(ink, high, Offset(high.x, high.y + tip), width, StrokeCap.Round)
                drawLine(ink, low, Offset(low.x + tip, low.y), width, StrokeCap.Round)
                drawLine(ink, low, Offset(low.x, low.y - tip), width, StrokeCap.Round)
            }
    )
}

fun Modifier.qsPreviewDrag(preview: QsPreviewTiles, area: () -> LayoutCoordinates?): Modifier =
    pointerInput(preview) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val start =
                area()?.takeIf { it.isAttached }?.localToRoot(down.position)
                    ?: return@awaitEachGesture
            val spec = preview.tileAt(start) ?: return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val quit =
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var over = false
                    while (!over) {
                        val change =
                            awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull {
                                it.id == down.id
                            }
                        over =
                            change == null ||
                                !change.pressed ||
                                (change.position - down.position).getDistance() > slop
                    }
                    true
                }
            val slot = preview.bounds[spec]
            if (quit != null || slot == null) return@awaitEachGesture
            preview.grab = start - slot.topLeft
            preview.host.onDragStart(spec)
            preview.host.onDragTo(start)
            var dropped = false
            try {
                while (!dropped) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val lifted = !change.pressed && !change.isConsumed
                    event.changes.forEach { it.consume() }
                    if (lifted) {
                        dropped = true
                    } else if (!change.pressed) {
                        break
                    } else {
                        area()?.takeIf { it.isAttached }?.let {
                            preview.host.onDragTo(it.localToRoot(change.position))
                        }
                    }
                }
            } finally {
                preview.host.onDragEnd(cancelled = !dropped)
            }
        }
    }

/** The dashed plus after the last tile, which opens the tray of tiles to add. */
@Composable
fun QsPlusTile(preview: QsPreviewTiles, radius: Dp, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f)
    val label = stringResource(R.string.qs_custom_add_tile)
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .clickable(onClickLabel = label) { preview.host.onAdd() }
            .drawBehind {
                val stroke =
                    Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
                    )
                val inset = stroke.width / 2
                drawRoundRect(
                    color = color,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke.width, size.height - stroke.width),
                    cornerRadius = CornerRadius(radius.toPx()),
                    style = stroke,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Add, contentDescription = label, tint = color)
    }
}

/** Slides a child of a custom layout to each new spot it is placed at. */
fun Modifier.animatePlacement(): Modifier = composed {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<IntOffset?>(null) }
    var animatable by remember { mutableStateOf<Animatable<IntOffset, AnimationVector2D>?>(null) }
    this.onPlaced { target = it.positionInParent().round() }
        .offset {
            val wanted = target ?: return@offset IntOffset.Zero
            val anim =
                animatable
                    ?: Animatable(wanted, IntOffset.VectorConverter).also { animatable = it }
            if (anim.targetValue != wanted) {
                scope.launch {
                    anim.animateTo(wanted, spring(stiffness = Spring.StiffnessMediumLow))
                }
            }
            anim.value - wanted
        }
}

/** Shows [content] at its real size, shrunk only as far as it takes to fit the height. */
@Composable
fun QsFitToHeight(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.clipToBounds()) { measurables, constraints ->
        val placeable =
            measurables
                .single()
                .measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val scale = if (placeable.height > height) height / placeable.height.toFloat() else 1f
        layout(width, height) {
            placeable.placeWithLayer((width - placeable.width) / 2, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(.5f, 0f)
            }
        }
    }
}

private const val LiftScale = 1.04f
private const val MaxRows = 4
private val LiftElevation = 12.dp
private val HandleSize = 28.dp
