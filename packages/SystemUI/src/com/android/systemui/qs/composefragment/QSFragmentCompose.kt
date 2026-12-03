/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.qs.composefragment

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.os.Trace
import android.os.UserHandle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.ElementMatcher
import com.android.compose.animation.scene.MutableSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.rememberMutableSceneTransitionLayoutState
import com.android.compose.animation.scene.transitions
import com.android.compose.gesture.effect.rememberColorOSOverscrollEffectFactory
import com.android.compose.gesture.gesturesDisabled
import com.android.compose.modifiers.height
import com.android.compose.modifiers.padding
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.PlatformTheme
import com.android.settingslib.volume.domain.interactor.AudioVolumeInteractor
import com.android.systemui.Dumpable
import com.android.systemui.Flags
import com.android.systemui.Flags.notificationShadeBlur
import com.android.systemui.brightness.ui.compose.BrightnessSliderContainer
import com.android.systemui.brightness.ui.compose.BrightnessSliderDimensions
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.brightness.ui.compose.SliderPart
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dump.DumpManager
import com.android.systemui.initOnBackPressedDispatcherOwner
import com.android.systemui.keyboard.shortcut.ui.composable.InteractionsConfig
import com.android.systemui.keyboard.shortcut.ui.composable.ProvideShortcutHelperIndication
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.lifecycle.setSnapshotBinding
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.media.controls.domain.pipeline.MediaDataManager
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.controls.ui.view.MediaHost
import com.android.systemui.media.dialog.MediaOutputDialogManager
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.media.remedia.ui.compose.LegacyMediaSource
import com.android.systemui.media.remedia.ui.compose.LocalLegacyMediaSource
import com.android.systemui.media.remedia.ui.compose.Media
import com.android.systemui.media.remedia.ui.compose.MediaPresentationStyle
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.qs.QS
import com.android.systemui.plugins.qs.QSContainerController
import com.android.systemui.qs.LunarisQsMotion
import com.android.systemui.qs.composefragment.SceneKeys.QuickQuickSettings
import com.android.systemui.qs.composefragment.SceneKeys.QuickSettings
import com.android.systemui.qs.composefragment.SceneKeys.debugName
import com.android.systemui.qs.composefragment.SceneKeys.toIdleSceneKey
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.composefragment.ui.NotificationScrimClipParams
import com.android.systemui.qs.composefragment.ui.quickQuickSettingsToQuickSettings
import com.android.systemui.qs.composefragment.ui.toEditMode
import com.android.systemui.qs.composefragment.viewmodel.QSFragmentComposeViewModel
import com.android.systemui.qs.footer.ui.compose.FooterActions
import com.android.systemui.qs.panels.data.repository.QsPanelStyleRepository
import com.android.systemui.qs.panels.shared.model.QSFragmentComposeClippingTableLog
import com.android.systemui.qs.panels.shared.model.LocalQsGlass
import com.android.systemui.qs.panels.shared.model.LocalQsMediaStyle
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsGlass
import com.android.systemui.qs.panels.shared.model.QsMediaPlace
import com.android.systemui.qs.panels.shared.model.QsPanelStyle
import com.android.systemui.qs.panels.shared.model.QsSliderPlace
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.ui.compose.EditMode
import com.android.systemui.qs.panels.ui.compose.QsCirclesMediaRow
import com.android.systemui.qs.panels.ui.compose.QuickQuickSettings
import com.android.systemui.qs.panels.ui.compose.TileGrid
import com.android.systemui.qs.panels.ui.compose.infinitegrid.ColorOSSwitchArc
import com.android.systemui.qs.panels.ui.compose.infinitegrid.InfiniteGridLayout
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalColorOSQsStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalColorOSSwitchArc
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsBrightness
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalNothingQsOsColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalNothingQsStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalNothingSliderContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsPanelStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalRemixQsStyle
import com.android.systemui.qs.shared.style.LocalGlassBlurAlpha
import com.android.systemui.qs.shared.style.liquidGlassOn
import com.android.systemui.qs.panels.ui.compose.infinitegrid.NothingSliderKind
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberNothingLayout
import com.android.systemui.qs.panels.ui.compose.QsStyleSliderFrame
import com.android.systemui.qs.panels.ui.compose.qsSliderStyle
import com.android.systemui.qs.panels.ui.compose.toolbar.EditModeButton
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.qs.ui.composable.QuickSettingsShade.systemGestureExclusionInShade
import com.android.systemui.qs.ui.composable.QuickSettingsTheme
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.domain.interactor.ShadeAnimationInteractor
import com.android.systemui.shade.ui.composable.QuickSettingsOverlayHeader
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.ConfigurationController.ConfigurationListener
import com.android.systemui.util.LifecycleFragment
import com.android.systemui.util.asIndenting
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.util.printSection
import com.android.systemui.util.println
import java.io.PrintWriter
import java.util.function.Consumer
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import lineageos.providers.LineageSettings

