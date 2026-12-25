/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.os.UserHandle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.integerResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.modifiers.thenIf
import com.android.systemui.qs.panels.data.repository.RemixStyleRepository
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsFocusPill
import com.android.systemui.qs.panels.shared.model.QsIconBacking
import com.android.systemui.qs.panels.shared.model.QsMediaArt
import com.android.systemui.qs.panels.shared.model.QsMediaBar
import com.android.systemui.qs.panels.shared.model.QsMediaButtons
import com.android.systemui.qs.panels.shared.model.QsMediaPlace
import com.android.systemui.qs.panels.shared.model.QsMediaTileSize
import com.android.systemui.qs.panels.shared.model.QsModuleSheet
import com.android.systemui.qs.panels.shared.model.QsModules
import com.android.systemui.qs.panels.shared.model.QsNetworkCard
import com.android.systemui.qs.panels.shared.model.QsOffFill
import com.android.systemui.qs.panels.shared.model.QsOnFill
import com.android.systemui.qs.panels.shared.model.QsSliderLayout
import com.android.systemui.qs.panels.shared.model.QsSliderPercent
import com.android.systemui.qs.panels.shared.model.QsSliderPlace
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTileDepth
import com.android.systemui.qs.panels.shared.model.QsTileFont
import com.android.systemui.qs.panels.shared.model.QsTileLabel
import com.android.systemui.qs.panels.shared.model.QsTileSizing
import com.android.systemui.qs.panels.shared.model.QsTileTweak
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.shared.model.QsTweaksCodec
import com.android.systemui.qs.panels.shared.model.QsVolumeLook
import com.android.systemui.qs.panels.shared.model.QsVolumeShow
import com.android.systemui.qs.panels.shared.model.QsVolumeSize
import com.android.systemui.qs.panels.shared.model.QsVolumeSound
import com.android.systemui.qs.panels.shared.model.QsVolumeTap
import com.android.systemui.qs.panels.shared.model.cellsOf
import com.android.systemui.qs.panels.shared.model.resized
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.shared.model.groupAndSort
import com.android.systemui.res.R
import java.text.Normalizer
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import lineageos.providers.LineageSettings

internal enum class CustomizerTab(@StringRes val label: Int) {
    Theme(R.string.qs_custom_tab_theme),
    Layout(R.string.qs_custom_tab_layout),
    Tiles(R.string.qs_custom_tab_tiles),
    Color(R.string.qs_custom_tab_color),
    Mix(R.string.qs_custom_tab_mix),
    Slider(R.string.qs_custom_tab_slider),
    Add(R.string.qs_custom_tab_add),
}

private enum class SliderPlace(@StringRes val label: Int) {
    Top(R.string.qs_custom_slider_top),
    Under(R.string.qs_custom_slider_under),
    ByPlayer(R.string.qs_custom_slider_by_player),
    Off(R.string.qs_custom_off),
}

@get:StringRes
private val QsStyle.label: Int
    get() =
        when (this) {
            QsStyle.STOCK -> R.string.qs_custom_theme_stock
            QsStyle.REMIX -> R.string.qs_custom_theme_remix
            QsStyle.COMPACT -> R.string.qs_custom_theme_compact
            QsStyle.GLASS -> R.string.qs_custom_theme_glass
            QsStyle.CIRCLES -> R.string.qs_custom_theme_circles
            QsStyle.CLASSIC -> R.string.qs_custom_theme_classic
            QsStyle.CARDS -> R.string.qs_custom_theme_cards
            QsStyle.NEON -> R.string.qs_custom_theme_neon
            QsStyle.BENTO -> R.string.qs_custom_theme_bento
            QsStyle.SHAPES -> R.string.qs_custom_theme_shapes
            QsStyle.BLUEPRINT -> R.string.qs_custom_theme_blueprint
            QsStyle.DUO -> R.string.qs_custom_theme_duo
            QsStyle.SOFT -> R.string.qs_custom_theme_soft
            QsStyle.ORIGIN -> R.string.qs_custom_theme_origin
        }

private val Swatches: List<Pair<Long, Int>> =
    listOf(
        0xFF7CACF8 to R.string.qs_custom_color_blue,
        0xFF5FD3BC to R.string.qs_custom_color_teal,
        0xFF8BD48B to R.string.qs_custom_color_green,
        0xFFB69CFF to R.string.qs_custom_color_violet,
        0xFFF28BA8 to R.string.qs_custom_color_rose,
        0xFFFFB870 to R.string.qs_custom_color_amber,
        0xFFE8E8E8 to R.string.qs_custom_color_white,
    )

val LocalQsSearchFocus = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * The customizer docked under the panel in edit mode. With a [tile] tapped it shows that tile's
 * options, otherwise a row of tabs for the whole panel, whose content folds out under the lit one.
 */
