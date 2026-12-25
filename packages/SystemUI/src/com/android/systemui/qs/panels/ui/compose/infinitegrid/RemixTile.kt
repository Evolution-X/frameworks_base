/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import android.content.Context
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import android.service.quicksettings.Tile.STATE_UNAVAILABLE
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.trace
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.compose.animation.Expandable
import com.android.compose.animation.bounceable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.animation.scene.ContentScope
import com.android.compose.ui.graphics.drawInOverlay
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.mechanics.compose.modifier.verticalFadeContentReveal
import com.android.mechanics.compose.modifier.verticalTactileSurfaceReveal
import com.android.mechanics.effects.VerticalTactileSurfaceRevealEffect
import com.android.systemui.Flags
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionAnimator.Companion.dynamicTargetResolutionEnabled
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.flags.QsDetailedView
import com.android.systemui.qs.panels.shared.model.LocalQsGlass
import com.android.systemui.qs.panels.shared.model.LocalQsGlassTune
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsGlass
import com.android.systemui.qs.panels.shared.model.QsModules
import com.android.systemui.qs.panels.shared.model.QsOffFill
import com.android.systemui.qs.panels.shared.model.QsOnFill
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTileDepth
import com.android.systemui.qs.panels.ui.compose.BounceableInfo
import com.android.systemui.qs.panels.ui.compose.Tooltip
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileUiState
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toIconProvider
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.style.glassPress
import com.android.systemui.qs.shared.style.glassRim
import com.android.systemui.qs.tunable.qsTileRevealTunableAsState
import com.android.systemui.qs.ui.compose.borderOnFocus
import kotlinx.coroutines.CoroutineScope
import platform.test.motion.compose.values.motionTestValues

/** Whether the QS panel is in the Remix style. RemixQsTheme provides it. */
internal val LocalRemixQsStyle = compositionLocalOf { false }

/**
 * A tile of the Remix QS panel style, ported from ResurrectedRemix. The look of the tile (shape,
 * colors, layout, glow, outline) comes from the [QsStyle] in [LocalQsStyle]; clicks, haptics, the
 * bounce and the reveal effect work as in the other styles.
 */