@SuppressLint("ValidFragment")
class QSFragmentCompose
@Inject
constructor(
    private val qsFragmentComposeViewModelFactory: QSFragmentComposeViewModel.Factory,
    @QSFragmentComposeClippingTableLog private val qsClippingTableLogBuffer: TableLogBuffer,
    private val dumpManager: DumpManager,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @ShadeDisplayAware private val configurationController: ConfigurationController,
    private val infiniteGridLayout: InfiniteGridLayout,
    private val audioVolumeInteractor: AudioVolumeInteractor,
    private val mediaDataManager: MediaDataManager,
    private val activityStarter: ActivityStarter,
    private val mediaOutputDialogManager: MediaOutputDialogManager,
    private val shadeAnimationInteractor: ShadeAnimationInteractor,
    private val qsPanelStyleRepository: QsPanelStyleRepository,
) : LifecycleFragment(), QS, Dumpable {

    private val scrollListener = MutableStateFlow<QS.ScrollListener?>(null)
    private val collapsedMediaVisibilityChangedListener =
        MutableStateFlow<(Consumer<Boolean>)?>(null)
    private val heightListener = MutableStateFlow<QS.HeightListener?>(null)
    private val qqsHeightListener = MutableStateFlow<QS.QqsHeightListener?>(null)
    private val qsContainerController = MutableStateFlow<QSContainerController?>(null)

    private lateinit var viewModel: QSFragmentComposeViewModel

    private val qqsVisible = MutableStateFlow(false)
    private val qqsPositionOnRoot = Rect()
    private val qsContentPositionOnRoot = Rect()
    private var dualShadeLayout by mutableStateOf(false)
    private var switchArcProgress by mutableFloatStateOf(-1f)
    private var switchArcFromQs by mutableStateOf(false)
    private val colorOSSwitchArc = ColorOSSwitchArc({ switchArcProgress }, { switchArcFromQs })
    private val composeViewPositionOnScreen = Rect()
    private val scrollState = ScrollState(0)
    private val locationTemp = IntArray(2)
    private var bottomBarPositionInRoot = IntRect(IntOffset(0, 0), 0)
    private var bottomContentPadding by mutableIntStateOf(0)
    private var colorOSQsStyle by mutableStateOf(false)

    /** The MyUI, Harmony and One UI panels have their own tiles and sliders too, so QQS fades out. */
    private var myUiQsStyle by mutableStateOf(false)

    /**
     * Whether the One UI panel is picked. Its collapsed shade draws the One UI brightness pill, so
     * the slider moves into the panel instead of fading out.
     */
    private var oneUiQsStyle by mutableStateOf(false)

    /**
     * Whether the Nothing style draws its sliders inside the tile grid, so the QS scene has no
     * brightness slider element for the one of QQS to move to.
     */
    private var nothingSlidersInGrid by mutableStateOf(false)

    /**
     * Whether the ColorOS panel fits the height of the Quick Settings scroller. It does for most
     * portrait screens, since the panel shrinks to fit. If it cannot, the scroller must scroll.
     */
    private var colorOSContentFits by mutableStateOf(true)

    /** Media sessions for the ColorOS-style QS media card. */
    private val colorOSMediaSessions = ColorOSMediaSessions()

    /**
     * The session the Remix Media tile and the media cards of the styled panels draw while the
     * media controls are not in compose.
     */
    private val legacyMediaSource =
        LegacyMediaSource(
            current = { colorOSMediaSessions.current },
            open = { intent -> activityStarter.postStartActivityDismissingKeyguard(intent) },
            outputSwitcher = { mediaData -> showMediaOutput(mediaData) },
        )

    /**
     * The portrait ColorOS layout shrinks to fit, so QS never scrolls and a swipe up always
     * collapses it. When it cannot fit, and in landscape where the panel is too short, it scrolls
     * like stock.
     */
    private fun colorOSNoVerticalScroll(): Boolean =
        colorOSQsStyle &&
            colorOSContentFits &&
            context?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE

    private val containerView: FrameLayoutTouchPassthrough?
        get() = view as? FrameLayoutTouchPassthrough

    override fun onStart() {
        super.onStart()
        registerDumpable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        viewModel = qsFragmentComposeViewModelFactory.create(lifecycleScope)

        setListenerCollections()
        lifecycleScope.launch { viewModel.activate() }
        mediaDataManager.addListener(colorOSMediaSessions)
    }

    override fun onDestroy() {
        mediaDataManager.removeListener(colorOSMediaSessions)
        super.onDestroy()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = inflater.context
        val composeView =
            ComposeView(context).apply {
                id = R.id.quick_settings_container
                repeatWhenAttached {
                    repeatOnLifecycle(Lifecycle.State.CREATED) {
                        initOnBackPressedDispatcherOwner(this@repeatWhenAttached.lifecycle)
                        setContent {
                            // One state for the whole panel: a style switch reaches every tile,
                            // the grid and the transitions at once, with no restart.
                            val panelStyle by
                                qsPanelStyleRepository.style.collectAsStateWithLifecycle()
                            val colorOSStyle = panelStyle == QsPanelStyle.COLOROS
                            SideEffect { colorOSQsStyle = colorOSStyle }
                            val myUiStyle =
                                panelStyle == QsPanelStyle.MYUI ||
                                    panelStyle == QsPanelStyle.HARMONY ||
                                    panelStyle == QsPanelStyle.ONEUI
                            SideEffect { myUiQsStyle = myUiStyle }
                            val oneUiStyle = panelStyle == QsPanelStyle.ONEUI
                            SideEffect { oneUiQsStyle = oneUiStyle }
                            val nothingStyle = panelStyle == QsPanelStyle.NOTHING
                            val remixStyle = panelStyle == QsPanelStyle.REMIX
                            val remixLook by
                                qsPanelStyleRepository.remixStyle.collectAsStateWithLifecycle()
                            val remixTweaks by
                                qsPanelStyleRepository.tweaks.collectAsStateWithLifecycle()
                            val nothingOsColors by
                                qsPanelStyleRepository.nothingOsColors.collectAsStateWithLifecycle()
                            CompositionLocalProvider(
                                LocalQsPanelStyle provides panelStyle,
                                LocalColorOSQsStyle provides colorOSStyle,
                                LocalColorOSSwitchArc provides
                                    (if (colorOSStyle) colorOSSwitchArc else null),
                                LocalNothingQsStyle provides nothingStyle,
                                LocalRemixQsStyle provides remixStyle,
                                LocalQsStyle provides
                                    (if (remixStyle) remixLook else QsStyle.STOCK),
                                LocalQsGlass provides
                                    (if (remixStyle && liquidGlassOn) QsGlass.LIQUID
                                    else QsGlass.SOLID),
                                LocalQsTweaks provides
                                    (if (remixStyle) remixTweaks else QsTweaks()),
                                LocalQsMediaStyle provides
                                    (if (remixStyle) remixTweaks.mediaFrom else null),
                                LocalLegacyMediaSource provides legacyMediaSource,
                                LocalQsBrightness provides
                                    viewModel.containerViewModel.brightnessSliderViewModel,
                                LocalNothingQsOsColors provides (nothingStyle && nothingOsColors),
                            ) {
                                val slidersInGrid =
                                    nothingStyle && rememberNothingLayout().sliders.isNotEmpty()
                                SideEffect { nothingSlidersInGrid = slidersInGrid }
                                this@QSFragmentCompose.Content(Modifier.sysUiResTagContainer())
                            }
                        }
                    }
                }
            }

        val canScrollQs =
            object : CanScrollQs {
                override fun forward(): Boolean {
                    // The ColorOS layout pages sideways and never scrolls vertically, so a swipe
                    // up always reaches the shade and collapses QS.
                    if (colorOSNoVerticalScroll()) return isCustomizing
                    return (scrollState.canScrollForward && viewModel.isQsFullyExpanded) ||
                        isCustomizing
                }

                override fun backward(): Boolean {
                    if (colorOSNoVerticalScroll()) return isCustomizing
                    return (scrollState.canScrollBackward && viewModel.isQsFullyExpanded) ||
                        isCustomizing
                }
            }

        val frame =
            FrameLayoutTouchPassthrough(
                context,
                // Only allow scrolling when we are fully expanded. That way, we don't intercept
                // swipes in lockscreen (when somehow QS is receiving touches).
                canScrollQs,
                viewModel::emitMotionEventForFalsingSwipeNested,
                qsClippingTableLogBuffer,
                backgroundDispatcher,
                isInBottomReservedArea = { x, y ->
                    viewModel.isEditing &&
                        bottomBarPositionInRoot.contains(IntOffset(x.toInt(), y.toInt()))
                },
            )
        frame.addView(
            composeView,
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
        return frame
    }

    @Composable
    private fun Content(modifier: Modifier = Modifier) {
        PlatformTheme(isDarkTheme = if (notificationShadeBlur()) isSystemInDarkTheme() else true) {
            ProvideShortcutHelperIndication(interactionsConfig = interactionsConfig()) {
                Box(
                    modifier =
                        modifier
                            .layout { measurable, constraints ->
                                measurable.measure(constraints).run {
                                    layout(width, height) {
                                        if (viewModel.isQsVisibleAndAnyShadeExpanded) {
                                            place(0, 0)
                                        }
                                    }
                                }
                            }
                            .graphicsLayer { alpha = viewModel.viewAlpha }
                            .thenIf(!Flags.notificationShadeBlur()) {
                                Modifier.offset {
                                    IntOffset(
                                        x = 0,
                                        y = viewModel.viewTranslationY.fastRoundToInt(),
                                    )
                                }
                            }
                            // Disable touches in the whole composable while the mirror is
                            // showing. While the mirror is showing, an ancestor of the
                            // ComposeView is made alpha 0, but touches are still being captured
                            // by the composables.
                            .thenIf(viewModel.showingMirror) { Modifier.gesturesDisabled() }
                            .switchArc()
                ) {
                    CollapsableQuickSettingsSTL()
                }
            }
        }
    }

    /**
     * STL that contains both QQS (tiles) and QS (brightness, tiles, footer actions), but no Edit
     * mode. It tracks [QSFragmentComposeViewModel.expansionState] to drive the transition between
     * [SceneKeys.QuickQuickSettings] and [SceneKeys.QuickSettings].
     */
    @Composable
    private fun CollapsableQuickSettingsSTL() {
        val nextCookie = remember {
            object {
                var value = 0
            }
        }
        val transitionToCookie = remember { mutableMapOf<TransitionState.Transition, Int>() }
        val sceneState =
            rememberMutableSceneTransitionLayoutState(
                initialScene = remember { viewModel.expansionState.toIdleSceneKey() },
                transitions =
                    transitions {
                        from(QuickQuickSettings, QuickSettings) {
                            // The ColorOS layout puts tiles in different places and shapes than QQS,
                            // so morphing each tile across makes them fly over each other. There,
                            // QQS fades out and the panel fades/slides in.
                            quickQuickSettingsToQuickSettings(
                                animateTilesExpansion = {
                                    viewModel.animateTilesExpansion &&
                                        !colorOSQsStyle &&
                                        !myUiQsStyle
                                },
                                // The ColorOS panel has its own slider, and the Nothing one draws its
                                // sliders in the grid, so the QQS one fades out. The One UI one is
                                // the same pill in both scenes, so it moves into the panel.
                                fadeOutBrightnessSlider = {
                                    colorOSQsStyle ||
                                        (myUiQsStyle && !oneUiQsStyle) ||
                                        nothingSlidersInGrid
                                },
                                fadeOutQqsTiles = { colorOSQsStyle || myUiQsStyle },
                            )
                        }
                        to(SceneKeys.EditMode) {
                            spec = tween(durationMillis = EDIT_MODE_TIME_MILLIS)
                            toEditMode()
                        }
                    },
                onTransitionStart = { transition ->
                    val cookie = nextCookie.value++
                    transitionToCookie[transition] = cookie
                    Trace.beginAsyncSection(
                        "CollapsableQuickSettingsSTL ${transition.debugName}",
                        cookie,
                    )
                },
                onTransitionEnd = { transition ->
                    Trace.endAsyncSection(
                        "CollapsableQuickSettingsSTL ${transition.debugName}",
                        transitionToCookie.remove(transition) ?: -1,
                    )
                },
            )

        LaunchedEffect(Unit) {
            launch {
                synchronizeQsState(
                    sceneState,
                    viewModel.containerViewModel.editModeViewModel.isEditing,
                    snapshotFlow { viewModel.expansionState }.map { it.progress },
                )
            }
            // Normally, the Edit mode will stop if the composable leaves, but if the shade
            // is closed, because we are always composed, we don't stop edit mode.
            launch {
                snapshotFlow { viewModel.isQsVisibleAndAnyShadeExpanded }
                    .collect {
                        if (!it) {
                            viewModel.containerViewModel.editModeViewModel.stopEditing()
                        }
                    }
            }
            launch {
                snapshotFlow { viewModel.isQsFullyExpanded }
                    .collect {
                        if (!it && viewModel.isEditing) {
                            viewModel.containerViewModel.editModeViewModel.stopEditing()
                        }
                    }
            }
        }

        SceneTransitionLayout(
            state = sceneState,
            modifier = Modifier.fillMaxSize(),
            debugName = "QuickSettings",
        ) {
            scene(QuickSettings, alwaysCompose = true) {
                LaunchedEffect(Unit) { viewModel.onQSOpen() }
                Element(QuickSettings.rootElementKey, Modifier) {
                    ColorOSOverscroll { PanelGlassFade { QuickSettingsElement() } }
                }
            }

            scene(QuickQuickSettings, alwaysCompose = true) {
                LaunchedEffect(Unit) { viewModel.onQQSOpen() }
                // Cannot pass the element modifier in because the top element has a `testTag`
                // and this would overwrite it.
                Element(QuickQuickSettings.rootElementKey, Modifier) {
                    PanelGlassFade { QuickQuickSettingsElement() }
                }
            }

            scene(SceneKeys.EditMode) {
                Box(Modifier.fillMaxSize()) {
                    Element(SceneKeys.EditMode.rootElementKey, Modifier) { EditModeElement() }
                    /*
                     * This provides the position of the bottom nav bar wrt to the root. As it's
                     * full screen (and the container view has the same bounds) this can be used to
                     * filter out touches in this bottom bar, and allow the shade to process them
                     * if necessary.
                     */
                    Spacer(
                        Modifier
                            // default debounce 64ms (4+ frames of stability)
                            .onLayoutRectChanged { bottomBarPositionInRoot = it.boundsInRoot }
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .windowInsetsBottomHeight(WindowInsets.systemBars)
                    )
                }
            }
        }
    }

    override fun setPanelView(notificationPanelView: QS.HeightListener?) {
        heightListener.value = notificationPanelView
    }

    override fun setQqsHeightListener(listener: QS.QqsHeightListener?) {
        qqsHeightListener.value = listener
    }

    override fun hideImmediately() {
        //        view?.animate()?.cancel()
        //        view?.y = -qsMinExpansionHeight.toFloat()
    }

    override fun getQsMinExpansionHeight(): Int {
        return if (viewModel.isInSplitShade) {
            getQsMinExpansionHeightForSplitShade()
        } else {
            viewModel.qqsHeight
        }
    }

    /**
     * Returns the min expansion height for split shade.
     *
     * On split shade, QS is always expanded and goes from the top of the screen to the bottom of
     * the QS container.
     */
    private fun getQsMinExpansionHeightForSplitShade(): Int {
        view?.getLocationOnScreen(locationTemp)
        val top = locationTemp.get(1)
        // We want to get the original top position, so we subtract any translation currently set.
        val originalTop = (top - (view?.translationY ?: 0f)).toInt()
        // On split shade the QS view doesn't start at the top of the screen, so we need to add the
        // top margin.
        return originalTop + (view?.height ?: 0)
    }

    override fun getDesiredHeight(): Int {
        /*
         * Looking at the code, it seems that
         * * If customizing, then the height is that of the view post-layout, which is set by
         *   QSContainerImpl.calculateContainerHeight, which is the height the customizer takes
         * * If not customizing, it's the measured height. So we may want to surface that.
         */
        return view?.height ?: 0
    }

    override fun setHeightOverride(desiredHeight: Int) {
        viewModel.heightOverride = desiredHeight
    }

    override fun setHeaderClickable(qsExpansionEnabled: Boolean) {
        // Empty method
    }

    override fun isCustomizing(): Boolean {
        return viewModel.isEditing
    }

    override fun closeCustomizer() {
        viewModel.containerViewModel.editModeViewModel.stopEditing()
    }

    override fun setOverscrolling(overscrolling: Boolean) {
        viewModel.isStackScrollerOverscrolling = overscrolling
    }

    override fun setPanelExpanded(panelExpanded: Boolean) {
        viewModel.isPanelExpanded = panelExpanded
    }

    override fun setExpanded(qsExpanded: Boolean) {
        viewModel.isQsExpanded = qsExpanded
    }

    override fun setListening(listening: Boolean) {
        // Not needed, views start listening and collection when composed
    }

    override fun setQsVisible(qsVisible: Boolean) {
        containerView?.qsVisible = qsVisible
        viewModel.isQsVisible = qsVisible
    }

    override fun isShowingDetail(): Boolean {
        return isCustomizing
    }

    override fun closeDetail() {
        closeCustomizer()
    }

    override fun animateHeaderSlidingOut() {
        // TODO(b/353254353)
    }

    override fun setQsExpansion(
        qsExpansionFraction: Float,
        panelExpansionFraction: Float,
        headerTranslation: Float,
        squishinessFraction: Float,
    ) {
        viewModel.setQsExpansionValue(qsExpansionFraction)
        viewModel.panelExpansionFraction = panelExpansionFraction
        viewModel.squishinessFraction = squishinessFraction
        viewModel.proposedTranslation = headerTranslation
    }

    override fun setContainerController(controller: QSContainerController?) {
        qsContainerController.value = controller
    }

    override fun setCollapseExpandAction(action: Runnable?) {
        viewModel.collapseExpandAccessibilityAction = action
    }

    override fun setShouldUpdateSquishinessOnMedia(shouldUpdate: Boolean) {
        viewModel.shouldUpdateSquishinessOnMedia = shouldUpdate
    }

    override fun setInSplitShade(isInSplitShade: Boolean) {
        viewModel.isInSplitShade = isInSplitShade
    }

    override fun setTransitionToFullShadeProgress(
        isTransitioningToFullShade: Boolean,
        qsTransitionFraction: Float,
        qsSquishinessFraction: Float,
    ) {
        viewModel.isTransitioningToFullShade = isTransitioningToFullShade
        viewModel.lockscreenToShadeProgress = qsTransitionFraction
        if (isTransitioningToFullShade) {
            viewModel.squishinessFraction = qsSquishinessFraction
        }
    }

    override fun setFancyClipping(
        leftInset: Int,
        top: Int,
        rightInset: Int,
        bottom: Int,
        cornerRadius: Int,
        visible: Boolean,
        fullWidth: Boolean,
    ) {
        containerView?.clipData =
            visible to
                NotificationScrimClipParams(
                    top,
                    bottom,
                    if (fullWidth) 0 else leftInset,
                    if (fullWidth) 0 else rightInset,
                    cornerRadius,
                )
    }

    override fun isFullyCollapsed(): Boolean {
        return viewModel.isQsFullyCollapsed
    }

    override fun setCollapsedMediaVisibilityChangedListener(listener: Consumer<Boolean>?) {
        collapsedMediaVisibilityChangedListener.value = listener
    }

    override fun setScrollListener(scrollListener: QS.ScrollListener?) {
        this.scrollListener.value = scrollListener
    }

    override fun setOverScrollAmount(overScrollAmount: Int) {
        viewModel.overScrollAmount = overScrollAmount
    }

    override fun setIsNotificationPanelFullWidth(isFullWidth: Boolean) {
        viewModel.isSmallScreen = isFullWidth
    }

    override fun getHeaderTop(): Int {
        return qqsPositionOnRoot.top
    }

    override fun getHeaderBottom(): Int {
        return qqsPositionOnRoot.bottom
    }

    override fun getHeaderLeft(): Int {
        return qqsPositionOnRoot.left
    }

    override fun getHeaderBoundsOnScreen(outBounds: Rect) {
        outBounds.set(qqsPositionOnRoot)
        view?.getBoundsOnScreen(composeViewPositionOnScreen)
            ?: run { composeViewPositionOnScreen.setEmpty() }
        outBounds.offset(composeViewPositionOnScreen.left, composeViewPositionOnScreen.top)
    }

    override fun isHeaderShown(): Boolean {
        return qqsVisible.value
    }

    override fun setDualShade(dualShade: Boolean) {
        dualShadeLayout = dualShade
    }

    override fun setDualShadeSwitchArc(progress: Float, fromQs: Boolean) {
        switchArcProgress = progress
        switchArcFromQs = fromQs
    }

    /**
     * Moves the panel with a running dual shade switch as the notification rows bow with it
     * (Lunaris' panel row offset): the panel trails the switch by the depth of its middle on
     * screen, in one piece. Drawing it in thin bands, each shifted by its own depth, cut the
     * tiles, sliders and text in between apart mid-switch. The ColorOS panel bows its rows
     * itself, see colorOSSwitchArc.
     */
    @Composable
    private fun Modifier.switchArc(): Modifier {
        val rootView = LocalView.current.rootView
        var topInWindow by remember { mutableFloatStateOf(0f) }
        return onGloballyPositioned { topInWindow = it.positionInWindow().y }
            .drawWithContent {
                val progress = switchArcProgress
                if (progress < 0f || size.height <= 0f || colorOSQsStyle) {
                    drawContent()
                    return@drawWithContent
                }
                val rootHeight = rootView.height.coerceAtLeast(1).toFloat()
                val depth = (topInWindow + size.height / 2f) / rootHeight
                val shift =
                    LunarisQsMotion.panelRowOffset(progress, switchArcFromQs, depth, size.width)
                translate(left = shift) { this@drawWithContent.drawContent() }
            }
    }

    override fun isPointInContent(x: Float, y: Float): Boolean {
        return qsContentPositionOnRoot.contains(x.toInt(), y.toInt())
    }

    override fun setQSContentPaddingBottom(padding: Int) {
        bottomContentPadding = padding
    }

    private val configurationListener =
        object : ConfigurationListener {
            override fun onConfigChanged(newConfig: Configuration) {
                view?.dispatchConfigurationChanged(newConfig)
            }
        }

    private fun setListenerCollections() {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var lastQqsHeight = -1
                var lastQqsMediaVisible: Boolean? = null
                this@QSFragmentCompose.view?.setSnapshotBinding {
                    scrollListener.value?.onQsPanelScrollChanged(scrollState.value)
                    if (lastQqsMediaVisible != viewModel.qqsMediaVisible) {
                        lastQqsMediaVisible = viewModel.qqsMediaVisible
                        collapsedMediaVisibilityChangedListener.value?.accept(
                            viewModel.qqsMediaVisible
                        )
                    }
                    if (lastQqsHeight != viewModel.qqsHeight) {
                        lastQqsHeight = viewModel.qqsHeight
                        qqsHeightListener.value?.onQqsHeightChanged()
                    }
                }
                launch {
                    setListenerJob(
                        heightListener,
                        viewModel.containerViewModel.editModeViewModel.isEditing,
                    ) {
                        onQsHeightChanged()
                    }
                }
                launch {
                    setListenerJob(
                        qsContainerController,
                        viewModel.containerViewModel.editModeViewModel.isEditing,
                    ) {
                        setCustomizerShowing(it, EDIT_MODE_TIME_MILLIS.toLong())
                    }
                }
                launch {
                    try {
                        configurationController.addCallback(configurationListener)
                        awaitCancellation()
                    } finally {
                        configurationController.removeCallback(configurationListener)
                    }
                }
            }
        }
    }

    @Composable
    private fun ContentScope.QuickQuickSettingsElement(modifier: Modifier = Modifier) {
        val launchProgress by shadeAnimationInteractor.launchProgress.collectAsStateWithLifecycle()
        val qqsPadding = viewModel.qqsHeaderHeight
        val bottomPadding = viewModel.qqsBottomPadding
        // The ColorOS collapsed header runs below its fixed height with the large clock and the
        // carrier row, so what is under it starts that much lower. A large screen header (no qqs
        // padding) is not changed by the style.
        val colorOSHeaderExtra =
            if (LocalColorOSQsStyle.current && qqsPadding > 0) {
                with(LocalDensity.current) {
                    dimensionResource(R.dimen.qqs_coloros_header_extra).roundToPx()
                }
            } else {
                0
            }
        DisposableEffect(Unit) {
            qqsVisible.value = true

            onDispose { qqsVisible.value = false }
        }
        val squishiness by
            viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness
                .collectAsStateWithLifecycle()

        Column(modifier = modifier.sysuiResTag(ResIdTags.quickQsPanel)) {
            Box(
                modifier =
                    Modifier.fillMaxWidth()
                        .onPlaced { coordinates ->
                            val (leftFromRoot, topFromRoot) = coordinates.positionInRoot().round()
                            qqsPositionOnRoot.set(
                                leftFromRoot,
                                topFromRoot,
                                leftFromRoot + coordinates.size.width,
                                topFromRoot + coordinates.size.height,
                            )
                            if (squishiness == 1f) {
                                viewModel.qqsHeight = coordinates.size.height
                            }
                        }
                        // Use an approach layout to determien the height without squishiness, as
                        // that's the value that NPVC and QuickSettingsController care about
                        // (measured height).
                        .approachLayout(isMeasurementApproachInProgress = { squishiness < 1f }) {
                            measurable,
                            constraints ->
                            viewModel.qqsHeight = lookaheadSize.height
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .padding(
                            top = { qqsPadding + colorOSHeaderExtra },
                            bottom = { bottomPadding },
                        )
            ) {
                // When always compose is false, this will always be true, and we'll be
                // listening whenever this is composed. When always compose is true, we
                // listen if we are visible and not fully expanded
                val isListening: () -> Boolean =
                    remember(viewModel) {
                            derivedStateOf {
                                viewModel.isQsVisibleAndAnyShadeExpanded &&
                                    viewModel.expansionState.progress < 1f &&
                                    !viewModel.isEditing
                            }
                        }
                        .let { state -> { state.value } }
                val Tiles =
                    @Composable {
                        QuickQuickSettings(
                            viewModel = viewModel.quickQuickSettingsViewModel,
                            listening = isListening,
                        )
                    }
                val Media =
                    @Composable {
                        if (viewModel.qqsMediaVisible) {
                            MediaObject(
                                // In order to have stable constraints passed to the AndroidView
                                // during expansion (available height changing due to squishiness),
                                // We always allow the media here to be as tall as it wants.
                                // (b/383085298)
                                modifier = Modifier.requiredHeightIn(max = Dp.Infinity),
                                mediaHost = viewModel.qqsMediaHost,
                                mediaPresentationStyle =
                                    if (viewModel.qqsMediaInRow) {
                                        MediaPresentationStyle.Compressed
                                    } else {
                                        MediaPresentationStyle.Default
                                    },
                                onSwipeToDismiss = viewModel::onMediaSwipeToDismiss,
                                mediaViewModelFactory = viewModel.mediaViewModelFactory,
                                behavior = viewModel.qqsMediaUiBehavior,
                                visible = isListening,
                                location = Media.Location.SHADE,
                                expansion = { viewModel.expansionState.progress },
                            )
                        }
                    }

                val BrightnessSlider: @Composable () -> Unit = {
                    if (LocalQsPanelStyle.current == QsPanelStyle.ONEUI) {
                        // The One UI pill of the panel, so the collapsed shade does not show the
                        // stock slider and it keeps its shape as it moves into the panel.
                        Element(
                            Elements.BrightnessSlider,
                            modifier =
                                Modifier.fillMaxWidth().height { OneUiSliderHeight.roundToPx() },
                        ) {
                            OneUiBrightnessSlider(
                                viewModel.containerViewModel.brightnessSliderViewModel,
                                Modifier.fillMaxSize(),
                            )
                        }
                    } else {
                        Element(Elements.BrightnessSlider, modifier = modifier) {
                            BrightnessSlider(viewModel, layoutState)
                        }
                    }
                }
                if (viewModel.isQsEnabled) {
                    Box(
                        modifier =
                            Modifier.collapseExpandSemanticAction(
                                    stringResource(
                                        id = R.string.accessibility_quick_settings_expand
                                    )
                                )
                                .padding(horizontal = qsHorizontalMargin())
                    ) {
                        // The MyUI and Harmony panels keep their header on screen while QS
                        // collapses, so the collapsed shade is the top of the panel.
                        val headerStyle = styledHeaderStyle()
                        if (headerStyle != null) {
                            // As with ColorOS, the notifications side of the dual shade has no
                            // quick settings, only the slim header above it.
                            if (!dualShadeLayout) {
                                PanelStyleHeader(headerStyle, title = false)
                            }
                        } else if (LocalColorOSQsStyle.current) {
                            // The top of the ColorOS panel. The notifications side of the dual
                            // shade has no quick settings at all, as on ColorOS, where the
                            // control center is a shade of its own.
                            if (!dualShadeLayout) {
                                ColorOSCollapsedQuickSettings(isListening, { launchProgress })
                            }
                        } else {
                            QuickQuickSettingsLayout(
                                brightness =
                                    if (viewModel.brightnessInGrid) { {} } else BrightnessSlider,
                                tiles = Tiles,
                                media = Media,
                                mediaInRow = viewModel.qqsMediaInRow,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }

    /**
     * The edit button of the MyUI, Harmony and One UI panels. They draw their own tiles, so the
     * button the stock grid shows by its page indicator is missing; PenguinOS puts it at the end
     * under these panels, or [atTop] over them in the dual shade.
     */
    @Composable
    private fun StyledPanelEditButton(atTop: Boolean = false) {
        val editButton =
            rememberViewModel("StyledPanelEditButton") {
                viewModel.editModeButtonViewModelFactory.create()
            }
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(top = if (atTop) 0.dp else 8.dp, bottom = if (atTop) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            EditModeButton(
                viewModel = editButton,
                isVisible = viewModel.isQsVisibleAndAnyShadeExpanded,
            )
        }
    }

    /**
     * The quick settings of the collapsed shade in the ColorOS style: the top modules of the
     * panel, with the same media card, and the stock media host hidden under it so the media
     * animation of the shade still has a place to land.
     */
    @Composable
    private fun ContentScope.ColorOSCollapsedQuickSettings(
        isListening: () -> Boolean,
        launchProgress: () -> Float,
    ) {
        val containerViewModel = viewModel.containerViewModel
        ColorOSQuickQuickSettings(
            tiles = containerViewModel.tileGridViewModel.tileViewModels,
            infiniteGridLayout = infiniteGridLayout,
            brightnessViewModel = containerViewModel.brightnessSliderViewModel,
            audioVolumeInteractor = audioVolumeInteractor,
            showMedia = viewModel.qqsMediaVisible && colorOSMediaSessions.current != null,
            media = { mediaModifier -> ColorOSMedia(mediaModifier) },
            mediaHost = { hostModifier ->
                if (viewModel.qqsMediaVisible) {
                    MediaObject(
                        mediaHost = viewModel.qqsMediaHost,
                        modifier = hostModifier.graphicsLayer { alpha = 0f },
                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                        mediaPresentationStyle = MediaPresentationStyle.Compressed,
                        onSwipeToDismiss = viewModel::onMediaSwipeToDismiss,
                        behavior = viewModel.qqsMediaUiBehavior,
                        visible = isListening,
                        location = Media.Location.SHADE,
                        expansion = { 0f },
                    )
                }
            },
            listening = isListening,
            // The same margins as the panel, so the modules line up with its top.
            modifier = Modifier.padding(horizontal = 23.dp),
            // The glass fades out with the collapsed shade as the panel takes over.
            glassAlpha = {
                if (viewModel.isQsVisibleAndAnyShadeExpanded && !viewModel.isEditing) {
                    viewModel.viewAlpha *
                        (1f - viewModel.expansionState.progress) *
                        colorOSLaunchGlassFade(launchProgress())
                } else {
                    0f
                }
            },
            expansion = { viewModel.panelExpansionFraction },
            onOpenDevices = {
                activityStarter.postStartActivityDismissingKeyguard(
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                    /* delay= */ 0,
                )
            },
        )
    }

    /** The ColorOS media card of the playing session, in the panel and the collapsed shade. */
    @Composable
    private fun ColorOSMedia(mediaModifier: Modifier) {
        val data = colorOSMediaSessions.current ?: return
        val colorOSArtFill by
            qsPanelStyleRepository.colorOSMediaArtFill.collectAsStateWithLifecycle()
        ColorOSMediaCard(
            data = data,
            artFill = colorOSArtFill,
            onOpen = { intent -> activityStarter.postStartActivityDismissingKeyguard(intent) },
            onOutputSwitcher = ::showMediaOutput,
            modifier = mediaModifier,
        )
    }

    /**
     * Same as the stock player: the app's own output intent when it has one, the system output
     * switcher otherwise.
     */
    private fun showMediaOutput(mediaData: MediaData) {
        val deviceIntent = mediaData.device?.intent
        if (deviceIntent != null) {
            if (deviceIntent.isActivity) {
                activityStarter.postStartActivityDismissingKeyguard(deviceIntent)
            }
        } else {
            mediaOutputDialogManager.createAndShow(
                mediaData.packageName,
                /* aboveStatusBar= */ true,
                /* view= */ null,
                UserHandle.getUserHandleForUid(mediaData.appUid),
                mediaData.token,
                /* useSystemColors= */ false,
            )
        }
    }

    /** The panel style whose header stays on screen as QS collapses, or null for the others. */
    @Composable
    private fun styledHeaderStyle(): QsPanelStyle? =
        LocalQsPanelStyle.current?.takeIf { it == QsPanelStyle.MYUI || it == QsPanelStyle.HARMONY }

    /**
     * The top of the MyUI and Harmony panels, the same in the collapsed shade and in the panel. It
     * is one element of both scenes, so it stays where it is while the rest of the panel fades in
     * under it. The Harmony title belongs to the panel alone and fades in with it.
     */
    @Composable
    private fun ContentScope.PanelStyleHeader(style: QsPanelStyle, title: Boolean) {
        val containerViewModel = viewModel.containerViewModel
        val tiles = containerViewModel.tileGridViewModel.tileViewModels
        val interactive = viewModel.isQsVisibleAndAnyShadeExpanded
        Column(Modifier.fillMaxWidth()) {
            if (title && style == QsPanelStyle.HARMONY) {
                HarmonyTitle(Modifier.graphicsLayer { alpha = viewModel.expansionState.progress })
            }
            Element(PanelStyleHeaderKey, Modifier) {
                if (style == QsPanelStyle.MYUI) {
                    MyUiHeader(
                        tiles = tiles,
                        brightnessViewModel = containerViewModel.brightnessSliderViewModel,
                        audioVolumeInteractor = audioVolumeInteractor,
                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                        mediaBehavior = viewModel.qsMediaUiBehavior,
                        showMedia = viewModel.qsMediaVisible,
                        interactive = interactive,
                    )
                } else {
                    HarmonyHeader(
                        tiles = tiles,
                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                        mediaBehavior = viewModel.qsMediaUiBehavior,
                        showMedia = viewModel.qsMediaVisible,
                        interactive = interactive,
                    )
                }
            }
        }
    }

    /**
     * Fades the glass of the tiles in [content] out like the ColorOS glass while an activity opens
     * from the shade, and hides it whenever the panel is. The MyUI, Harmony and One UI panels draw
     * their tile backgrounds as blur regions of the window, which SurfaceFlinger draws and which do
     * not follow the alpha of the content. The shade is closed in a single step when the launch
     * ends, so without this the backgrounds stayed over the app for a few frames and flickered.
     */
    @Composable
    private fun PanelGlassFade(content: @Composable () -> Unit) {
        val launchProgress by shadeAnimationInteractor.launchProgress.collectAsStateWithLifecycle()
        val outer = LocalGlassBlurAlpha.current
        val alpha =
            remember(outer) {
                {
                    if (viewModel.isQsVisibleAndAnyShadeExpanded) {
                        outer() * viewModel.viewAlpha * colorOSLaunchGlassFade(launchProgress)
                    } else {
                        0f
                    }
                }
            }
        CompositionLocalProvider(LocalGlassBlurAlpha provides alpha, content = content)
    }

    /**
     * Gives the scrollers in [content] the stretch of the ColorOS control center when the ColorOS
     * style is on, and leaves the overscroll they would get otherwise as it is.
     */
    @Composable
    private fun ColorOSOverscroll(content: @Composable () -> Unit) {
        val default = LocalOverscrollFactory.current
        val colorOS = rememberColorOSOverscrollEffectFactory()
        CompositionLocalProvider(
            LocalOverscrollFactory provides if (LocalColorOSQsStyle.current) colorOS else default,
            content = content,
        )
    }

    @Composable
    private fun ContentScope.QuickSettingsElement(modifier: Modifier = Modifier) {
        val launchProgress by shadeAnimationInteractor.launchProgress.collectAsStateWithLifecycle()
        val qqsPadding = viewModel.qqsHeaderHeight
        // The ColorOS header is taller than the stock one. A large screen header (no qqs padding)
        // is not changed by the style.
        val colorOSHeader = LocalColorOSQsStyle.current && qqsPadding > 0
        val qsExtraPadding =
            dimensionResource(
                if (colorOSHeader) {
                    R.dimen.qs_coloros_header_height
                } else {
                    R.dimen.qs_panel_padding_top
                }
            )
        val dualShadeTopMargin = dimensionResource(R.dimen.dual_shade_notifications_top_margin)
        Column(
            modifier =
                modifier.collapseExpandSemanticAction(
                    stringResource(id = R.string.accessibility_quick_settings_collapse)
                )
        ) {
            val headerStyle = styledHeaderStyle()
            // In the dual shade the edit button of the styled panels stays at the top, above the
            // scroller, as the toolbar of AOSP's dual shade does, instead of at the end.
            val topEditButton =
                dualShadeLayout &&
                    (headerStyle != null || LocalQsPanelStyle.current == QsPanelStyle.ONEUI)
            if (viewModel.isQsEnabled && (headerStyle != null || topEditButton)) {
                // Under the expanded shade header, where the scroller would start the panel.
                Box(
                    Modifier.padding(
                            top = {
                                qqsPadding +
                                    (if (colorOSHeader || dualShadeLayout) 0
                                    else qsExtraPadding.roundToPx()) +
                                    if (dualShadeLayout) dualShadeTopMargin.roundToPx() else 0
                            }
                        )
                        .padding(horizontal = qsHorizontalMargin())
                ) {
                    Column {
                        if (topEditButton) {
                            // The carrier and the battery estimate, as AOSP's dual shade opens
                            // its quick settings side with, above the toolbar.
                            QuickSettingsOverlayHeader(
                                viewModel = viewModel.containerViewModel.shadeHeaderViewModel
                            )
                            Spacer(Modifier.height { QuickSettingsShade.Dimensions.ShortPadding.roundToPx() })
                            StyledPanelEditButton(atTop = true)
                        }
                        if (headerStyle != null) PanelStyleHeader(headerStyle, title = true)
                    }
                }
            }
            if (viewModel.isQsEnabled) {
                Element(Elements.QuickSettingsContent, modifier = Modifier.weight(1f)) {
                    // scrollState never changes
                    LaunchedEffect(Unit) {
                        snapshotFlow { viewModel.isQsFullyCollapsed }
                            .collect { collapsed ->
                                if (collapsed) {
                                    scrollState.scrollTo(0)
                                }
                            }
                    }

                    Column(
                        modifier =
                            Modifier.fillMaxSize()
                                .onPlaced { coordinates ->
                                    val positionOnScreen = coordinates.positionOnScreen()
                                    val left = positionOnScreen.x
                                    val right = left + coordinates.size.width
                                    val top = positionOnScreen.y
                                    val bottom = top + coordinates.size.height
                                    viewModel.applyNewQsScrollerBounds(
                                        left = left,
                                        top = top,
                                        right = right,
                                        bottom = bottom,
                                    )
                                }
                                .offset {
                                    IntOffset(
                                        x = 0,
                                        y = viewModel.qsScrollTranslationY.fastRoundToInt(),
                                    )
                                }
                                .onSizeChanged { viewModel.qsScrollHeight = it.height }
                                .verticalScroll(
                                    scrollState,
                                    // The portrait ColorOS layout fits the screen and must not
                                    // scroll; landscape, or a screen it cannot shrink to, scrolls.
                                    enabled =
                                        !LocalColorOSQsStyle.current ||
                                            !colorOSContentFits ||
                                            LocalConfiguration.current.orientation ==
                                                Configuration.ORIENTATION_LANDSCAPE,
                                )
                                .padding(bottom = ColorOSBottomPadding)
                                .sysuiResTag(ResIdTags.qsScroll)
                    ) {
                        val containerViewModel = viewModel.containerViewModel
                        // The room of the ColorOS header is part of the panel, which draws the
                        // buttons in it.
                        Spacer(
                            modifier =
                                Modifier.height {
                                    // The header of these panels is drawn above the scroller.
                                    if (headerStyle != null || topEditButton) {
                                        0
                                    } else {
                                        qqsPadding +
                                            (if (colorOSHeader || dualShadeLayout) 0
                                            else qsExtraPadding.roundToPx()) +
                                            if (dualShadeLayout) {
                                                dualShadeTopMargin.roundToPx()
                                            } else {
                                                0
                                            }
                                    }
                                }
                        )
                        // As in AOSP's dual shade, the quick settings side of the panels
                        // without a header of their own opens with the carrier and the battery
                        // estimate under the slim header.
                        if (dualShadeLayout && LocalQsPanelStyle.current in AospHeaderStyles) {
                            QuickSettingsOverlayHeader(
                                viewModel = containerViewModel.shadeHeaderViewModel,
                                modifier = Modifier.padding(horizontal = qsHorizontalMargin()),
                            )
                            Spacer(Modifier.height { QuickSettingsShade.Dimensions.ShortPadding.roundToPx() })
                        }
                        val BrightnessSlider: @Composable () -> Unit = {
                            Element(Elements.BrightnessSlider, modifier = modifier) {
                                BrightnessSlider(viewModel, layoutState)
                            }
                        }
                        // When always compose is false, this will always be true, and
                        // we'll be listening whenever this is composed. When always
                        // compose is true, we look a the second condition and we'll
                        // listen if QS is visible AND we are not fully collapsed.
                        val isListening: () -> Boolean =
                            remember(viewModel) {
                                    derivedStateOf {
                                        viewModel.isQsVisibleAndAnyShadeExpanded &&
                                            viewModel.expansionState.progress >
                                                QSFragmentComposeViewModel.QS_LISTENING_THRESHOLD &&
                                            !viewModel.isEditing &&
                                            !viewModel.isStackScrollerOverscrolling
                                    }
                                }
                                .let { state -> { state.value } }
                        val TileGrid =
                            @Composable {
                                Box {
                                    GridAnchor()

                                    TileGrid(
                                        viewModel = containerViewModel.tileGridViewModel,
                                        modifier = Modifier.fillMaxWidth(),
                                        listening = isListening,
                                    )
                                }
                            }
                        val Media =
                            @Composable {
                                if (viewModel.qsMediaVisible) {
                                    MediaObject(
                                        mediaHost = viewModel.qsMediaHost,
                                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                                        mediaPresentationStyle = MediaPresentationStyle.Default,
                                        onSwipeToDismiss = viewModel::onMediaSwipeToDismiss,
                                        behavior = viewModel.qsMediaUiBehavior,
                                        visible = isListening,
                                        location = Media.Location.QS,
                                        expansion = { viewModel.expansionState.progress },
                                    )
                                }
                            }
                        Box(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .onGloballyPositioned { coordinates ->
                                        val (left, top) = coordinates.positionInRoot().round()
                                        qsContentPositionOnRoot.set(
                                            left,
                                            top,
                                            left + coordinates.size.width,
                                            top + coordinates.size.height,
                                        )
                                    }
                                    .sysuiResTag(ResIdTags.quickSettingsPanel)
                                    .padding(
                                        top =
                                            if (dualShadeLayout) {
                                                0.dp
                                            } else {
                                                QuickSettingsShade.Dimensions.VerticalPadding
                                            },
                                        start = qsHorizontalMargin(),
                                        end = qsHorizontalMargin(),
                                    )
                        ) {
                            if (LocalColorOSQsStyle.current) {
                                // What is left of the scroller under the header and the padding
                                // around the panel, for the panel to size itself to.
                                val density = LocalDensity.current
                                val colorOSAvailableHeight =
                                    if (viewModel.qsScrollHeight > 0) {
                                        with(density) {
                                            (viewModel.qsScrollHeight -
                                                    qqsPadding -
                                                    qsExtraPadding.roundToPx() -
                                                    QuickSettingsShade.Dimensions.VerticalPadding
                                                        .roundToPx() -
                                                    ColorOSBottomPadding.roundToPx())
                                                .toDp()
                                        }
                                    } else {
                                        Dp.Unspecified
                                    }
                                Box {
                                    GridAnchor()
                                    ColorOSQuickSettingsLayout(
                                        tiles = containerViewModel.tileGridViewModel.tileViewModels,
                                        gridLayout = containerViewModel.tileGridViewModel.gridLayout,
                                        infiniteGridLayout = infiniteGridLayout,
                                        brightnessViewModel =
                                            containerViewModel.brightnessSliderViewModel,
                                        audioVolumeInteractor = audioVolumeInteractor,
                                        showMedia =
                                            viewModel.qsMediaVisible &&
                                                colorOSMediaSessions.current != null,
                                        mediaHost = { hostModifier ->
                                            // The stock QS media host stays in the slot, hidden
                                            // under the ColorOS card, so the stock media
                                            // animation from QQS lands here instead of flying
                                            // off to the top of the screen.
                                            if (viewModel.qsMediaVisible) {
                                                MediaObject(
                                                    mediaHost = viewModel.qsMediaHost,
                                                    modifier =
                                                        hostModifier.graphicsLayer { alpha = 0f },
                                                    mediaViewModelFactory =
                                                        viewModel.mediaViewModelFactory,
                                                    mediaPresentationStyle =
                                                        MediaPresentationStyle.Compressed,
                                                    onSwipeToDismiss =
                                                        viewModel::onMediaSwipeToDismiss,
                                                    behavior = viewModel.qsMediaUiBehavior,
                                                    visible = isListening,
                                                    // Fully qualified: the local `Media` lambda
                                                    // shadows the class here.
                                                    location =
                                                        com.android.systemui.media.remedia.ui
                                                            .compose.Media.Location.QS,
                                                    expansion = { 0f },
                                                )
                                            }
                                        },
                                        media = { mediaModifier -> ColorOSMedia(mediaModifier) },
                                        listening = isListening,
                                        // ColorOS 17 uses ~39dp side margins; the stock QS
                                        // margin already gives ~16dp, so add the rest.
                                        modifier = Modifier.padding(horizontal = 23.dp),
                                        availableHeight = colorOSAvailableHeight,
                                        onFitChanged = { colorOSContentFits = it },
                                        headerHeight = if (colorOSHeader) qsExtraPadding else 0.dp,
                                        header = {
                                            val editButton =
                                                rememberViewModel("ColorOSHeaderEdit") {
                                                    viewModel.editModeButtonViewModelFactory
                                                        .create()
                                                }
                                            val settings by
                                                viewModel.footerActionsViewModel.settings
                                                    .collectAsStateWithLifecycle(null)
                                            ColorOSHeaderButtons(
                                                onEdit = { editButton.onButtonClick() },
                                                onSettings = settings?.onClick,
                                                onEditLongClick = settings?.onLongClick,
                                                onSettingsLongClick =
                                                    viewModel.footerActionsViewModel
                                                        .onPowerMenuClick,
                                            )
                                        },
                                        onOpenDevices = {
                                            activityStarter.postStartActivityDismissingKeyguard(
                                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                                                /* delay= */ 0,
                                            )
                                        },
                                        expansion = {
                                            viewModel.expansionState.progress *
                                                viewModel.panelExpansionFraction
                                        },
                                        // The glass is drawn by SurfaceFlinger and does not
                                        // follow the alpha of this layer, so it follows the same
                                        // alpha and is hidden whenever the panel is.
                                        glassAlpha = {
                                            if (viewModel.isQsVisibleAndAnyShadeExpanded &&
                                                !viewModel.isEditing
                                            ) {
                                                viewModel.viewAlpha *
                                                    colorOSLaunchGlassFade(launchProgress)
                                            } else {
                                                0f
                                            }
                                        },
                                    )
                                }
                            } else if (LocalQsPanelStyle.current == QsPanelStyle.MYUI) {
                                Column {
                                    MyUiQuickSettingsLayout(
                                        showHeader = false,
                                        tiles = containerViewModel.tileGridViewModel.tileViewModels,
                                        brightnessViewModel =
                                            containerViewModel.brightnessSliderViewModel,
                                        audioVolumeInteractor = audioVolumeInteractor,
                                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                                        mediaBehavior = viewModel.qsMediaUiBehavior,
                                        showMedia = viewModel.qsMediaVisible,
                                        interactive = viewModel.isQsVisibleAndAnyShadeExpanded,
                                    )
                                    if (!topEditButton) StyledPanelEditButton()
                                }
                            } else if (LocalQsPanelStyle.current == QsPanelStyle.HARMONY) {
                                Column {
                                    HarmonyQuickSettingsLayout(
                                        showHeader = false,
                                        tiles = containerViewModel.tileGridViewModel.tileViewModels,
                                        brightness = {
                                            Element(Elements.BrightnessSlider, modifier = modifier) {
                                                BrightnessSlider(
                                                    viewModel,
                                                    layoutState,
                                                    dimensions =
                                                        BrightnessSliderDimensions.Default.copy(
                                                            trackHeight = 56.dp,
                                                            verticalPadding = 0.dp,
                                                            backgroundRoundedCorner = 28.dp,
                                                        ),
                                                )
                                            }
                                        },
                                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                                        mediaBehavior = viewModel.qsMediaUiBehavior,
                                        showMedia = viewModel.qsMediaVisible,
                                        interactive = viewModel.isQsVisibleAndAnyShadeExpanded,
                                    )
                                    if (!topEditButton) StyledPanelEditButton()
                                }
                            } else if (LocalQsPanelStyle.current == QsPanelStyle.ONEUI) {
                                val largeTiles by
                                    viewModel.quickQuickSettingsViewModel.iconTilesViewModel
                                        .largeTiles
                                        .collectAsStateWithLifecycle()
                                Column {
                                    OneUiQuickSettingsPanel(
                                        tiles = containerViewModel.tileGridViewModel.tileViewModels,
                                        largeTileSpecs = largeTiles.map { it.spec }.toSet(),
                                        // The One UI pill, so brightness looks like the volume
                                        // row under it.
                                        brightness = {
                                            Element(
                                                Elements.BrightnessSlider,
                                                modifier = Modifier.fillMaxSize(),
                                            ) {
                                                OneUiBrightnessSlider(
                                                    containerViewModel.brightnessSliderViewModel,
                                                    Modifier.fillMaxSize(),
                                                )
                                            }
                                        },
                                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                                        mediaBehavior = viewModel.qsMediaUiBehavior,
                                        showMedia = viewModel.qsMediaVisible,
                                        interactive = viewModel.isQsVisibleAndAnyShadeExpanded,
                                    )
                                    if (!topEditButton) StyledPanelEditButton()
                                }
                            } else {
                                // The Nothing style draws the sliders inside its tile grid when
                                // the layout has slider entries, instead of the top or bottom one.
                                val nothingSlidersInGrid =
                                    LocalNothingQsStyle.current &&
                                        rememberNothingLayout().sliders.isNotEmpty()
                                val nothingSliderContent: @Composable (NothingSliderKind) -> Unit =
                                    remember(viewModel, layoutState) {
                                        @Composable { kind: NothingSliderKind ->
                                            BrightnessSlider(
                                                viewModel,
                                                layoutState,
                                                part =
                                                    if (kind == NothingSliderKind.Brightness) {
                                                        SliderPart.BrightnessOnly
                                                    } else {
                                                        SliderPart.VolumeOnly
                                                    },
                                                dimensions =
                                                    BrightnessSliderDimensions.Default.copy(
                                                        verticalPadding = 0.dp
                                                    ),
                                            )
                                        }
                                    }
                                // A Remix look can put tall brightness and volume sliders next to
                                // the media card. Only the Remix style does.
                                val circlesRow =
                                    LocalRemixQsStyle.current &&
                                        LocalQsTweaks.current.slidersByMediaIn(
                                            LocalQsStyle.current
                                        ) &&
                                        viewModel.qsMediaVisible &&
                                        !viewModel.qsMediaInRow
                                val brightnessShown = rememberQsBrightnessSettings().showSlider != 0
                                CompositionLocalProvider(
                                    LocalNothingSliderContent provides nothingSliderContent
                                ) {
                                    QuickSettingsLayout(
                                        brightness =
                                            if (
                                                viewModel.isBrightnessSliderVisible &&
                                                    !nothingSlidersInGrid &&
                                                    !circlesRow
                                            ) {
                                                BrightnessSlider
                                            } else {
                                                {}
                                            },
                                        tiles = TileGrid,
                                        media =
                                            if (circlesRow) {
                                                {
                                                    QsCirclesMediaRow(
                                                        media = Media,
                                                        brightness =
                                                            viewModel.containerViewModel
                                                                .brightnessSliderViewModel
                                                                .takeIf {
                                                                    viewModel
                                                                        .isBrightnessSliderVisible &&
                                                                        brightnessShown
                                                                },
                                                        volume = audioVolumeInteractor,
                                                    )
                                                }
                                            } else {
                                                Media
                                            },
                                        mediaInRow = viewModel.qsMediaInRow,
                                        mediaAbove =
                                            LocalQsTweaks.current.mediaPlaceIn(
                                                LocalQsStyle.current
                                            ) == QsMediaPlace.ABOVE,
                                    )
                                }
                            }
                        }
                    }
                }
                // The ColorOS panel has no footer, its buttons are in the header.
                if (!LocalColorOSQsStyle.current) {
                    QuickSettingsTheme {
                        Element(
                            Elements.FooterActions,
                            Modifier.sysuiResTag(ResIdTags.qsFooterActions),
                        ) {
                            FooterActions(viewModel = viewModel.footerActionsViewModel)
                        }
                    }
                }
            }
            Spacer(Modifier.height { bottomContentPadding }.fillMaxWidth())
        }
    }

    @Composable
    private fun BrightnessSlider(
        viewModel: QSFragmentComposeViewModel,
        layoutState: SceneTransitionLayoutState,
        part: SliderPart = SliderPart.Both,
        dimensions: BrightnessSliderDimensions = BrightnessSliderDimensions.Default,
    ) {
        Box(
            Modifier.systemGestureExclusionInShade(
                enabled = {
                    /*
                     * While we are transitioning into QS (either from QQS
                     * or from gone), the global position of the brightness
                     * slider will change in every frame. This causes
                     * the modifier to send a new gesture exclusion
                     * rectangle on every frame. Instead, only apply the
                     * modifier when this is settled.
                     */
                    layoutState.transitionState is TransitionState.Idle &&
                        viewModel.isNotTransitioning
                }
            )
        ) {
            AlwaysDarkMode {
                QsStyleSliderFrame(qsSliderStyle()) {
                    BrightnessSliderContainer(
                        viewModel =
                            viewModel.containerViewModel.brightnessSliderViewModel,
                        containerColors =
                            ContainerColors(
                                Color.Transparent,
                                ContainerColors.defaultContainerColor,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                        dimensions = dimensions,
                        part = part,
                    )
                }
            }
        }
    }

    @Composable
    private fun EditModeElement(modifier: Modifier = Modifier) {
        // No need for top padding, the Scaffold inside takes care of the correct insets
        val horizontalPadding = QuickSettingsShade.Dimensions.HorizontalPadding
        EditMode(
            viewModel = viewModel.containerViewModel.editModeViewModel,
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = { horizontalPadding.roundToPx() })
                    .padding(top = { viewModel.qqsHeaderHeight }),
        )
    }

    private fun Modifier.collapseExpandSemanticAction(label: String): Modifier {
        return viewModel.collapseExpandAccessibilityAction?.let {
            semantics {
                customActions =
                    listOf(
                        CustomAccessibilityAction(label) {
                            it.run()
                            true
                        }
                    )
            }
        } ?: this
    }

    private fun registerDumpable() {
        val instanceId = instanceProvider.getNextId()
        // Add an instanceId because the system may have more than 1 of these when re-inflating and
        // DumpManager doesn't like repeated identifiers. Also, put it first because DumpHandler
        // matches by end.
        val stringId = "$instanceId-QSFragmentCompose"
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                try {
                    dumpManager.registerNormalDumpable(stringId, this@QSFragmentCompose)
                    awaitCancellation()
                } finally {
                    dumpManager.unregisterDumpable(stringId)
                }
            }
        }
    }

    private val clipData
        get() = containerView?.clipData

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.asIndenting().run {
            printSection("NotificationScrimClippingParams") {
                println("isEnabled", clipData?.first)
                println("params", clipData?.second)
            }
            printSection("QQS positioning") {
                println("qqsHeight", "${headerHeight}px")
                println("qqsTop", "${headerTop}px")
                println("qqsBottom", "${headerBottom}px")
                println("qqsLeft", "${headerLeft}px")
                println("qqsPositionOnRoot", qqsPositionOnRoot)
                val rect = Rect()
                getHeaderBoundsOnScreen(rect)
                println("qqsPositionOnScreen", rect)
            }
            println("QQS visible", qqsVisible.value)
            println("bottom QS padding", bottomContentPadding)
            if (::viewModel.isInitialized) {
                printSection("View Model") { viewModel.dump(this@run, args) }
            }
        }
    }
}

private suspend inline fun <Listener : Any, Data> setListenerJob(
    listenerFlow: MutableStateFlow<Listener?>,
    dataFlow: Flow<Data>,
    crossinline onCollect: suspend Listener.(Data) -> Unit,
) {
    coroutineScope {
        try {
            listenerFlow.collectLatest { listenerOrNull ->
                listenerOrNull?.let { currentListener ->
                    launch {
                        // Called when editing mode changes
                        dataFlow.collect { currentListener.onCollect(it) }
                    }
                }
            }
            awaitCancellation()
        } finally {
            listenerFlow.value = null
        }
    }
}

private val instanceProvider =
    object {
        private var currentId = 0

        fun getNextId(): Int {
            return currentId++
        }
    }

object SceneKeys {
    val QuickQuickSettings = SceneKey("QuickQuickSettingsScene")
    val QuickSettings = SceneKey("QuickSettingsScene")
    val EditMode = SceneKey("EditModeScene")

    val TransitionState.Transition.debugName: String
        get() = "[from=${fromContent.debugName}, to=${toContent.debugName}]"

    fun QSFragmentComposeViewModel.QSExpansionState.toIdleSceneKey(): SceneKey {
        return when {
            progress < 0.5f -> QuickQuickSettings
            else -> QuickSettings
        }
    }

    val QqsTileElementMatcher =
        object : ElementMatcher {
            override fun matches(key: ElementKey, content: ContentKey): Boolean {
                return content == SceneKeys.QuickQuickSettings &&
                    Elements.TileElementMatcher.matches(key, content)
            }
        }
}

private suspend fun synchronizeQsState(
    state: MutableSceneTransitionLayoutState,
    editMode: Flow<Boolean>,
    expansion: Flow<Float>,
) {
    coroutineScope {
        val animationScope = this

        var currentTransition: ExpansionTransition? = null

        fun snapTo(scene: SceneKey) {
            state.snapTo(scene)
            currentTransition = null
        }

        editMode.combine(expansion, ::Pair).collectLatest { (editMode, progress) ->
            if (editMode && state.currentScene != SceneKeys.EditMode) {
                state.setTargetScene(SceneKeys.EditMode, animationScope)?.second?.join()
            } else if (!editMode && state.currentScene == SceneKeys.EditMode) {
                state.setTargetScene(SceneKeys.QuickSettings, animationScope)?.second?.join()
            }
            if (!editMode) {
                when (progress) {
                    0f -> snapTo(QuickQuickSettings)
                    1f -> snapTo(QuickSettings)
                    else -> {
                        val transition = currentTransition
                        if (transition != null) {
                            transition.progress = progress
                            return@collectLatest
                        }

                        val newTransition =
                            ExpansionTransition(progress).also { currentTransition = it }
                        state.startTransitionImmediately(
                            animationScope = animationScope,
                            transition = newTransition,
                        )
                    }
                }
            }
        }
    }
}

private class ExpansionTransition(currentProgress: Float) :
    TransitionState.Transition.ChangeScene(
        fromScene = QuickQuickSettings,
        toScene = QuickSettings,
    ) {
    override val currentScene: SceneKey
        get() {
            // This should return the logical scene. If the QS STLState is only driven by
            // synchronizeQSState() then it probably does not matter which one we return, this is
            // only used to compute the current user actions of a STL.
            return QuickQuickSettings
        }

    override var progress: Float by mutableFloatStateOf(currentProgress)

    override val progressVelocity: Float
        get() = 0f

    override val isInitiatedByUserInput: Boolean
        get() = true

    override val isUserInputOngoing: Boolean
        get() = true

    private val finishCompletable = CompletableDeferred<Unit>()

    override suspend fun run() {
        // This transition runs until it is interrupted by another one.
        finishCompletable.await()
    }

    override fun freezeAndAnimateToCurrentState() {
        finishCompletable.complete(Unit)
    }
}

private const val EDIT_MODE_TIME_MILLIS = 500

/**
 * Performs different touch handling based on the state of the ComposeView:
 * * Ignore touches below the value returned by [clipData.second.top], when clipping is enabled, as
 *   per [clipData.first].
 * * Intercept touches that would overscroll QS forward and instead allow them to be used to close
 *   the shade.
 * * Ignore touches in [isInBottomReservedArea] (bottom area when editing). This allows the shade to
 *   close on bottom swipes when editing when using gesture nav.
 */
private class FrameLayoutTouchPassthrough(
    context: Context,
    private val canScrollQs: CanScrollQs,
    private val emitMotionEventForFalsing: () -> Unit,
    private val logBuffer: TableLogBuffer,
    private val backgroundDispatcher: CoroutineDispatcher,
    private val isInBottomReservedArea: (Float, Float) -> Boolean,
) : FrameLayout(context) {

    private val lastConfig = Configuration(context.resources.configuration)

    init {
        repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launchTraced("FrameLayoutTouchPassthrough.logs", backgroundDispatcher) {
                    _clipData
                        .pairwise(initialValue = false to NotificationScrimClipParams())
                        .collect { (prev, new) ->
                            logBuffer.logDiffs(
                                columnPrefix = PREFIX_PARAMS,
                                prevVal = prev.second,
                                newVal = new.second,
                            )
                            if (prev.first != new.first) {
                                logBuffer.logChange(
                                    columnName = COL_CLIP_ENABLED,
                                    value = new.first,
                                    isInitial = false,
                                )
                            }
                        }
                }
            }
        }
    }

    private val currentClippingPath = Path()

    private val _clipData = MutableStateFlow(false to NotificationScrimClipParams())

    // [first] is enabled and [second] is the clipping params
    var clipData
        get() = _clipData.value
        set(value) {
            if (_clipData.value != value) {
                _clipData.value = value
                dirtyClipData = true
                invalidate()
            }
        }

    var qsVisible: Boolean = false
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    private var dirtyClipData = false

    private val clipEnabled
        get() = clipData.first

    private val clipParams
        get() = clipData.second

    private fun updateClippingPath() {
        currentClippingPath.rewind()
        val (clipEnabled, clipParams) = clipData
        if (clipEnabled) {
            val right = width + clipParams.rightInset
            val left = -clipParams.leftInset
            val top = clipParams.top
            val bottom = clipParams.bottom
            currentClippingPath.addRoundRect(
                left.toFloat(),
                top.toFloat(),
                right.toFloat(),
                bottom.toFloat(),
                clipParams.radius.toFloat(),
                clipParams.radius.toFloat(),
                Path.Direction.CW,
            )
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (dirtyClipData) {
            dirtyClipData = false
            updateClippingPath()
        }
        if (!currentClippingPath.isEmpty) {
            canvas.translate(0f, -translationY)
            canvas.clipOutPath(currentClippingPath)
            canvas.translate(0f, translationY)
        }
        if (qsVisible) {
            // If QS should not be visible, there's no need to draw this tree at all. We do this
            // in the view (instead of in compose) so it's completely synchronized with the clip.
            // As this FrameLayout doesn't have any content, and the ComposeView is the only child,
            // this is equivalent to blocking the draw in `drawChild`.
            super.dispatchDraw(canvas)
        }
    }

    override fun isTransformedTouchPointInView(
        x: Float,
        y: Float,
        child: View?,
        outLocalPoint: PointF?,
    ): Boolean {
        return if (clipEnabled && y + translationY > clipParams.top) {
            false
        } else if (isInBottomReservedArea(x, y)) { // no translation as it's relative to root
            false
        } else {
            super.isTransformedTouchPointInView(x, y, child, outLocalPoint)
        }
    }

    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    var downY = 0f
    var downX = 0f
    var preventingIntercept = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                preventingIntercept = false
                if (canScrollQs.forward()) {
                    // If we can scroll down, make sure we're not intercepted by the parent
                    preventingIntercept = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (!canScrollQs.backward()) {
                    // Don't pass on the touch to the view, because scrolling will unconditionally
                    // disallow interception even if we can't scroll.
                    // if a user can't scroll at all, we should never listen to the touch.
                    return false
                }
            }
            MotionEvent.ACTION_UP -> {
                if (preventingIntercept) {
                    emitMotionEventForFalsing()
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun dispatchConfigurationChanged(newConfig: Configuration) {
        if (lastConfig.updateFrom(newConfig) != 0) {
            super.dispatchConfigurationChanged(newConfig)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // If there's a touch on this view and we can scroll down, we don't want to be intercepted
        val action = ev.actionMasked

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                preventingIntercept = false
                // If we can scroll down, make sure none of our parents intercepts us.
                if (canScrollQs.forward()) {
                    preventingIntercept = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                downY = ev.y
                downX = ev.x
            }

            MotionEvent.ACTION_MOVE -> {
                val y = ev.y
                val x = ev.x
                val yDiff = y - downY
                val xDiff = x - downX
                val collapsing = yDiff < -touchSlop && !canScrollQs.forward()
                val vertical = Math.abs(xDiff) < Math.abs(yDiff)
                if (collapsing && vertical) {
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    private companion object {
        const val COL_CLIP_ENABLED = "enabled"
        const val PREFIX_PARAMS = "params"
    }
}

private interface CanScrollQs {
    fun forward(): Boolean

    fun backward(): Boolean
}

@Composable
private fun ContentScope.MediaObject(
    mediaHost: MediaHost,
    modifier: Modifier = Modifier,
    mediaViewModelFactory: MediaViewModel.Factory,
    mediaPresentationStyle: MediaPresentationStyle,
    onSwipeToDismiss: () -> Unit,
    behavior: MediaUiBehavior,
    visible: () -> Boolean,
    location: Media.Location,
    expansion: () -> Float,
) {
    if (MediaControlsInComposeFlag.isEnabled) {
        Element(
            key = Media.Elements.MediaCarousel,
            modifier =
                modifier.thenIf(mediaPresentationStyle == MediaPresentationStyle.Compressed) {
                    Modifier.height {
                        lerp(Media.COMPRESSED_HEIGHT, Media.DEFAULT_HEIGHT, expansion()).roundToPx()
                    }
                },
        ) {
            Media(
                viewModelFactory = mediaViewModelFactory,
                presentationStyle = mediaPresentationStyle,
                behavior = behavior,
                onDismissed = onSwipeToDismiss,
                modifier = Modifier,
                visible = visible,
                location = location,
                expansion = expansion,
            )
        }
    } else {
        Box {
            AndroidView(
                modifier = modifier,
                factory = {
                    mediaHost.hostView.apply {
                        (parent as? ViewGroup)?.removeView(this)
                        layoutParams =
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.WRAP_CONTENT,
                            )
                    }
                },
                onReset = {},
            )
        }
    }
}

@Composable
@VisibleForTesting
fun QuickQuickSettingsLayout(
    brightness: @Composable () -> Unit,
    tiles: @Composable () -> Unit,
    media: @Composable () -> Unit,
    mediaInRow: Boolean,
) {
    val brightnessSettings = rememberQsBrightnessSettings()
    val sliderAtTop = brightnessSettings.sliderAtTop
    val showSlider = brightnessSettings.showSlider

    Column(verticalArrangement = spacedBy(dimensionResource(R.dimen.qs_tile_margin_vertical))) {
        if (showSlider == 2 && sliderAtTop) {
            brightness()
        }

        if (mediaInRow) {
            Row(
                horizontalArrangement = spacedBy(QuickSettingsShade.Dimensions.HorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) { tiles() }
                Box(modifier = Modifier.weight(1f)) { media() }
            }
        } else {
            tiles()
            media()
        }

        if (showSlider == 2 && !sliderAtTop) {
            brightness()
        }
    }
}

/** [brightness] is nullable as it might not be there (e.g. on connected displays). */
@Composable
@VisibleForTesting
fun QuickSettingsLayout(
    brightness: @Composable () -> Unit,
    tiles: @Composable () -> Unit,
    media: @Composable () -> Unit,
    mediaInRow: Boolean,
    mediaAbove: Boolean = false,
) {
    val brightnessSettings = rememberQsBrightnessSettings()
    val sliderAtTop = brightnessSettings.sliderAtTop
    val showSlider = brightnessSettings.showSlider

    Column(
        verticalArrangement = spacedBy(dimensionResource(R.dimen.qs_tile_margin_vertical)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showSlider != 0 && sliderAtTop) {
            brightness()
        }

        if (mediaInRow) {
            Row(
                horizontalArrangement = spacedBy(QuickSettingsShade.Dimensions.HorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) { tiles() }
                Box(modifier = Modifier.weight(1f)) { media() }
            }
            if (showSlider != 0 && !sliderAtTop) {
                brightness()
            }
        } else {
            if (mediaAbove) {
                media()
            }
            tiles()
            if (showSlider != 0 && !sliderAtTop) {
                brightness()
            }
            if (!mediaAbove) {
                media()
            }
        }
    }
}

/** Padding under the content of the Quick Settings scroller. */
private val ColorOSBottomPadding = 8.dp

/** The header of the MyUI and Harmony panels, which both scenes of the QS layout draw. */
private val PanelStyleHeaderKey = ElementKey("QuickSettingsPanelStyleHeader")

private object ResIdTags {
    const val quickSettingsPanel = "quick_settings_panel"
    const val quickQsPanel = "quick_qs_panel"
    const val qsScroll = "expanded_qs_scroll_view"
    const val qsFooterActions = "qs_footer_actions"
}

/** The panel styles that keep AOSP's shade headers, having none of their own. */
private val AospHeaderStyles =
    setOf(QsPanelStyle.DEFAULT, QsPanelStyle.CLASSIC, QsPanelStyle.NOTHING, QsPanelStyle.REMIX)

@Composable private fun qsHorizontalMargin() = dimensionResource(id = R.dimen.qs_horizontal_margin)

@Composable
private fun interactionsConfig() =
    InteractionsConfig(
        hoverOverlayColor = MaterialTheme.colorScheme.onSurface,
        hoverOverlayAlpha = 0.11f,
        pressedOverlayColor = MaterialTheme.colorScheme.onSurface,
        pressedOverlayAlpha = 0.15f,
        // we are OK using this as our content is clipped and all corner radius are larger than this
        surfaceCornerRadius = 16.dp,
    )

/**
 * Forces the configuration and themes to be dark theme. This is needed in order to have
 * [colorResource] retrieve the dark mode colors.
 *
 * This should be removed when [notificationShadeBlur] is removed
 */
@Composable
private fun AlwaysDarkMode(content: @Composable () -> Unit) {
    if (notificationShadeBlur()) {
        content()
    } else {
        val currentConfig = LocalConfiguration.current
        val darkConfig =
            Configuration(currentConfig).apply {
                uiMode =
                    (uiMode and (Configuration.UI_MODE_NIGHT_MASK.inv())) or
                        Configuration.UI_MODE_NIGHT_YES
            }
        val newContext = LocalContext.current.createConfigurationContext(darkConfig)
        CompositionLocalProvider(
            LocalConfiguration provides darkConfig,
            LocalContext provides newContext,
        ) {
            content()
        }
    }
}

@Composable
private fun rememberQsBrightnessSettings(): QsBrightnessSettings {
    val context = LocalContext.current
    val cr = remember { context.contentResolver }

    fun readCurrent(): QsBrightnessSettings {
        val position = runCatching {
            LineageSettings.Secure.getIntForUser(
                cr, LineageSettings.Secure.QS_BRIGHTNESS_SLIDER_POSITION,
                0, UserHandle.USER_CURRENT
            )
        }.getOrElse { 0 }

        val showSliderValue = runCatching {
            LineageSettings.Secure.getIntForUser(
                cr, LineageSettings.Secure.QS_SHOW_BRIGHTNESS_SLIDER,
                1, UserHandle.USER_CURRENT
            )
        }.getOrElse { 1 }

        return QsBrightnessSettings(
            sliderAtTop = position == 0,
            showSlider = showSliderValue,
        )
    }

    var state by remember {
        mutableStateOf(readCurrent())
    }

    DisposableEffect(Unit) {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                context.mainExecutor.execute {
                    state = readCurrent()
                }
            }
        }

        cr.registerContentObserver(
            LineageSettings.Secure.getUriFor(LineageSettings.Secure.QS_BRIGHTNESS_SLIDER_POSITION),
            false, observer, UserHandle.USER_ALL
        )
        cr.registerContentObserver(
            LineageSettings.Secure.getUriFor(LineageSettings.Secure.QS_SHOW_BRIGHTNESS_SLIDER),
            false, observer, UserHandle.USER_ALL
        )

        onDispose {
            cr.unregisterContentObserver(observer)
        }
    }

    return when (val place = LocalQsTweaks.current.sliderPlace) {
        null -> state
        QsSliderPlace.OFF -> state.copy(showSlider = 0)
        else ->
            state.copy(
                sliderAtTop = place == QsSliderPlace.TOP,
                showSlider = state.showSlider.coerceAtLeast(1),
            )
    }
}

private data class QsBrightnessSettings(
    val sliderAtTop: Boolean,
    val showSlider: Int,
)