@Composable
internal fun QsCustomizerDock(
    repository: RemixStyleRepository,
    tile: EditTileViewModel?,
    allTiles: List<EditTileViewModel>,
    columns: Int,
    tab: CustomizerTab?,
    onTabChange: (CustomizerTab?) -> Unit,
    onRemoveTile: (EditTileViewModel) -> Unit,
    onCloseTile: () -> Unit,
    onAddTile: (TileSpec) -> Unit,
    currentTiles: List<TileSpec>,
    onSetTiles: (List<TileSpec>) -> Unit,
    onFreePlacement: (Boolean) -> Unit,
    onOriginLayout: () -> Unit,
    onResizeTile: (TileSpec, (QsTweaks) -> QsTweaks) -> Unit,
    modifier: Modifier = Modifier,
) {
    val edit: ((QsTweaks) -> QsTweaks) -> Unit = repository::editTweaks
    var typing by remember { mutableStateOf(false) }
    val keyboard = WindowInsets.ime

    BackHandler(enabled = tab != null || tile != null) {
        if (tile != null) onCloseTile() else onTabChange(null)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .thenIf(typing) { Modifier.windowInsetsPadding(keyboard) }
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .animateContentSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        if (tile != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
            ) {
                Text(
                    text = tile.label.text,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (tile.isRemovable) {
                    ActionChip(stringResource(R.string.qs_customize_remove)) { onRemoveTile(tile) }
                    Box(Modifier.width(6.dp))
                }
                Text(
                    text = stringResource(R.string.qs_custom_done),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier =
                        Modifier.clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onCloseTile)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CustomizerTab.entries.forEach { entry ->
                    TabButton(
                        text = stringResource(entry.label),
                        selected = entry == tab,
                        modifier = Modifier.weight(1f),
                    ) {
                        onTabChange(if (tab == entry) null else entry)
                    }
                }
            }
        }
        if (tile != null || tab != null) {
            key(tab, tile?.tileSpec) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(240.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 6.dp),
                ) {
                    val sheet = tile?.let { QsModules[it.tileSpec.spec]?.sheet }
                    val resize: ((QsTweaks) -> QsTweaks) -> Unit = { change ->
                        tile?.let { onResizeTile(it.tileSpec, change) }
                    }
                    when {
                        sheet == QsModuleSheet.MEDIA -> MediaSheet(edit, resize)
                        sheet == QsModuleSheet.VOLUME -> VolumeSheet(edit, resize)
                        sheet == QsModuleSheet.SLIDERS -> SlidersTab(edit, currentTiles, onSetTiles)
                        sheet == QsModuleSheet.NETWORK ->
                            NetworkSheet(columns, allTiles, edit, resize)
                        sheet == QsModuleSheet.FOCUS -> FocusSheet(columns, edit, resize)
                        tile != null -> TileSheet(tile.tileSpec.spec, columns, edit, resize)
                        tab == CustomizerTab.Theme -> ThemeTab(repository)
                        tab == CustomizerTab.Layout ->
                            LayoutTab(columns, edit, onFreePlacement, onOriginLayout)
                        tab == CustomizerTab.Tiles -> TilesTab(edit)
                        tab == CustomizerTab.Color -> ColorTab(edit)
                        tab == CustomizerTab.Mix -> MixTab(edit)
                        tab == CustomizerTab.Slider -> SlidersTab(edit, currentTiles, onSetTiles)
                        else -> AddTab(allTiles, onAddTile) { typing = it }
                    }
                }
            }
        }
    }
}