@Composable
fun ContentScope.RemixTile(
    tile: TileViewModel,
    iconOnly: Boolean,
    squishiness: () -> Float,
    coroutineScope: CoroutineScope,
    bounceableInfo: BounceableInfo,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    requestToggleTextFeedback: (TileSpec) -> Unit = {},
    detailsViewModel: DetailsViewModel?,
    enableRevealEffect: Boolean = false,
    rows: Int = 1,
    height: Dp? = null,
) {
    trace(tile.traceName) {
        val currentBounceableInfo by rememberUpdatedState(bounceableInfo)
        val resources = resources()

        val uiState by
            produceState(tile.currentState.toUiState(resources), tile, resources) {
                tile.state.collect { value = it.toUiState(resources) }
            }
        val isClickable = uiState.handlesMainClick

        val icon by
            produceState(tile.currentState.toIconProvider(), tile) {
                tile.state.collect { value = it.toIconProvider() }
            }

        val tweaks = LocalQsTweaks.current
        val tileTweak = tweaks.tiles[tile.spec.spec]
        // The sliders, the sound modes and the network card draw their own content.
        val body = QsModules[tile.spec.spec]?.body?.invoke(tweaks, iconOnly, isVisible)
        val volume = body as? VolumeTileState
        // They are drawn as an off tile, and the fill of a slider is the level.
        val paintState = if (body != null) uiState.copy(visualState = STATE_INACTIVE) else uiState
        val shape = tileShapeStyle()
        val paint = tilePaintStyle()
        val glass = LocalQsGlass.current
        val tune = LocalQsGlassTune.current
        val look = tileLook(shape)
        val active = paintState.visualState == STATE_ACTIVE
        val ownColor = tileTweak?.color?.let { Color(it) }
        val tone = ownColor ?: tweaks.accent?.let { Color(it) }
        val layout =
            tileLayout(shape, tweaks.label, tileTweak?.hideLabel == true, iconOnly, rows)
        // An Origin tile is a round chip with its label under it, not a filled tile.
        val originChip =
            shape == QsStyle.ORIGIN &&
                iconOnly &&
                body == null &&
                tweaks.iconBacking == null &&
                (layout == TileLayout.Under || layout == TileLayout.Icon)
        val chipFills =
            originChip ||
                layout == TileLayout.Under &&
                    (shape == QsStyle.CIRCLES ||
                        shape == QsStyle.SHAPES ||
                        shape == QsStyle.ORIGIN && iconOnly)
        val chipShape =
            tweaks.iconBacking.chipShape(uiState.label)
                ?: CircleShape.takeIf {
                    active &&
                        !chipFills &&
                        tweaks.iconBacking == null &&
                        tweaks.onFill == QsOnFill.ICON
                }
        val colors =
            RemixTileDefaults.getColorForState(paintState, iconOnly, paint, tone)
                .let { if (body != null) it.withLevelTrack(paint) else it }
                .withFills(tweaks, paintState.visualState, tone, ownColor != null, chipFills)
                .withBacking(tweaks.iconBacking, active, tone)
                .let {
                    if (
                        paint == QsStyle.STOCK &&
                            tone == null &&
                            glass != QsGlass.SOLID &&
                            paintState.visualState == STATE_UNAVAILABLE
                    ) {
                        RemixTileDefaults.unavailableGlassTileColors()
                    } else {
                        it
                    }
                }
                .let {
                    if (active && paint == QsStyle.ORIGIN) it else it.glassy(glass, active, tune)
                }
        val hapticsViewModel: TileHapticsViewModel? =
            if (rememberTileHaptic()) {
                rememberViewModel(traceName = "TileHapticsViewModel") {
                    tileHapticsViewModelFactory.create(tile)
                }
            } else {
                null
            }

        val tileShape by RemixTileDefaults.animateTileShapeAsState(paintState, look)
        val decorShape = if (originChip) CircleShape else tileShape
        val decorRadius = if (originChip) OriginChip / 2 else look.activeRadius
        // A picked fill replaces the theme's outline and glow.
        val repainted =
            if (active) tweaks.onFill != null || ownColor != null else tweaks.offFill != null
        val styleModifier =
            when {
                tweaks.glow != null ->
                    Modifier.tweakGlow(active, decorRadius, tweaks.glow, tone)
                repainted -> Modifier
                paint == QsStyle.GLASS -> Modifier.glassGlow(active, decorRadius, tone)
                paint == QsStyle.NEON -> Modifier.neonGlow(active, decorRadius, tone)
                else -> Modifier
            }.then(
                when {
                    tweaks.depth == QsTileDepth.FLAT -> Modifier
                    tweaks.depth == QsTileDepth.RAISED -> Modifier.softRaise(active, decorShape)
                    repainted -> Modifier
                    paint == QsStyle.SOFT -> Modifier.softRaise(active, decorShape)
                    else -> Modifier
                }
            )
        val see = glassAlphas(glass, tune)?.first ?: 1f
        val fillModifier =
            when {
                active && tweaks.onFill == QsOnFill.GRADIENT && !chipFills ->
                    Modifier.remixFill(true, see, tone)
                active && tweaks.onFill == QsOnFill.OUTLINE ->
                    Modifier.styleOutline(true, decorShape, Color.Transparent, 1.5.dp, tone)
                !active && tweaks.offFill == QsOffFill.OUTLINE ->
                    Modifier.styleOutline(false, decorShape, Color.White.copy(alpha = .18f), 1.dp)
                repainted -> Modifier
                paint == QsStyle.REMIX -> Modifier.remixFill(active, see, tone)
                // Liquid Glass draws its own rim.
                paint == QsStyle.GLASS && glass != QsGlass.LIQUID ->
                    Modifier.glassBorder(active, decorShape, tone)
                paint == QsStyle.NEON ->
                    Modifier.styleOutline(
                        active,
                        decorShape,
                        Color.White.copy(alpha = .12f),
                        if (active) 1.5.dp else 1.dp,
                        tone,
                    )
                paint == QsStyle.BLUEPRINT ->
                    Modifier.styleOutline(active, decorShape, Color.White.copy(alpha = .18f), 1.dp, tone)
                paint == QsStyle.SOFT && tweaks.depth != QsTileDepth.FLAT ->
                    Modifier.softInset(active, decorShape)
                else -> Modifier
            }
        val levelModifier =
            if (volume != null) volumeLevelModifier(volume, tweaks, iconOnly, rows) else Modifier
        // Dragging brightness pops the tile out over the faded shade, on the stock bar's backing.
        val mirrored = volume?.mirrored == true
        val animatedColor by
            animateColorAsState(
                if (mirrored) ContainerColors.defaultContainerColor else colors.background,
                label = "QSTileBackgroundColor",
            )
        val isDualTarget = uiState.handlesToggleClick
        // A tile that only shows its icon toggles on tap, whatever its size.
        val tapToggles = iconOnly || layout == TileLayout.Icon
        val interactionSource = remember { MutableInteractionSource() }
        // Bounce the tile's container if it is toggleable and is not a large
        // dual target tile. These don't toggle on main click.
        val bounceContainer = uiState.isToggleable && (tapToggles || !isDualTarget)

        // Evolution X Liquid Glass: the blur region and lit rim of the glass, and its press.
        val glassModifier =
            if (glass == QsGlass.LIQUID) {
                (if (tune.sheen) Modifier.liquidSheen(decorShape) else Modifier)
                    .glassRim(decorShape)
                    .glassPress()
            } else {
                Modifier
            }

        val surfaceRevealModifier: Modifier
        val contentRevealModifier: Modifier
        if (enableRevealEffect) {
            val animatedCornerRadius by
                animateDpAsState(RemixTileDefaults.tileRadius(uiState, look))

            val tunable by qsTileRevealTunableAsState()
            surfaceRevealModifier =
                Modifier.verticalTactileSurfaceReveal(
                    effectSpec =
                        remember(tunable) {
                            VerticalTactileSurfaceRevealEffect(
                                maxCornerSize = { animatedCornerRadius },
                                guaranteeDistance = tunable.guaranteeDistanceDp.dp,
                                phase1HeightMin = tunable.phase1HeightMinDp.dp,
                                phase1MarginX = tunable.phase1MarginXDp.dp,
                                phase1FractionalInput = tunable.phase1FractionalInput,
                                phase2HeightPercentStart = tunable.phase2HeightPercentStart,
                                phase2FractionalInput = tunable.phase2FractionalInput,
                            )
                        },
                    label = tile.traceName,
                )

            contentRevealModifier = Modifier.verticalFadeContentReveal(label = tile.traceName)
        } else {
            surfaceRevealModifier = Modifier
            contentRevealModifier = Modifier
        }

        val expandable =
            if (dynamicTargetResolutionEnabled()) tile.expandable
            else remember { Expandable.empty() }
        Tooltip(
            text = uiState.label,
            modifier = modifier,
            enabled = Flags.enableQsTileTooltips(),
        ) { modifier ->
            val squishGaps =
                with(LocalDensity.current) {
                    ((height ?: look.height) - look.height * rows).roundToPx()
                }
            RemixTileExpandable(
                expandable = expandable,
                color = { animatedColor },
                // The bare chip has no surface around it, whose corners would cut into the label.
                shape = if (originChip) RectangleShape else tileShape,
                squishiness = squishiness,
                squishGaps = { squishGaps },
                hapticsViewModel = hapticsViewModel,
                glassModifier = if (originChip) Modifier else glassModifier,
                modifier =
                    modifier
                        .then(if (mirrored) Modifier.drawInOverlay() else Modifier)
                        .then(surfaceRevealModifier)
                        .then(if (originChip) Modifier else styleModifier)
                        .borderOnFocus(
                            color = MaterialTheme.colorScheme.secondary,
                            tileShape.topEnd,
                        )
                        .sysuiResTag("tile_expandable")
                        .fillMaxWidth()
                        .bounceable(
                            currentBounceableInfo.bounceable,
                            currentBounceableInfo.previousTile,
                            currentBounceableInfo.nextTile,
                            orientation = Orientation.Horizontal,
                            bounceEnd = currentBounceableInfo.bounceEnd,
                            interactionSource = interactionSource,
                        ),
            ) { expandable ->
                // Use main click on long press for small, available dual target tiles.
                // Open settings otherwise.
                val useLongClickToSettings = !(tapToggles && isDualTarget && isClickable)
                val longClick: (() -> Unit)? =
                    {
                            hapticsViewModel?.setTileInteractionState(
                                TileHapticsViewModel.TileInteractionState.LONG_CLICKED
                            )

                            if (useLongClickToSettings) {
                                tile.settingsClick(expandable)
                            } else {
                                val hasDetails =
                                    QsDetailedView.isEnabled &&
                                        detailsViewModel?.onTileClicked(tile.spec) == true
                                if (!hasDetails) {
                                    tile.mainClick(expandable)
                                }
                            }
                        }
                        .takeIf { !useLongClickToSettings || uiState.handlesSettingsClick }

                TileContainer(
                    interactionSource = interactionSource.takeIf { volume == null },
                    onClick = onClick@{
                            if (volume != null) {
                                volume.onTap()
                                hapticsViewModel?.setTileInteractionState(
                                    TileHapticsViewModel.TileInteractionState.CLICKED
                                )
                                return@onClick
                            }
                            if (!isClickable) return@onClick

                            if (tapToggles && isDualTarget) {
                                tile.toggleClick()
                            } else {
                                val hasDetails =
                                    QsDetailedView.isEnabled &&
                                        detailsViewModel?.onTileClicked(tile.spec) == true
                                if (hasDetails) return@onClick

                                // For those tile's who doesn't have a detailed view, process with
                                // their `onClick` behavior.
                                tile.mainClick(expandable)
                            }

                            // Side effects of the click
                            hapticsViewModel?.setTileInteractionState(
                                TileHapticsViewModel.TileInteractionState.CLICKED
                            )

                            coroutineScope.launch {
                                // Bounce the content of the tile if we're not animating the
                                // container.
                                if (!bounceContainer) {
                                    currentBounceableInfo.bounceable.animateContentBounce(tapToggles)
                                }
                            }
                            if (uiState.isToggleable && tapToggles) {
                                // And show footer text feedback for icons
                                requestToggleTextFeedback(tile.spec)
                            }
                        },
                    onLongClick = longClick,
                    accessibilityUiState = uiState.accessibilityUiState,
                    iconOnly = tapToggles,
                    isDualTarget = isDualTarget,
                    enabled = isClickable || longClick != null || volume != null,
                    height = height ?: look.height,
                    modifier =
                        (if (originChip) Modifier else fillModifier)
                            .then(levelModifier)
                            .then(contentRevealModifier),
                ) {
                    val iconProvider: Context.() -> Icon = {
                        tileTweak?.icon?.let { name ->
                            QsTileIcons[name]?.let { Icon.Resource(it, null) }
                        } ?: getTileIcon(icon = icon)
                    }
                    val iconBounce =
                        Modifier.bounceScale { currentBounceableInfo.bounceable.iconBounceScale }
                    val label = if (look.caps) uiState.label.uppercase() else uiState.label
                    val secondaryLabel =
                        when {
                            !tweaks.secondLine -> ""
                            look.caps -> uiState.secondaryLabel.uppercase()
                            else -> uiState.secondaryLabel
                        }
                    val secondaryClick: (() -> Unit)? =
                        {
                                hapticsViewModel?.setTileInteractionState(
                                    TileHapticsViewModel.TileInteractionState.CLICKED
                                )
                                tile.toggleClick()
                            }
                            .takeIf { isDualTarget && !tapToggles }
                    if (body != null) {
                        with(body) { Content(colors, look, paint, iconOnly, rows, longClick) }
                    } else when (layout) {
                        TileLayout.Under ->
                            when {
                                chipShape != null ->
                                    BackedUnderTileContent(
                                        label = label,
                                        iconProvider = iconProvider,
                                        colors = colors,
                                        shape = chipShape,
                                        iconSize = look.smallIconSize,
                                        iconModifier = iconBounce,
                                    )
                                shape == QsStyle.SHAPES && tweaks.iconBacking == null ->
                                    ShapeTileContent(
                                        label = label,
                                        iconProvider = iconProvider,
                                        colors = colors,
                                        active = active,
                                        iconSize = look.smallIconSize,
                                        iconModifier = iconBounce,
                                    )
                                shape == QsStyle.CIRCLES && tweaks.iconBacking == null ->
                                    CircleTileContent(
                                        label = label,
                                        iconProvider = iconProvider,
                                        colors = colors,
                                        iconSize = look.smallIconSize,
                                        iconModifier = iconBounce,
                                    )
                                originChip ->
                                    OriginTileContent(
                                        label = label,
                                        iconProvider = iconProvider,
                                        colors = colors,
                                        iconSize = look.smallIconSize,
                                        room = height ?: look.height,
                                        glass = glassModifier.then(fillModifier),
                                        iconModifier = iconBounce,
                                        decor = styleModifier,
                                    )
                                else ->
                                    RemixClassicTileContent(
                                        label = label,
                                        iconProvider = iconProvider,
                                        colors = colors,
                                        iconSize = look.smallIconSize,
                                        iconModifier = iconBounce,
                                    )
                            }
                        TileLayout.Stack ->
                            CardTileContent(
                                label = label,
                                secondaryLabel = secondaryLabel,
                                iconProvider = iconProvider,
                                colors = colors,
                                look = look,
                                iconModifier = iconBounce,
                                chipShape = chipShape ?: CircleShape,
                                toggleClick = secondaryClick,
                                onLongClick = longClick,
                            )
                        TileLayout.Duo ->
                            DuoTileContent(
                                label = label,
                                secondaryLabel = secondaryLabel,
                                iconProvider = iconProvider,
                                colors = colors,
                                look = look,
                                accessibilityUiState = uiState.accessibilityUiState,
                                toggleClick = secondaryClick,
                                onLongClick = longClick,
                                iconModifier = iconBounce,
                            )
                        TileLayout.Icon ->
                            if (chipShape != null) {
                                BackedIcon(
                                    iconProvider = iconProvider,
                                    colors = colors,
                                    shape = chipShape,
                                    chipSize = minOf(look.smallIconSize + 22.dp, look.height - 8.dp),
                                    iconSize = look.smallIconSize,
                                    modifier = Modifier.align(Alignment.Center).then(iconBounce),
                                )
                            } else if (originChip) {
                                OriginTileContent(
                                    label = null,
                                    iconProvider = iconProvider,
                                    colors = colors,
                                    iconSize = look.smallIconSize,
                                    room = height ?: look.height,
                                    glass = glassModifier.then(fillModifier),
                                    iconModifier = iconBounce,
                                    decor = styleModifier,
                                )
                            } else {
                                SmallTileContent(
                                    iconProvider = iconProvider,
                                    color = colors.icon,
                                    size = { look.smallIconSize },
                                    modifier = Modifier.align(Alignment.Center).then(iconBounce),
                                )
                            }
                        TileLayout.Row -> {
                            val stockIconShape by
                                RemixTileDefaults.animateIconShapeAsState(uiState)
                            val iconShape =
                                if (shape == QsStyle.STOCK) stockIconShape else CircleShape
                            LargeTileContent(
                                label = label,
                                secondaryLabel = secondaryLabel,
                                iconProvider = iconProvider,
                                sideDrawable = uiState.sideDrawable,
                                colors = colors,
                                iconShape = iconShape,
                                iconClip = chipShape ?: iconShape,
                                alwaysBacked = chipShape != null || shape == QsStyle.ORIGIN,
                                toggleClick = secondaryClick,
                                onLongClick = longClick,
                                accessibilityUiState = uiState.accessibilityUiState,
                                squishiness = squishiness,
                                isVisible = isVisible,
                                textScale = { currentBounceableInfo.bounceable.textBounceScale },
                                toggleSize = look.toggleSize,
                                iconSize = look.largeIconSize,
                                labelStyle = look.labelStyle,
                                secondaryLabelStyle = look.secondaryLabelStyle,
                                showChevron = shape == QsStyle.CIRCLES && isDualTarget,
                                modifier =
                                    Modifier.largeTilePadding(
                                        isDualTarget = uiState.handlesSettingsClick
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemixTileExpandable(
    expandable: Expandable,
    color: () -> Color,
    shape: Shape,
    squishiness: () -> Float,
    hapticsViewModel: TileHapticsViewModel?,
    modifier: Modifier = Modifier,
    glassModifier: Modifier = Modifier,
    squishGaps: () -> Int = { 0 },
    content: @Composable (Expandable) -> Unit,
) {
    Expandable(
        expandable = expandable,
        controller = rememberExpandableController(color = color, shape = shape),
        modifier =
            modifier
                .clip(shape)
                .motionTestValues { squishiness() exportAs TileMotionTestKeys.Squishness }
                .verticalSquish(squishGaps, squishiness)
                .then(glassModifier),
        useModifierBasedImplementation = true,
    ) {
        content(hapticsViewModel?.createStateAwareExpandable(it) ?: it)
    }
}

/** What a tile draws in place of its icon and label, like a slider or the network card. */
internal interface QsModuleBody {
    @Composable
    fun BoxScope.Content(
        colors: TileColors,
        look: TileLook,
        paint: QsStyle,
        iconOnly: Boolean,
        rows: Int,
        onLongClick: (() -> Unit)?,
    )
}

/** The colors of a tile that is a chip inside the network card. */
@Composable
@ReadOnlyComposable
internal fun chipColors(uiState: TileUiState, tone: Color?, ownColor: Boolean): TileColors {
    val tweaks = LocalQsTweaks.current
    val paint = tilePaintStyle()
    val active = uiState.visualState == STATE_ACTIVE
    val colors =
        RemixTileDefaults.getColorForState(uiState, true, paint, tone)
            .withFills(tweaks, uiState.visualState, tone, ownColor, true)
            .withBacking(tweaks.iconBacking, active, tone)
    return if (active && paint == QsStyle.ORIGIN) colors
    else colors.glassy(LocalQsGlass.current, active, LocalQsGlassTune.current)
}

/** How much of its content a tile that cannot be used keeps on Liquid Glass. */
private const val UnavailableGlassContentAlpha = 0.55f

/** The colors and corner radii of the Remix tiles. */
internal object RemixTileDefaults {
    @Composable
    @ReadOnlyComposable
    fun activeTileColors(): TileColors =
        TileColors(
            background = MaterialTheme.colorScheme.primary,
            iconBackground = MaterialTheme.colorScheme.primary,
            label = MaterialTheme.colorScheme.onPrimary,
            secondaryLabel = MaterialTheme.colorScheme.onPrimary,
            icon = MaterialTheme.colorScheme.onPrimary,
        )

    /** An active tile with dual target only show the active color on the icon */
    @Composable
    @ReadOnlyComposable
    fun activeDualTargetTileColors(): TileColors =
        TileColors(
            background = LocalAndroidColorScheme.current.surfaceEffect1,
            iconBackground = MaterialTheme.colorScheme.primary,
            label = MaterialTheme.colorScheme.onSurface,
            secondaryLabel = MaterialTheme.colorScheme.onSurface,
            icon = MaterialTheme.colorScheme.onPrimary,
        )

    @Composable
    @ReadOnlyComposable
    fun inactiveDualTargetTileColors(): TileColors =
        TileColors(
            background = LocalAndroidColorScheme.current.surfaceEffect1,
            iconBackground = LocalAndroidColorScheme.current.surfaceEffect2,
            label = MaterialTheme.colorScheme.onSurface,
            secondaryLabel = MaterialTheme.colorScheme.onSurface,
            icon = MaterialTheme.colorScheme.onSurface,
        )

    @Composable
    @ReadOnlyComposable
    fun inactiveTileColors(): TileColors =
        TileColors(
            background = LocalAndroidColorScheme.current.surfaceEffect1,
            iconBackground = Color.Transparent,
            label = MaterialTheme.colorScheme.onSurface,
            secondaryLabel = MaterialTheme.colorScheme.onSurface,
            icon = MaterialTheme.colorScheme.onSurface,
        )

    /**
     * A tile that cannot be used on Liquid Glass keeps the surface of an off tile and dims only its
     * content. The stock 18% surface and 38% grey disappear over the blurred shade once the glass
     * thins the surface out. The content follows the theme, so it stays readable on a light shade.
     */
    @Composable
    @ReadOnlyComposable
    fun unavailableGlassTileColors(): TileColors {
        val content = MaterialTheme.colorScheme.onSurface.copy(alpha = UnavailableGlassContentAlpha)
        return TileColors(
            background = LocalAndroidColorScheme.current.surfaceEffect1,
            iconBackground = Color.Transparent,
            label = content,
            secondaryLabel = content,
            icon = content,
        )
    }

    @Composable
    @ReadOnlyComposable
    fun unavailableTileColors(): TileColors {
        val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = .18f)
        val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f)
        return TileColors(
            background = surfaceColor,
            iconBackground = surfaceColor,
            label = onSurfaceVariantColor,
            secondaryLabel = onSurfaceVariantColor,
            icon = onSurfaceVariantColor,
        )
    }

    @Composable
    @ReadOnlyComposable
    fun getColorForState(
        uiState: TileUiState,
        iconOnly: Boolean,
        style: QsStyle = QsStyle.STOCK,
        tone: Color? = null,
    ): TileColors {
        styledTileColors(style, uiState.visualState, iconOnly, tone)?.let {
            return it
        }
        return when (uiState.visualState) {
            STATE_ACTIVE ->
                if (uiState.handlesToggleClick && !iconOnly) activeDualTargetTileColors()
                else activeTileColors()
            STATE_INACTIVE ->
                if (uiState.handlesToggleClick && !iconOnly) inactiveDualTargetTileColors()
                else inactiveTileColors()
            else -> unavailableTileColors()
        }
    }

    @Composable
    fun iconRadius(uiState: TileUiState): Dp =
        when (uiState.visualState) {
            STATE_ACTIVE -> CommonTileDefaults.ActiveIconCornerRadius
            else -> CommonTileDefaults.InactiveIconCornerRadius
        }

    @Composable
    fun tileRadius(uiState: TileUiState, look: TileLook? = null): Dp =
        when (uiState.visualState) {
            STATE_ACTIVE -> look?.activeRadius ?: CommonTileDefaults.ActiveTileCornerRadius
            else -> look?.inactiveRadius ?: CommonTileDefaults.InactiveTileCornerRadius
        }

    @Composable
    fun animateIconShapeAsState(uiState: TileUiState): State<RoundedCornerShape> =
        animateShapeAsState(iconRadius(uiState), "QSTileIconCornerRadius")

    @Composable
    fun animateTileShapeAsState(
        uiState: TileUiState,
        look: TileLook? = null,
    ): State<RoundedCornerShape> =
        animateShapeAsState(tileRadius(uiState, look), "QSTileCornerRadius")

    @Composable
    fun animateShapeAsState(targetValue: Dp, label: String): State<RoundedCornerShape> {
        val animatedCornerRadius by animateDpAsState(targetValue = targetValue, label = label)

        return remember {
            val corner =
                object : CornerSize {
                    override fun toPx(shapeSize: Size, density: Density): Float {
                        return with(density) { animatedCornerRadius.toPx() }
                    }
                }
            mutableStateOf(RoundedCornerShape(corner))
        }
    }
}