/** The tiles not on the panel, by group; a tap adds one at the end. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddTab(
    allTiles: List<EditTileViewModel>,
    onAddTile: (TileSpec) -> Unit,
    onTyping: (Boolean) -> Unit,
) {
    val available = allTiles.filter { !it.isCurrent }
    if (available.isEmpty()) {
        Text(
            text = stringResource(R.string.qs_custom_all_added),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val search = remember { TextFieldState() }
    TraySearch(search, onTyping)
    val query = search.text.toString().searchFolded().filter { it.isLetterOrDigit() }
    val grouped = remember(available) { trayGroups(available) }
    val shown =
        if (query.isEmpty()) {
            grouped
        } else {
            grouped
                .mapValues { (_, tiles) -> tiles.filter { it.label.text.matchesSearch(query) } }
                .filterValues { it.isNotEmpty() }
        }
    if (shown.isEmpty()) {
        Text(
            text = stringResource(R.string.qs_custom_search_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    shown.forEach { (group, tiles) ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RowTitle(stringResource(group))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tiles.forEach { tile ->
                    key(tile.tileSpec) { TrayChip(tile) { onAddTile(tile.tileSpec) } }
                }
            }
        }
    }
}

@get:StringRes
private val TileCategory.trayGroup: Int
    get() =
        when (this) {
            TileCategory.CONNECTIVITY -> R.string.qs_custom_group_connection
            TileCategory.UTILITIES -> R.string.qs_custom_group_tools
            TileCategory.DISPLAY -> R.string.qs_custom_group_display
            TileCategory.PRIVACY -> R.string.qs_custom_group_permissions
            TileCategory.ACCESSIBILITY -> R.string.qs_edit_mode_category_accessibility
            TileCategory.PROVIDED_BY_SYSTEM_APP,
            TileCategory.PROVIDED_BY_APP -> R.string.qs_custom_group_apps
            TileCategory.UNKNOWN -> R.string.qs_edit_mode_category_unknown
        }

private fun trayGroups(tiles: List<EditTileViewModel>): Map<Int, List<EditTileViewModel>> {
    val (modules, others) = tiles.partition { QsModules[it.tileSpec.spec] != null }
    val groups = mutableMapOf(R.string.qs_custom_group_modules to modules.sortedBy { it.name })
    groupAndSort(others).forEach { (category, list) ->
        groups[category.trayGroup] = groups[category.trayGroup].orEmpty() + list
    }
    return groups.filterValues { it.isNotEmpty() }
}

private val SearchMarks = Regex("\\p{Mn}+")

private fun String.searchFolded(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(SearchMarks, "").lowercase()

private fun String.matchesSearch(query: String): Boolean {
    val words = searchFolded()
    return words.indices.any { at ->
        (at == 0 || !words[at - 1].isLetterOrDigit()) &&
            words.substring(at).filter { it.isLetterOrDigit() }.startsWith(query)
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TraySearch(state: TextFieldState, onTyping: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val takeKeyboard = LocalQsSearchFocus.current
    var focused by remember { mutableStateOf(false) }
    var showOnConnect by remember { mutableStateOf(false) }
    if (focused) {
        val keyboardUp by rememberUpdatedState(WindowInsets.isImeVisible)
        LaunchedEffect(Unit) {
            snapshotFlow { keyboardUp }.dropWhile { !it }.first { !it }
            focusManager.clearFocus()
        }
        DisposableEffect(Unit) {
            val back = OnBackInvokedCallback { focusManager.clearFocus() }
            val dispatcher = view.findOnBackInvokedDispatcher()
            dispatcher?.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                back,
            )
            takeKeyboard(true)
            onTyping(true)
            onDispose {
                view.context
                    .getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(view.windowToken, 0)
                dispatcher?.unregisterOnBackInvokedCallback(back)
                takeKeyboard(false)
                onTyping(false)
            }
        }
    }
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(
                object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                        val connection = request.createInputConnection(outAttributes)
                        if (showOnConnect) {
                            showOnConnect = false
                            next.view.post {
                                next.view.context
                                    .getSystemService(InputMethodManager::class.java)
                                    ?.showSoftInput(next.view, 0)
                            }
                        }
                        return connection
                    }
                }
            )
        }
    ) {
        BasicTextField(
            state = state,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { focusManager.clearFocus() },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(scheme.primary),
            modifier =
                Modifier.fillMaxWidth().onFocusChanged {
                    if (it.isFocused && !focused) showOnConnect = true
                    focused = it.isFocused
                },
            decorator = { field ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(scheme.surfaceContainerHighest)
                            .padding(start = 14.dp, end = 6.dp),
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Box(Modifier.weight(1f)) {
                        if (state.text.isEmpty()) {
                            Text(
                                text = stringResource(R.string.qs_custom_search),
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        field()
                    }
                    if (state.text.isNotEmpty()) {
                        val clear = stringResource(R.string.qs_custom_search_clear)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier.size(32.dp)
                                    .clip(CircleShape)
                                    .clickable { state.clearText() }
                                    .semantics {
                                        contentDescription = clear
                                        role = Role.Button
                                    },
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun TrayChip(tile: EditTileViewModel, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label =
        stringResource(R.string.accessibility_qs_edit_named_tile_add_action, tile.label.text)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(scheme.surfaceContainerHighest)
                .clickable(onClickLabel = label, onClick = onClick)
                .padding(start = 10.dp, end = 14.dp),
    ) {
        SmallTileContent(
            iconProvider = { tile.icon },
            color = scheme.onSurface,
            size = { 20.dp },
            animateToEnd = true,
        )
        Text(
            text = tile.label.text,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun TileSheet(
    spec: String,
    columns: Int,
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    resize: ((QsTweaks) -> QsTweaks) -> Unit,
) {
    val tile = LocalQsTweaks.current.tiles[spec]
    fun change(change: (QsTileTweak) -> QsTileTweak) {
        edit { it.withTile(spec, change) }
    }
    fun size(change: (QsTileTweak) -> QsTileTweak) {
        resize { it.withTile(spec, change) }
    }
    ThemeChips(
        stringResource(R.string.qs_custom_look),
        tile?.look,
        none = stringResource(R.string.qs_custom_same_as_panel),
    ) { look ->
        change { it.copy(look = look) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_tile_width),
        options =
            listOf<Pair<Int?, String>>(null to stringResource(R.string.qs_custom_auto)) +
                (1..columns).map { it to it.toString() },
        selected = tile?.columns,
    ) { width ->
        size { it.copy(columns = width) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_tile_height),
        options = (1..4).map { it to it.toString() },
        selected = tile?.rows ?: 1,
    ) { height ->
        size { it.copy(rows = height.takeIf { rows -> rows > 1 }) }
    }
    SwatchRow(stringResource(R.string.qs_custom_tile_color), tile?.color) { color ->
        change { it.copy(color = color) }
    }
    IconRow(tile?.icon) { icon -> change { it.copy(icon = icon) } }
    ChipRow(
        title = stringResource(R.string.qs_custom_label),
        options =
            listOf(
                false to stringResource(R.string.qs_custom_show),
                true to stringResource(R.string.qs_custom_hide),
            ),
        selected = tile?.hideLabel == true,
    ) { hide ->
        change { it.copy(hideLabel = hide) }
    }
}

@Composable
private fun MediaSheet(
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    resize: ((QsTweaks) -> QsTweaks) -> Unit,
) {
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    ChipRow(
        title = stringResource(R.string.qs_custom_size),
        options =
            listOf(
                QsMediaTileSize.SMALL to stringResource(R.string.qs_custom_media_small),
                QsMediaTileSize.WIDE to stringResource(R.string.qs_custom_media_wide),
                QsMediaTileSize.SQUARE to stringResource(R.string.qs_custom_media_square),
                QsMediaTileSize.TALL to stringResource(R.string.qs_custom_media_tall),
                QsMediaTileSize.FULL to stringResource(R.string.qs_custom_media_full),
            ),
        selected = tweaks.mediaSize ?: QsMediaTileSize.SQUARE,
    ) { size ->
        resize { it.copy(mediaSize = size.takeIf { s -> s != QsMediaTileSize.SQUARE }) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_media_place),
        options =
            listOf(
                QsMediaPlace.GRID to stringResource(R.string.qs_custom_media_place_grid),
                QsMediaPlace.ABOVE to stringResource(R.string.qs_custom_media_place_above),
                QsMediaPlace.BELOW to stringResource(R.string.qs_custom_media_place_below),
            ),
        selected = tweaks.mediaPlaceIn(theme),
    ) { place ->
        edit { it.copy(mediaPlace = place) }
    }
    ThemeChips(stringResource(R.string.qs_custom_media_look), tweaks.mediaFrom) { style ->
        edit { it.copy(mediaFrom = style) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_media_art),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsMediaArt.ROUNDED to stringResource(R.string.qs_custom_rounded),
                QsMediaArt.CIRCLE to stringResource(R.string.qs_custom_circle),
                QsMediaArt.BLOB to stringResource(R.string.qs_custom_blob),
                QsMediaArt.COVER to stringResource(R.string.qs_custom_media_cover),
                QsMediaArt.NONE to stringResource(R.string.qs_custom_none),
            ),
        selected = tweaks.mediaArt,
    ) { art ->
        edit { it.copy(mediaArt = art) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_media_progress),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsMediaBar.LINE to stringResource(R.string.qs_custom_media_line),
                QsMediaBar.GLOW to stringResource(R.string.qs_custom_media_glow),
                QsMediaBar.BLOCKS to stringResource(R.string.qs_custom_media_blocks),
                QsMediaBar.WAVE to stringResource(R.string.qs_custom_media_wave),
                QsMediaBar.NONE to stringResource(R.string.qs_custom_none),
            ),
        selected = tweaks.mediaBar,
    ) { bar ->
        edit { it.copy(mediaBar = bar) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_media_buttons),
        options =
            listOf(
                QsMediaButtons.TRIO to stringResource(R.string.qs_custom_media_trio),
                QsMediaButtons.PLAY to stringResource(R.string.qs_custom_media_play),
            ),
        selected = tweaks.mediaButtons ?: QsMediaButtons.TRIO,
    ) { buttons ->
        edit { it.copy(mediaButtons = buttons.takeIf { b -> b != QsMediaButtons.TRIO }) }
    }
}

@Composable
private fun VolumeSheet(
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    resize: ((QsTweaks) -> QsTweaks) -> Unit,
) {
    val tweaks = LocalQsTweaks.current
    val look = tweaks.volumeLook
    ThemeChips(
        stringResource(R.string.qs_custom_look),
        tweaks.tiles[QsVolumeSize.TILE_SPEC]?.look,
        none = stringResource(R.string.qs_custom_same_as_panel),
    ) { theme ->
        edit { it.withTile(QsVolumeSize.TILE_SPEC) { t -> t.copy(look = theme) } }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_size),
        options =
            listOf(
                QsVolumeSize.SMALL to stringResource(R.string.qs_custom_media_small),
                QsVolumeSize.HALF to stringResource(R.string.qs_custom_volume_half),
                QsVolumeSize.WIDE to stringResource(R.string.qs_custom_media_wide),
                QsVolumeSize.TALL to stringResource(R.string.qs_custom_media_tall),
                QsVolumeSize.SQUARE to stringResource(R.string.qs_custom_media_square),
            ),
        selected = tweaks.volumeSize ?: QsVolumeSize.TALL,
    ) { size ->
        resize { it.copy(volumeSize = size, sliderLayout = null) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_media_look),
        options = sliderLooks() + (QsVolumeLook.STACK to stringResource(R.string.qs_custom_volume_stack)),
        selected = look,
    ) { picked ->
        edit { it.copy(volumeLook = picked) }
    }
    if (look != QsVolumeLook.STACK) {
        ChipRow(
            title = stringResource(R.string.qs_custom_volume_sound),
            options =
                listOf(
                    QsVolumeSound.MEDIA to stringResource(R.string.qs_media_tile_label),
                    QsVolumeSound.RING to stringResource(R.string.qs_custom_volume_ring),
                    QsVolumeSound.ALARM to stringResource(R.string.qs_custom_volume_alarm),
                    QsVolumeSound.CALL to stringResource(R.string.qs_custom_volume_call),
                ),
            selected = tweaks.volumeSound ?: QsVolumeSound.MEDIA,
        ) { sound ->
            edit { it.copy(volumeSound = sound.takeIf { s -> s != QsVolumeSound.MEDIA }) }
        }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_show),
        options =
            listOf(
                QsVolumeShow.ALL to stringResource(R.string.qs_custom_volume_show_all),
                QsVolumeShow.PERCENT to stringResource(R.string.qs_custom_volume_show_percent),
                QsVolumeShow.ICON to stringResource(R.string.qs_custom_volume_show_icon),
            ),
        selected = tweaks.volumeShow ?: QsVolumeShow.ALL,
    ) { show ->
        edit { it.copy(volumeShow = show.takeIf { s -> s != QsVolumeShow.ALL }) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_volume_tap),
        options =
            listOf(
                QsVolumeTap.MUTE to stringResource(R.string.qs_custom_volume_mute),
                QsVolumeTap.PANEL to stringResource(R.string.qs_custom_volume_panel),
            ),
        selected = tweaks.volumeTap ?: QsVolumeTap.MUTE,
    ) { tap ->
        edit { it.copy(volumeTap = tap.takeIf { t -> t != QsVolumeTap.MUTE }) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_volume_ticks),
        options =
            listOf(
                true to stringResource(R.string.qs_custom_volume_on),
                false to stringResource(R.string.qs_custom_off),
            ),
        selected = tweaks.volumeTicks != false,
    ) { ticks ->
        edit { it.copy(volumeTicks = false.takeIf { !ticks }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkSheet(
    columns: Int,
    allTiles: List<EditTileViewModel>,
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    resize: ((QsTweaks) -> QsTweaks) -> Unit,
) {
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    val spec = QsNetworkCard.TILE_SPEC
    val tile = tweaks.tiles[spec]
    val cells = tweaks.cellsOf(spec, theme, false, 1, columns)
    val picked = tile?.chips ?: QsNetworkCard.DEFAULT_CHIPS
    val offered =
        QsNetworkCard.CHIPS.mapNotNull { chip -> allTiles.find { it.tileSpec.spec == chip } }
    val shown = picked.filter { chip -> offered.any { it.tileSpec.spec == chip } }
    fun change(change: (QsTileTweak) -> QsTileTweak) {
        edit { it.withTile(spec, change) }
    }
    fun size(width: Int, height: Int) {
        resize { it.resized(spec, theme, width, height, columns) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RowTitle(stringResource(R.string.qs_custom_network_chips))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OptionChip(stringResource(R.string.qs_custom_default), tile?.chips == null) {
                change { it.copy(chips = null) }
            }
            offered.forEach { chip ->
                val name = chip.tileSpec.spec
                val label = chip.label.text
                val at = shown.indexOf(name)
                OptionChip(
                    text =
                        if (at < 0) label
                        else stringResource(R.string.qs_custom_network_chip, at + 1, label),
                    selected = at >= 0,
                ) {
                    val next = if (at < 0) picked + name else picked - name
                    if (next.any { it == name || it in shown }) change { it.copy(chips = next) }
                }
            }
        }
    }
    ThemeChips(
        stringResource(R.string.qs_custom_look),
        tile?.look,
        none = stringResource(R.string.qs_custom_same_as_panel),
    ) { look ->
        change { it.copy(look = look) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_tile_width),
        options = (1..columns).map { it to it.toString() },
        selected = cells.columns,
    ) { width ->
        size(width, cells.rows)
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_tile_height),
        options = (1..4).map { it to it.toString() },
        selected = cells.rows,
    ) { height ->
        size(cells.columns, height)
    }
    SwatchRow(stringResource(R.string.qs_custom_tile_color), tile?.color) { color ->
        change { it.copy(color = color) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_label),
        options =
            listOf(
                false to stringResource(R.string.qs_custom_show),
                true to stringResource(R.string.qs_custom_hide),
            ),
        selected = tile?.hideLabel == true,
    ) { hide ->
        change { it.copy(hideLabel = hide) }
    }
}

@Composable
private fun FocusSheet(
    columns: Int,
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    resize: ((QsTweaks) -> QsTweaks) -> Unit,
) {
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    val spec = QsFocusPill.TILE_SPEC
    val tile = tweaks.tiles[spec]
    fun change(change: (QsTileTweak) -> QsTileTweak) {
        edit { it.withTile(spec, change) }
    }
    ThemeChips(
        stringResource(R.string.qs_custom_look),
        tile?.look,
        none = stringResource(R.string.qs_custom_same_as_panel),
    ) { look ->
        change { it.copy(look = look) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_tile_width),
        options = (1..minOf(2, columns)).map { it to it.toString() },
        selected = tweaks.cellsOf(spec, theme, false, 1, columns).columns,
    ) { width ->
        resize { it.resized(spec, theme, width, 1, columns) }
    }
    SwatchRow(stringResource(R.string.qs_custom_tile_color), tile?.color) { color ->
        change { it.copy(color = color) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_label),
        options =
            listOf(
                false to stringResource(R.string.qs_custom_show),
                true to stringResource(R.string.qs_custom_hide),
            ),
        selected = tile?.hideLabel == true,
    ) { hide ->
        change { it.copy(hideLabel = hide) }
    }
}

@Composable
private fun ThemeTab(repository: RemixStyleRepository) {
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    val context = LocalContext.current
    val myThemes by repository.myThemes.collectAsStateWithLifecycle()
    var note by remember { mutableStateOf<Int?>(null) }
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val myThemeName = stringResource(R.string.qs_custom_my_theme_name, myThemes.size + 1)
    ChipRow(
        title = stringResource(R.string.qs_custom_start_from),
        options = QsStyle.entries.map { it to stringResource(it.label) },
        selected = theme,
    ) { style ->
        repository.setRemixStyle(style)
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ActionChip(
            text = stringResource(R.string.qs_custom_reset),
            enabled = tweaks != QsTweaks(),
        ) {
            repository.resetTweaks()
        }
        ActionChip(stringResource(R.string.qs_custom_save)) {
            repository.saveMyTheme(myThemeName)
        }
        ActionChip(stringResource(R.string.qs_custom_copy_code)) {
            val code = QsTweaksCodec.toCode(repository.currentAsMyTheme(myThemeName))
            clipboard?.setPrimaryClip(ClipData.newPlainText(myThemeName, code))
            note = R.string.qs_custom_code_copied
        }
        ActionChip(stringResource(R.string.qs_custom_paste_code)) {
            val pasted =
                clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                    ?.coerceToText(context)?.toString()
            val theme = QsTweaksCodec.fromCode(pasted)
            if (theme != null) repository.applyMyTheme(theme)
            note = if (theme != null) R.string.qs_custom_code_applied else R.string.qs_custom_code_bad
        }
    }
    note?.let {
        Text(
            text = stringResource(it),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (myThemes.isNotEmpty()) {
        RowTitle(stringResource(R.string.qs_custom_my_themes))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            myThemes.forEach { myTheme ->
                OptionChip(
                    text = myTheme.name,
                    selected = false,
                    onLongClick = { repository.deleteMyTheme(myTheme) },
                ) {
                    repository.applyMyTheme(myTheme)
                }
            }
        }
    }
}

@Composable
private fun LayoutTab(
    columns: Int,
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    onFreePlacement: (Boolean) -> Unit,
    onOriginLayout: () -> Unit,
) {
    val tweaks = LocalQsTweaks.current
    val shape = tileShapeStyle()
    val themeRows = integerResource(R.integer.quick_settings_paginated_grid_num_rows)
    val themeHeight = themeTileLook(shape).height.value.roundToInt()
    val themeSpacing =
        (themeTileLook(shape).spacing ?: dimensionResource(R.dimen.qs_tile_margin_horizontal))
            .value
            .roundToInt()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RowTitle(stringResource(R.string.qs_custom_presets))
        ActionChip(stringResource(R.string.qs_custom_preset_origin)) { onOriginLayout() }
    }
    SliderRow(stringResource(R.string.qs_custom_columns), columns, 3..6) { value ->
        edit { it.copy(columns = value) }
    }
    SliderRow(
        title = stringResource(R.string.qs_custom_rows),
        value = tweaks.rowsPerPage ?: themeRows,
        range = 2..8,
        enabled = !tweaks.scroll,
    ) { value ->
        edit { it.copy(rowsPerPage = value.takeIf { rows -> rows != themeRows }) }
    }
    SwitchRow(stringResource(R.string.qs_custom_scroll), tweaks.scroll) { scroll ->
        edit { it.copy(scroll = scroll) }
    }
    SwitchRow(
        stringResource(R.string.qs_custom_free_placement),
        tweaks.freePlacement,
        onFreePlacement,
    )
    SliderRow(
        title = stringResource(R.string.qs_custom_tile_height_dp),
        value = tweaks.tileHeight ?: themeHeight,
        range = 44..112,
        step = 2,
    ) { value ->
        edit { it.copy(tileHeight = value.takeIf { height -> height != themeHeight }) }
    }
    SliderRow(
        title = stringResource(R.string.qs_custom_spacing),
        value = tweaks.spacing ?: themeSpacing,
        range = 0..24,
    ) { value ->
        edit { it.copy(spacing = value.takeIf { spacing -> spacing != themeSpacing }) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_sizes),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_mixed),
                QsTileSizing.LONG to stringResource(R.string.qs_custom_all_long),
                QsTileSizing.ICON to stringResource(R.string.qs_custom_all_icons),
            ),
        selected = tweaks.sizing,
    ) { sizing ->
        edit { it.copy(sizing = sizing) }
    }
}

@Composable
private fun TilesTab(edit: ((QsTweaks) -> QsTweaks) -> Unit) {
    val tweaks = LocalQsTweaks.current
    val themeLook = themeTileLook(tileShapeStyle())
    val themeRadius = themeLook.activeRadius.value.roundToInt()
    val themeIcon = themeLook.smallIconSize.value.roundToInt()
    val pill = stringResource(R.string.qs_custom_pill)
    SliderRow(
        title = stringResource(R.string.qs_custom_corners),
        value = tweaks.radius ?: themeRadius,
        range = 0..40,
        display = { if (it >= 40) pill else it.toString() },
    ) { value ->
        edit { it.copy(radius = value.takeIf { radius -> radius != themeRadius }) }
    }
    if (tileShapeStyle() == QsStyle.ORIGIN) {
        ChipRow(
            title = stringResource(R.string.qs_custom_corner_style),
            options = OriginCorners.map { (radius, name) -> radius to stringResource(name) },
            selected = tweaks.radius ?: themeRadius,
        ) { value ->
            edit { it.copy(radius = value.takeIf { radius -> radius != themeRadius }) }
        }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_label),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsTileLabel.INSIDE to stringResource(R.string.qs_custom_label_inside),
                QsTileLabel.UNDER to stringResource(R.string.qs_custom_label_under),
                QsTileLabel.NONE to stringResource(R.string.qs_custom_none),
            ),
        selected = tweaks.label,
    ) { label ->
        edit { it.copy(label = label) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_backing),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsIconBacking.NONE to stringResource(R.string.qs_custom_none),
                QsIconBacking.CIRCLE to stringResource(R.string.qs_custom_circle),
                QsIconBacking.ROUNDED to stringResource(R.string.qs_custom_rounded),
                QsIconBacking.BLOB to stringResource(R.string.qs_custom_blob),
            ),
        selected = tweaks.iconBacking,
    ) { backing ->
        edit { it.copy(iconBacking = backing) }
    }
    SwitchRow(stringResource(R.string.qs_custom_second_line), tweaks.secondLine) { show ->
        edit { it.copy(secondLine = show) }
    }
    SliderRow(
        title = stringResource(R.string.qs_custom_icon_size),
        value = tweaks.iconSize ?: themeIcon,
        range = 16..36,
    ) { value ->
        edit { it.copy(iconSize = value.takeIf { size -> size != themeIcon }) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_font),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsTileFont.SANS to stringResource(R.string.qs_custom_font_sans),
                QsTileFont.MONO to stringResource(R.string.qs_custom_font_mono),
                QsTileFont.CAPS to stringResource(R.string.qs_custom_font_caps),
            ),
        selected = tweaks.font,
    ) { font ->
        edit { it.copy(font = font) }
    }
}

@Composable
private fun ColorTab(edit: ((QsTweaks) -> QsTweaks) -> Unit) {
    val tweaks = LocalQsTweaks.current
    SwatchRow(stringResource(R.string.qs_custom_accent), tweaks.accent) { color ->
        edit { it.copy(accent = color) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_on_fill),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsOnFill.SOLID to stringResource(R.string.qs_custom_fill_solid),
                QsOnFill.GRADIENT to stringResource(R.string.qs_custom_fill_gradient),
                QsOnFill.TINT to stringResource(R.string.qs_custom_fill_tint),
                QsOnFill.OUTLINE to stringResource(R.string.qs_custom_fill_outline),
                QsOnFill.ICON to stringResource(R.string.qs_custom_fill_icon),
            ),
        selected = tweaks.onFill,
    ) { fill ->
        edit { it.copy(onFill = fill) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_off_fill),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsOffFill.SURFACE to stringResource(R.string.qs_custom_fill_surface),
                QsOffFill.CLEAR to stringResource(R.string.qs_custom_fill_clear),
                QsOffFill.DARK to stringResource(R.string.qs_custom_fill_dark),
                QsOffFill.OUTLINE to stringResource(R.string.qs_custom_fill_outline),
            ),
        selected = tweaks.offFill,
    ) { fill ->
        edit { it.copy(offFill = fill) }
    }
    SliderRow(
        title = stringResource(R.string.qs_custom_glow),
        value = tweaks.glow ?: 0,
        range = 0..100,
        step = 5,
    ) { value ->
        edit { it.copy(glow = value) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_depth),
        options =
            listOf(
                null to stringResource(R.string.qs_custom_theme),
                QsTileDepth.FLAT to stringResource(R.string.qs_custom_depth_flat),
                QsTileDepth.RAISED to stringResource(R.string.qs_custom_depth_raised),
            ),
        selected = tweaks.depth,
    ) { depth ->
        edit { it.copy(depth = depth) }
    }
}

@Composable
private fun MixTab(edit: ((QsTweaks) -> QsTweaks) -> Unit) {
    val tweaks = LocalQsTweaks.current
    ThemeChips(stringResource(R.string.qs_custom_mix_shape), tweaks.shapeFrom) { style ->
        edit { it.copy(shapeFrom = style) }
    }
    ThemeChips(stringResource(R.string.qs_custom_mix_paint), tweaks.paintFrom) { style ->
        edit { it.copy(paintFrom = style) }
    }
    ThemeChips(stringResource(R.string.qs_custom_mix_slider), tweaks.sliderFrom) { style ->
        edit { it.copy(sliderFrom = style) }
    }
    ThemeChips(stringResource(R.string.qs_custom_mix_media), tweaks.mediaFrom) { style ->
        edit { it.copy(mediaFrom = style) }
    }
    ThemeChips(stringResource(R.string.qs_custom_mix_footer), tweaks.footerFrom) { style ->
        edit { it.copy(footerFrom = style) }
    }
}

private val OriginCorners =
    listOf(
        6 to R.string.qs_custom_corner_sharp,
        18 to R.string.qs_custom_default,
        25 to R.string.qs_custom_corner_smooth,
        31 to R.string.qs_custom_corner_round,
    )

private val MediaSpec = TileSpec.create(QsMediaTileSize.TILE_SPEC)
private val BrightnessSpec = TileSpec.create(QsVolumeSize.BRIGHTNESS_SPEC)
private val VolumeSpec = TileSpec.create(QsVolumeSize.TILE_SPEC)
private val SoundSpec = TileSpec.create(QsVolumeSize.SOUND_SPEC)

@Composable
private fun sliderLooks(): List<Pair<QsVolumeLook?, String>> =
    listOf(
        null to stringResource(R.string.qs_custom_slider_follow),
        QsVolumeLook.FILL to stringResource(R.string.qs_custom_slider_solid),
        QsVolumeLook.SLIDER to stringResource(R.string.qs_custom_slider_knob),
        QsVolumeLook.BLOCKS to stringResource(R.string.qs_custom_media_blocks),
        QsVolumeLook.LIQUID to stringResource(R.string.qs_custom_slider_liquid),
    )

private fun List<TileSpec>.withSound(on: Boolean): List<TileSpec> {
    val rest = filter { it != SoundSpec }
    if (!on) return rest
    val at = rest.indexOfLast { it == VolumeSpec || it == BrightnessSpec }
    return if (at < 0) rest + SoundSpec else rest.take(at + 1) + SoundSpec + rest.drop(at + 1)
}

private fun applySliderLayout(
    layout: QsSliderLayout,
    current: List<TileSpec>,
    onSetTiles: (List<TileSpec>) -> Unit,
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
) {
    val sound = SoundSpec in current
    val media = MediaSpec.takeIf { it in current }
    val sliders = listOfNotNull(BrightnessSpec, VolumeSpec, SoundSpec.takeIf { sound })
    val front =
        when (layout) {
            QsSliderLayout.PAIR,
            QsSliderLayout.CORNER -> listOfNotNull(media) + sliders
            QsSliderLayout.SPLIT,
            QsSliderLayout.RAILS -> sliders + listOfNotNull(media)
        }
    onSetTiles(front + current.filter { it !in front && it != SoundSpec })
    edit {
        it.copy(
            sliderLayout = layout,
            brightnessSize =
                when (layout) {
                    QsSliderLayout.PAIR -> QsVolumeSize.TALL
                    QsSliderLayout.SPLIT -> QsVolumeSize.HALF
                    QsSliderLayout.RAILS -> QsVolumeSize.WIDE
                    QsSliderLayout.CORNER -> QsVolumeSize.SMALL
                },
            volumeSize =
                when (layout) {
                    QsSliderLayout.PAIR -> QsVolumeSize.TALL
                    QsSliderLayout.SPLIT -> QsVolumeSize.HALF
                    QsSliderLayout.RAILS -> if (sound) QsVolumeSize.HALF else QsVolumeSize.WIDE
                    QsSliderLayout.CORNER -> QsVolumeSize.SMALL
                },
            soundSize = QsVolumeSize.HALF,
            volumeLook = it.volumeLook.takeIf { look -> look != QsVolumeLook.STACK },
            mediaSize =
                if (layout == QsSliderLayout.PAIR || layout == QsSliderLayout.CORNER) {
                    QsMediaTileSize.SQUARE
                } else {
                    it.mediaSize
                },
            mediaPlace = QsMediaPlace.GRID,
            slidersByMedia = false,
        )
    }
}

@Composable
private fun SlidersTab(
    edit: ((QsTweaks) -> QsTweaks) -> Unit,
    current: List<TileSpec>,
    onSetTiles: (List<TileSpec>) -> Unit,
) {
    val tweaks = LocalQsTweaks.current
    val sound = SoundSpec in current
    val themePercent = tweaks.copy(sliderPercent = null).sliderPercentIn(LocalQsStyle.current)
    ChipRow(
        title = stringResource(R.string.qs_custom_sliders_layout),
        options =
            listOf(
                QsSliderLayout.PAIR to stringResource(R.string.qs_custom_sliders_pair),
                QsSliderLayout.SPLIT to stringResource(R.string.qs_custom_sliders_split),
                QsSliderLayout.RAILS to stringResource(R.string.qs_custom_sliders_rails),
                QsSliderLayout.CORNER to stringResource(R.string.qs_custom_sliders_corner),
            ),
        selected = tweaks.sliderLayout ?: QsSliderLayout.PAIR,
    ) { layout ->
        applySliderLayout(layout, current, onSetTiles, edit)
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_media_look),
        options = sliderLooks(),
        selected = tweaks.brightnessLook,
    ) { look ->
        edit { it.copy(brightnessLook = look, volumeLook = look) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_sliders_percent),
        options =
            listOf(
                QsSliderPercent.ALWAYS to stringResource(R.string.qs_custom_sliders_always),
                QsSliderPercent.DRAG to stringResource(R.string.qs_custom_sliders_dragging),
                QsSliderPercent.OFF to stringResource(R.string.qs_custom_off),
            ),
        selected = tweaks.sliderPercent ?: themePercent,
    ) { percent ->
        edit { it.copy(sliderPercent = percent.takeIf { p -> p != themePercent }) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_sliders_sound),
        options =
            listOf(
                true to stringResource(R.string.qs_custom_volume_on),
                false to stringResource(R.string.qs_custom_off),
            ),
        selected = sound,
    ) { on ->
        if (on != sound) onSetTiles(current.withSound(on))
    }
    if (BrightnessSpec !in current) {
        RowTitle(stringResource(R.string.qs_custom_sliders_bar))
        SliderTab(edit)
    }
}

@Composable
private fun SliderTab(edit: ((QsTweaks) -> QsTweaks) -> Unit) {
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    val resolver = LocalContext.current.contentResolver
    val place =
        remember(tweaks.sliderPlace, tweaks.slidersByMedia, theme) {
            readSliderPlace(resolver, tweaks.sliderPlace, tweaks.slidersByMediaIn(theme))
        }
    ThemeChips(stringResource(R.string.qs_custom_slider_look), tweaks.sliderFrom) { style ->
        edit { it.copy(sliderFrom = style) }
    }
    ChipRow(
        title = stringResource(R.string.qs_custom_slider_place),
        options = SliderPlace.entries.map { it to stringResource(it.label) },
        selected = place,
    ) { picked ->
        edit {
            val byPlayer = picked == SliderPlace.ByPlayer
            it.copy(
                sliderPlace =
                    when (picked) {
                        SliderPlace.Top -> QsSliderPlace.TOP
                        SliderPlace.Under -> QsSliderPlace.UNDER
                        SliderPlace.Off -> QsSliderPlace.OFF
                        SliderPlace.ByPlayer ->
                            it.sliderPlace.takeIf { current -> current != QsSliderPlace.OFF }
                                ?: QsSliderPlace.TOP
                    },
                slidersByMedia = byPlayer,
                // The sliders sit next to the full card, which only shows outside the grid.
                mediaPlace =
                    if (byPlayer && it.mediaPlaceIn(theme) == QsMediaPlace.GRID) QsMediaPlace.BELOW
                    else it.mediaPlace,
            )
        }
    }
}

private fun readSliderPlace(
    resolver: ContentResolver,
    place: QsSliderPlace?,
    byPlayer: Boolean,
): SliderPlace {
    val show =
        LineageSettings.Secure.getIntForUser(
            resolver,
            LineageSettings.Secure.QS_SHOW_BRIGHTNESS_SLIDER,
            1,
            UserHandle.USER_CURRENT,
        )
    val position =
        LineageSettings.Secure.getIntForUser(
            resolver,
            LineageSettings.Secure.QS_BRIGHTNESS_SLIDER_POSITION,
            0,
            UserHandle.USER_CURRENT,
        )
    return when {
        place == QsSliderPlace.OFF || (place == null && show == 0) -> SliderPlace.Off
        byPlayer -> SliderPlace.ByPlayer
        place == QsSliderPlace.TOP || (place == null && position == 0) -> SliderPlace.Top
        else -> SliderPlace.Under
    }
}

@Composable
private fun RowTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ThemeChips(
    title: String,
    selected: QsStyle?,
    none: String = stringResource(R.string.qs_custom_theme),
    onPick: (QsStyle?) -> Unit,
) {
    ChipRow(
        title = title,
        options =
            listOf<Pair<QsStyle?, String>>(null to none) +
                QsStyle.entries.map { it to stringResource(it.label) },
        selected = selected,
        onPick = onPick,
    )
}

/** Long lists stay on one line and scroll sideways, so they don't push the rest out of reach. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onPick: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RowTitle(title)
        if (options.size > 6) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                options.forEach { (value, label) ->
                    OptionChip(label, value == selected) { onPick(value) }
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                options.forEach { (value, label) ->
                    OptionChip(label, value == selected) { onPick(value) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (selected) scheme.primary else scheme.surfaceContainerHighest)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .semantics {
                    role = Role.RadioButton
                    this.selected = selected
                }
                .padding(horizontal = 14.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActionChip(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, scheme.outline, RoundedCornerShape(20.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 14.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface.copy(alpha = if (enabled) 1f else .38f),
            maxLines = 1,
        )
    }
}

@Composable
private fun TabButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .height(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) scheme.primary else scheme.surfaceContainerHighest)
                .clickable(onClick = onClick)
                .semantics {
                    role = Role.Tab
                    this.selected = selected
                },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SwatchRow(title: String, selected: Int?, onPick: (Int?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val themeColor = colorResource(android.R.color.system_primary_dark)
    val themeLabel = stringResource(R.string.qs_custom_theme)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RowTitle(title)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            Swatch(themeColor, themeLabel, selected == null, scheme.onSurface) { onPick(null) }
            Swatches.forEach { (color, label) ->
                val argb = Color(color).toArgb()
                Swatch(Color(color), stringResource(label), selected == argb, scheme.onSurface) {
                    onPick(argb)
                }
            }
        }
    }
}

@Composable
private fun Swatch(
    color: Color,
    label: String,
    selected: Boolean,
    ring: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier.size(40.dp)
                .clip(CircleShape)
                .background(color)
                .then(if (selected) Modifier.border(2.dp, ring, CircleShape) else Modifier)
                .clickable(onClick = onClick)
                .semantics {
                    contentDescription = label
                    role = Role.RadioButton
                    this.selected = selected
                }
    )
}

@Composable
private fun IconRow(selected: String?, onPick: (String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RowTitle(stringResource(R.string.qs_custom_tile_icon))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            OptionChip(stringResource(R.string.qs_custom_default), selected == null) { onPick(null) }
            QsTileIcons.forEach { (name, icon) ->
                val active = name == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (active) scheme.primary else scheme.surfaceContainerHighest
                            )
                            .clickable { onPick(name) },
                ) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = name,
                        tint = if (active) scheme.onPrimary else scheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    enabled: Boolean = true,
    display: (Int) -> String = { it.toString() },
    onChange: (Int) -> Unit,
) {
    // The saved value trails a drag, so the thumb follows the finger on its own.
    var dragging by remember { mutableStateOf<Float?>(null) }
    fun snapped(position: Float) = (position / step).roundToInt() * step
    val shown = dragging?.let(::snapped) ?: value
    Column {
        Row {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = display(shown),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Slider(
            value = dragging ?: value.toFloat(),
            onValueChange = { position ->
                val before = dragging?.let(::snapped) ?: value
                dragging = position
                val after = snapped(position)
                if (after != before) onChange(after)
            },
            onValueChangeFinished = { dragging = null },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0),
            enabled = enabled,
        )
    }
}
