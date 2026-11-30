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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.view.Display
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.view.flags.Flags as ViewFlags
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.PlatformTheme
import com.android.compose.theme.colorAttr
import com.android.keyguard.AlphaOptimizedLinearLayout
import com.android.systemui.Flags
import com.android.systemui.clock.ClockModernization
import com.android.systemui.clock.ui.composable.Clock
import com.android.systemui.clock.ui.viewmodel.AmPmStyle
import com.android.systemui.clock.ui.viewmodel.ClockViewModel
import com.android.systemui.common.ui.compose.gestures.detectTapGesturesStrict
import com.android.systemui.communal.ui.compose.extensions.detectLongPressGesture
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import com.android.systemui.headline.ui.compose.Headline
import com.android.systemui.headline.ui.compose.drawWithHeadlineScrim
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.initOnBackPressedDispatcherOwner
import com.android.systemui.lifecycle.WindowLifecycleState
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.lifecycle.viewModel
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.res.R
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.ui.view.WindowRootView
import com.android.systemui.shade.ui.composable.VariableDayDate
import com.android.systemui.statusbar.StatusBarAlwaysUseRegionSampling
import com.android.systemui.axdynamicbar.shared.ProvideIslandHaptics
import com.android.systemui.axdynamicbar.ui.AxDynamicBarChipViewModel
import com.android.systemui.axdynamicbar.ui.compose.AxDynamicBarChip
import com.android.systemui.axdynamicbar.ui.compose.AxDynamicBarIslandHost
import com.android.systemui.axdynamicbar.ui.compose.rememberIslandHole
import com.android.systemui.statusbar.chips.ui.compose.OngoingActivityChips
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.core.StatusBarEventForwardingModernization
import com.android.systemui.statusbar.core.StatusBarForDesktop
import com.android.systemui.statusbar.events.domain.interactor.SystemStatusEventAnimationInteractor
import com.android.systemui.statusbar.layout.ui.viewmodel.AppHandlesViewModel
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.ConnectedDisplaysStatusBarNotificationIconViewStore
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerStatusBarViewBinder
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder
import com.android.systemui.statusbar.notification.shared.StatusBarHeadline
import com.android.systemui.statusbar.phone.NotificationIconContainer
import com.android.systemui.statusbar.phone.PhoneStatusBarView
import com.android.systemui.statusbar.phone.StatusBarLocation
import com.android.systemui.statusbar.phone.StatusIconContainer
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.phone.ui.DarkIconManager
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryWithPercent
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarIconBlockListBinder
import com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarTouchExclusionRegionBinder
import com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarViewBinder
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.compose.QuickActionChipsContainer
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.quickactions.popups.ui.binder.DynamicIslandSideEdgeHost
import com.android.systemui.statusbar.quickactions.popups.ui.compose.DynamicIslandAnchor
import com.android.systemui.statusbar.quickactions.popups.ui.compose.DynamicIslandEdge
import com.android.systemui.statusbar.quickactions.popups.ui.compose.StatusBarDynamicIslandContainer
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandHoleRect
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandStartEdgePx
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandAvoidsAppHandles
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandCameraCenterOffsetYPx
import com.android.systemui.statusbar.quickactions.popups.ui.compose.resolveDynamicIslandAnchor
import com.android.systemui.statusbar.quickactions.popups.ui.compose.resolveDynamicIslandCutoutEdge
import com.android.systemui.statusbar.pipeline.shared.ui.view.SystemStatusIconsLayoutHelper
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel.HomeStatusBarViewModelFactory
import com.android.systemui.statusbar.policy.Clock
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.SystemStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIcons
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconsViewModel
import com.android.systemui.statusbar.ui.viewmodel.StatusBarRegionSamplingViewModel
import com.android.systemui.util.boundsOnScreen
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.awaitCancellation

/** Factory to simplify the dependency management for [StatusBarRoot] */
@PerDisplaySingleton
class StatusBarRootFactory
@Inject
constructor(
    private val notificationIconsBinder: NotificationIconContainerStatusBarViewBinder,
    private val iconViewStoreFactory: ConnectedDisplaysStatusBarNotificationIconViewStore.Factory,
    private val clockViewModelFactory: ClockViewModel.Factory,
    private val darkIconManagerFactory: DarkIconManager.Factory,
    private val tintedIconManagerFactory: TintedIconManager.Factory,
    private val headlineComposer: Headline,
    private val iconController: StatusBarIconController,
    @DisplayAware private val eventAnimationInteractor: SystemStatusEventAnimationInteractor,
    @DisplayAware private val darkIconDispatcher: DarkIconDispatcher,
    @DisplayAware private val homeStatusBarViewBinder: HomeStatusBarViewBinder,
    @DisplayAware private val homeStatusBarViewModelFactory: HomeStatusBarViewModelFactory,
    @DisplayAware private val headlineViewModelFactory: HeadlineViewModel.Factory,
    private val statusBarRegionSamplingViewModelFactory: StatusBarRegionSamplingViewModel.Factory,
    private val shadeWindowRootView: WindowRootView,
    private val axDynamicBarChipViewModel: AxDynamicBarChipViewModel,
) {
    fun create(root: ViewGroup, andThen: (ViewGroup) -> Unit): ComposeView {
        val composeView = ComposeView(root.context)
        composeView.apply {
            setContent {
                PlatformTheme {
                    StatusBarRoot(
                        parent = root,
                        shadeWindowRootView = shadeWindowRootView,
                        statusBarViewModelFactory = homeStatusBarViewModelFactory,
                        statusBarViewBinder = homeStatusBarViewBinder,
                        notificationIconsBinder = notificationIconsBinder,
                        iconViewStoreFactory = iconViewStoreFactory,
                        clockViewModelFactory = clockViewModelFactory,
                        darkIconManagerFactory = darkIconManagerFactory,
                        tintedIconManagerFactory = tintedIconManagerFactory,
                        headlineViewModelFactory = headlineViewModelFactory,
                        headlineComposer = headlineComposer,
                        iconController = iconController,
                        darkIconDispatcher = darkIconDispatcher,
                        eventAnimationInteractor = eventAnimationInteractor,
                        statusBarRegionSamplingViewModelFactory =
                            statusBarRegionSamplingViewModelFactory,
                        axDynamicBarChipViewModel = axDynamicBarChipViewModel,
                        onViewCreated = andThen,
                        modifier = Modifier.sysUiResTagContainer(),
                    )
                }
            }
        }

        return composeView
    }
}

/**
 * For now, this class exists only to replace the former CollapsedStatusBarFragment. We simply stand
 * up the PhoneStatusBarView here (allowing the component to be initialized from the [init] block).
 * This is the place, for now, where we can manually set up lingering dependencies that came from
 * the fragment until we can move them to recommended-arch style repos.
 *
 * @param onViewCreated called immediately after the view is inflated, and takes as a parameter the
 *   newly-inflated PhoneStatusBarView. This lambda is useful for tying together old initialization
 *   logic until it can be replaced.
 */
@Composable
fun StatusBarRoot(
    parent: ViewGroup,
    shadeWindowRootView: WindowRootView,
    statusBarViewModelFactory: HomeStatusBarViewModelFactory,
    statusBarViewBinder: HomeStatusBarViewBinder,
    notificationIconsBinder: NotificationIconContainerStatusBarViewBinder,
    iconViewStoreFactory: ConnectedDisplaysStatusBarNotificationIconViewStore.Factory,
    clockViewModelFactory: ClockViewModel.Factory,
    darkIconManagerFactory: DarkIconManager.Factory,
    tintedIconManagerFactory: TintedIconManager.Factory,
    headlineViewModelFactory: HeadlineViewModel.Factory,
    headlineComposer: Headline,
    iconController: StatusBarIconController,
    darkIconDispatcher: DarkIconDispatcher,
    eventAnimationInteractor: SystemStatusEventAnimationInteractor,
    statusBarRegionSamplingViewModelFactory: StatusBarRegionSamplingViewModel.Factory,
    axDynamicBarChipViewModel: AxDynamicBarChipViewModel,
    onViewCreated: (ViewGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayId = parent.context.displayId
    val statusBarViewModel =
        rememberViewModel("HomeStatusBar") { statusBarViewModelFactory.create() }
    val iconViewStore: NotificationIconContainerViewBinder.IconViewStore =
        rememberViewModel("HomeStatusBar.IconViewStore[$displayId]") {
            iconViewStoreFactory.create(displayId)
        }
    val appHandlesViewModel =
        rememberViewModel("AppHandleBounds") {
            statusBarViewModel.appHandlesViewModelFactory.create(displayId)
        }
    val headlineViewModel =
        if (StatusBarHeadline.isEnabled) {
            rememberViewModel("HeadlineViewModel") { headlineViewModelFactory.create() }
        } else {
            null
        }
    var touchableExclusionRegionDisposableHandle: DisposableHandle? = null

    val touchSlop = LocalViewConfiguration.current.touchSlop

    // Let the DesktopStatusBar compose all the UI if [useDesktopStatusBar] is true.
    if (StatusBarForDesktop.isEnabled && statusBarViewModel.useDesktopStatusBar) {
        DesktopStatusBar(
            viewModel = statusBarViewModel,
            clockViewModelFactory = clockViewModelFactory,
            statusBarIconController = iconController,
            iconManagerFactory = tintedIconManagerFactory,
            iconViewStore = iconViewStore,
            modifier =
                modifier.forwardDragAndSwipeToShadeRootView(shadeWindowRootView, touchSlop) {
                    position,
                    size,
                    isConsumed ->
                    // This call is needed to make sure the shade is preemptively moved to the
                    // display that the user is currently interacting with.
                    statusBarViewModel.onShadeExpansionIntent(position.x, size.width, isConsumed)
                },
        )
        return
    }

    Box {
        AndroidView(
            factory = { context ->
                val inflater = LayoutInflater.from(context)
                val phoneStatusBarView =
                    inflater.inflate(R.layout.status_bar, parent, false) as PhoneStatusBarView

                val islandBoundsState = mutableStateOf(Rect())

                addStartSideComposable(
                    phoneStatusBarView = phoneStatusBarView,
                    clockViewModelFactory = clockViewModelFactory,
                    statusBarViewModel = statusBarViewModel,
                    iconViewStore = iconViewStore,
                    appHandlesViewModel = appHandlesViewModel,
                    axDynamicBarChipViewModel = axDynamicBarChipViewModel,
                    context = context,
                    islandBoundsState = islandBoundsState,
                )
                addDynamicBarIsland(phoneStatusBarView, axDynamicBarChipViewModel, context)

                touchableExclusionRegionDisposableHandle =
                    HomeStatusBarTouchExclusionRegionBinder.bind(
                        phoneStatusBarView,
                        appHandlesViewModel,
                    )

                // For notifications, first inflate the [NotificationIconContainer]
                val notificationIconArea =
                    phoneStatusBarView.requireViewById<ViewGroup>(R.id.notification_icon_area)
                inflater.inflate(R.layout.notification_icon_area, notificationIconArea, true)
                // Then bind it using the icons binder
                val notificationIconContainer =
                    phoneStatusBarView.requireViewById<NotificationIconContainer>(
                        R.id.notificationIcons
                    )

                var statusIconContainerRef: StatusIconContainer? = null
                var overlapDotParentRef: ViewGroup? = null

                // If the flag is enabled, create and add a compose section to the end
                // of the system_icons container
                if (SystemStatusIconsInCompose.isEnabled) {
                    phoneStatusBarView.requireViewById<View>(R.id.system_icons).visibility =
                        View.GONE
                    addEndSideComposable(phoneStatusBarView, statusBarViewModel)
                } else {
                    val statusIconContainer =
                        phoneStatusBarView.requireViewById<StatusIconContainer>(R.id.statusIcons)
                    statusIconContainerRef = statusIconContainer
                    val dotParent =
                        phoneStatusBarView.requireViewById<ViewGroup>(R.id.status_bar_end_side_content)
                    overlapDotParentRef = dotParent

                    val statusIconsGlobalLayoutListener =
                        ViewTreeObserver.OnGlobalLayoutListener {
                            applyOverlapState(statusIconContainer, dotParent, lastIslandBounds)
                        }
                    statusIconContainer.viewTreeObserver.addOnGlobalLayoutListener(
                        statusIconsGlobalLayoutListener
                    )
                    statusIconContainer.addOnAttachStateChangeListener(
                        object : View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(v: View) {}

                            override fun onViewDetachedFromWindow(v: View) {
                                statusIconContainer.viewTreeObserver.removeOnGlobalLayoutListener(
                                    statusIconsGlobalLayoutListener
                                )
                                pendingOverlapCheck?.let { statusIconContainer.removeCallbacks(it) }
                                pendingOverlapCheck = null
                                clearOverlapState(statusIconContainer, dotParent)
                            }
                        }
                    )

                    val darkIconManager =
                        darkIconManagerFactory.create(
                            statusIconContainer,
                            StatusBarLocation.HOME,
                            darkIconDispatcher,
                        )

                    HomeStatusBarIconBlockListBinder.bind(
                        statusIconContainer,
                        darkIconManager,
                        statusBarViewModel.iconBlockList,
                        iconController,
                    )

                    if (NewStatusBarIcons.isEnabled) {
                        addBatteryComposable(phoneStatusBarView, statusBarViewModel)
                        // Also adjust the paddings :)
                        SystemStatusIconsLayoutHelper.configurePaddingForNewStatusBarIcons(
                            phoneStatusBarView.requireViewById(R.id.statusIcons)
                        )
                    }
                }

                notificationIconsBinder.bindWhileAttached(
                    notificationIconContainer,
                    context.displayId,
                )

                if (StatusBarAlwaysUseRegionSampling.isAnyRegionSamplingEnabled) {
                    bindRegionSamplingViewModel(
                        context.displayId,
                        phoneStatusBarView,
                        statusBarRegionSamplingViewModelFactory,
                    )
                }

                // Add a composable container for `QuickActionChip`s (Music Ticker, etc.)
                val centeredArea =
                    phoneStatusBarView
                        .requireViewById<AlphaOptimizedLinearLayout>(R.id.centered_area)
                        .apply {
                            clipChildren = false
                            clipToPadding = false
                        }

                var islandExpanded = false
                var lastIslandBoundsReported = Rect()
                var islandExpandedHandler: (Boolean) -> Unit = {}

                fun publishIslandBounds() {
                    val effective = if (islandExpanded) Rect() else lastIslandBoundsReported
                    islandBoundsState.value = effective
                    collapseOverlappingStatusIcons(
                        statusIconContainerRef,
                        overlapDotParentRef,
                        effective,
                    )
                }

                // Edge holding the camera. Anything but TOP means the island is docked to a side
                // camera by [sideEdgeHost] and this status bar copy stays out of composition.
                val islandEdgeState = mutableStateOf(DynamicIslandEdge.TOP)

                val composeView =
                    ComposeView(context).apply {
                        clipChildren = false
                        clipToPadding = false
                        layoutParams =
                            LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                            ).apply { gravity = Gravity.CENTER }

                        visibility = View.GONE

                        setViewCompositionStrategy(
                            if (SceneContainerFlag.isEnabled) {
                                ViewCompositionStrategy.Default
                            } else {
                                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
                            }
                        )

                        setContent {
                            if (islandEdgeState.value == DynamicIslandEdge.TOP) {
                                val island =
                                    @Composable {
                                        StatusBarDynamicIslandContainer(
                                            chips = statusBarViewModel.popupChips.filterIsInstance<QuickActionChipModel.PopupChip>(),
                                            onMediaControlPopupVisibilityChanged = {},
                                            onIslandActiveChanged = { active ->
                                                this@apply.visibility =
                                                    if (active) View.VISIBLE else View.GONE
                                            },
                                            onIslandExpandedChanged = { expanded ->
                                                islandExpanded = expanded
                                                publishIslandBounds()
                                                islandExpandedHandler(expanded)
                                            },
                                            onIslandBoundsChanged = { bounds ->
                                                lastIslandBoundsReported = bounds
                                                publishIslandBounds()
                                            },
                                            appHandleBounds = appHandlesViewModel.appHandleBounds,
                                        )
                                    }
                                // A tablet island may step beside an app handle. Span the status
                                // bar so it stays inside this view and keeps receiving taps; empty
                                // space passes touches through to the status bar below.
                                val spanStatusBar = dynamicIslandAvoidsAppHandles()
                                SideEffect {
                                    val width =
                                        if (spanStatusBar) {
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        } else {
                                            ViewGroup.LayoutParams.WRAP_CONTENT
                                        }
                                    val params = this@apply.layoutParams
                                    if (params != null && params.width != width) {
                                        params.width = width
                                        this@apply.layoutParams = params
                                    }
                                }
                                if (spanStatusBar) {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        island()
                                    }
                                } else {
                                    island()
                                }
                            } else {
                                SideEffect {
                                    this@apply.visibility = View.GONE
                                    lastIslandBoundsReported = Rect()
                                    publishIslandBounds()
                                }
                            }
                        }
                    }
                centeredArea.addView(composeView)

                // Same island, in its own window, for a camera on the left or right edge.
                val sideEdgeHost =
                    DynamicIslandSideEdgeHost(context) { edge, onBoundsChanged, onActiveChanged ->
                        StatusBarDynamicIslandContainer(
                            chips = statusBarViewModel.popupChips.filterIsInstance<QuickActionChipModel.PopupChip>(),
                            onMediaControlPopupVisibilityChanged = {},
                            onIslandActiveChanged = onActiveChanged,
                            onIslandBoundsChanged = onBoundsChanged,
                            sideEdge = edge,
                        )
                    }

                val startSideHost =
                    phoneStatusBarView.requireViewById<LinearLayout>(
                        R.id.status_bar_start_side_except_heads_up
                    )
                val islandDensity = context.resources.displayMetrics.density

                var islandCorrections = 0
                var islandOffsetXPx = 0f
                // Vertical shift that puts the island on the camera when the camera is not at the
                // vertical centre of the status bar; the user's offset is applied on top of it.
                var islandAutoOffsetYPx = 0f
                val islandResolver = context.contentResolver

                fun applyIslandOffset() {
                    islandOffsetXPx =
                        with(DynamicIslandFeatureSettings) {
                            islandResolver.readDynamicIslandOffsetPx(OFFSET_X_DP10, islandDensity)
                        }
                    composeView.translationX = islandOffsetXPx
                    composeView.translationY =
                        islandAutoOffsetYPx +
                            with(DynamicIslandFeatureSettings) {
                                islandResolver.readDynamicIslandOffsetPx(
                                    OFFSET_Y_DP10,
                                    islandDensity,
                                )
                            }
                }

                var islandReleaseFraction = 0f
                var islandReleaseAnimator: ValueAnimator? = null

                fun applyIslandRelease() {
                    val lp = composeView.layoutParams as? LinearLayout.LayoutParams ?: return
                    val reserved =
                        if (composeView.parent === startSideHost) {
                            (lp.leftMargin + composeView.width).coerceAtLeast(0)
                        } else {
                            0
                        }
                    val newRightMargin = -(islandReleaseFraction * reserved).roundToInt()
                    if (lp.rightMargin != newRightMargin) {
                        lp.rightMargin = newRightMargin
                        composeView.layoutParams = lp
                    }
                }

                fun animateIslandRelease(expanded: Boolean) {
                    islandReleaseAnimator?.cancel()
                    islandReleaseAnimator =
                        ValueAnimator.ofFloat(islandReleaseFraction, if (expanded) 1f else 0f)
                            .apply {
                                duration = 350L
                                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                                addUpdateListener {
                                    islandReleaseFraction = it.animatedValue as Float
                                    applyIslandRelease()
                                }
                                start()
                            }
                }
                islandExpandedHandler = { expanded -> animateIslandRelease(expanded) }

                fun placeIsland() {
                    val windowWidth = phoneStatusBarView.rootView.width
                    if (windowWidth <= 0) return
                    // Camera on the left/right edge (landscape): dock the island to it in its own
                    // window instead of centering it in the status bar, away from the camera.
                    // With the landscape-top switch on, leave it in the status bar instead.
                    val keepOnTop =
                        with(DynamicIslandFeatureSettings) {
                            islandResolver.readDynamicIslandFeatureEnabled(
                                LANDSCAPE_TOP,
                                defaultValue = true,
                            )
                        }
                    val sideEdge =
                        resolveDynamicIslandCutoutEdge(phoneStatusBarView)?.takeIf {
                            !keepOnTop &&
                                it.edge != DynamicIslandEdge.TOP &&
                                phoneStatusBarView.display?.displayId == Display.DEFAULT_DISPLAY
                        }
                    islandEdgeState.value = sideEdge?.edge ?: DynamicIslandEdge.TOP
                    if (sideEdge != null) {
                        if (phoneStatusBarView.isAttachedToWindow && phoneStatusBarView.isShown) {
                            val sideOffsetX =
                                with(DynamicIslandFeatureSettings) {
                                    islandResolver.readDynamicIslandOffsetPx(
                                        OFFSET_X_DP10,
                                        islandDensity,
                                    )
                                }
                            val sideOffsetY =
                                with(DynamicIslandFeatureSettings) {
                                    islandResolver.readDynamicIslandOffsetPx(
                                        OFFSET_Y_DP10,
                                        islandDensity,
                                    )
                                }
                            sideEdgeHost.show(
                                sideEdge,
                                sideEdge.rotateOffset(
                                    sideOffsetX.roundToInt(),
                                    sideOffsetY.roundToInt(),
                                ),
                            )
                        } else {
                            sideEdgeHost.hide()
                        }
                        return
                    }
                    sideEdgeHost.hide()
                    val displayCutout =
                        phoneStatusBarView.rootWindowInsets?.displayCutout
                            ?: phoneStatusBarView.display?.cutout
                    val cutout = displayCutout?.dynamicIslandHoleRect()
                    val anchor =
                        resolveDynamicIslandAnchor(
                            cutout?.exactCenterX(),
                            windowWidth,
                            phoneStatusBarView.layoutDirection == View.LAYOUT_DIRECTION_RTL,
                        )
                    val startAnchored = cutout != null && anchor == DynamicIslandAnchor.START
                    val host: ViewGroup = if (startAnchored) startSideHost else centeredArea
                    if (composeView.parent !== host) {
                        (composeView.parent as? ViewGroup)?.removeView(composeView)
                        host.addView(
                            composeView,
                            0,
                            LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                )
                                .apply {
                                    gravity =
                                        if (startAnchored) Gravity.CENTER_VERTICAL
                                        else Gravity.CENTER
                                },
                        )
                        allowChildrenOutsideBounds(
                            if (startAnchored) startSideHost else centeredArea,
                            phoneStatusBarView,
                        )
                    }
                    islandAutoOffsetYPx =
                        dynamicIslandCameraCenterOffsetYPx(
                            host,
                            phoneStatusBarView,
                            cutout,
                            islandDensity,
                        )
                    if (startAnchored && cutout != null) {
                        val baseLeft = dynamicIslandStartEdgePx(cutout, islandDensity)
                        // View location includes translationX, so compare against base + offset.
                        val desiredLeft = baseLeft + islandOffsetXPx.roundToInt()
                        val lp = composeView.layoutParams as LinearLayout.LayoutParams
                        val newMargin: Int
                        if (
                            composeView.visibility == View.VISIBLE &&
                                composeView.isLaidOut &&
                                composeView.width > 0
                        ) {
                            val islandLocation = IntArray(2)
                            composeView.getLocationInWindow(islandLocation)
                            val delta = desiredLeft - islandLocation[0]
                            newMargin =
                                if (kotlin.math.abs(delta) <= 1 || islandCorrections >= 4) {
                                    if (kotlin.math.abs(delta) <= 1) islandCorrections = 0
                                    lp.leftMargin
                                } else {
                                    islandCorrections++
                                    (lp.leftMargin + delta).coerceIn(-windowWidth, windowWidth)
                                }
                            android.util.Log.d(
                                "DynamicIslandDebug",
                                "island left=${islandLocation[0]} desired=$desiredLeft " +
                                    "hole=$cutout rect=${displayCutout?.boundingRectTop} margin=${lp.leftMargin}->$newMargin " +
                                    "corrections=$islandCorrections",
                            )
                        } else {
                            val hostLocation = IntArray(2)
                            startSideHost.getLocationInWindow(hostLocation)
                            newMargin = baseLeft - hostLocation[0] - startSideHost.paddingLeft
                            islandCorrections = 0
                        }
                        if (lp.leftMargin != newMargin) {
                            lp.leftMargin = newMargin
                            composeView.layoutParams = lp
                        }
                    }
                    applyIslandOffset()
                    applyIslandRelease()
                }

                var placePending = false
                val schedulePlaceIsland = {
                    if (!placePending) {
                        placePending = true
                        phoneStatusBarView.post {
                            placePending = false
                            placeIsland()
                        }
                    }
                }
                phoneStatusBarView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    schedulePlaceIsland()
                }
                schedulePlaceIsland()

                val islandOffsetObserver =
                    object : android.database.ContentObserver(composeView.handler) {
                        override fun onChange(selfChange: Boolean) {
                            schedulePlaceIsland()
                        }
                    }
                phoneStatusBarView.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            listOf(
                                    DynamicIslandFeatureSettings.OFFSET_X_DP10,
                                    DynamicIslandFeatureSettings.OFFSET_Y_DP10,
                                    DynamicIslandFeatureSettings.LANDSCAPE_TOP,
                                )
                                .forEach {
                                    islandResolver.registerContentObserver(
                                        android.provider.Settings.System.getUriFor(it),
                                        false,
                                        islandOffsetObserver,
                                        android.os.UserHandle.USER_ALL,
                                    )
                                }
                            schedulePlaceIsland()
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            islandResolver.unregisterContentObserver(islandOffsetObserver)
                            sideEdgeHost.hide()
                        }
                    }
                )

                val islandVisibilityResetListener =
                    ViewTreeObserver.OnGlobalLayoutListener {
                        if (!composeView.isShown) {
                            islandBoundsState.value = Rect()
                            collapseOverlappingStatusIcons(
                                statusIconContainerRef,
                                overlapDotParentRef,
                                Rect(),
                            )
                        }
                    }
                centeredArea.viewTreeObserver.addOnGlobalLayoutListener(
                    islandVisibilityResetListener
                )
                centeredArea.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {}

                        override fun onViewDetachedFromWindow(v: View) {
                            centeredArea.viewTreeObserver.removeOnGlobalLayoutListener(
                                islandVisibilityResetListener
                            )
                        }
                    }
                )

                // This binder handles everything else
                statusBarViewBinder.bind(
                    context.displayId,
                    phoneStatusBarView,
                    statusBarViewModel,
                    eventAnimationInteractor::animateStatusBarContentForChipEnter,
                    eventAnimationInteractor::animateStatusBarContentForChipExit,
                    listener = null,
                )
                onViewCreated(phoneStatusBarView)
                phoneStatusBarView
            },
            modifier =
                modifier
                    .thenIf(StatusBarEventForwardingModernization.isEnabled) {
                        Modifier.pointerInput(Unit) {
                                if (ViewFlags.scrollToTop()) {
                                    detectTapGesturesStrict(
                                        onTap = { statusBarViewModel.onStatusBarTap(it.x) },
                                        onLongPress = {
                                            statusBarViewModel.onStatusBarLongPressed()
                                        },
                                    )
                                } else {
                                    detectLongPressGesture {
                                        statusBarViewModel.onStatusBarLongPressed()
                                    }
                                }
                            }
                            .forwardDragAndSwipeToShadeRootView(shadeWindowRootView, touchSlop) {
                                position,
                                size,
                                isConsumed ->
                                // This call is needed to make sure the shade is preemptively moved
                                // to
                                // the display that the user is currently interacting with.
                                statusBarViewModel.onShadeExpansionIntent(
                                    position.x,
                                    size.width,
                                    isConsumed,
                                )
                            }
                    }
                    .thenIf(headlineViewModel != null) {
                        Modifier.drawWithHeadlineScrim(headlineViewModel!!)
                    },
            onRelease = { touchableExclusionRegionDisposableHandle?.dispose() },
        )

        if (StatusBarHeadline.isEnabled && headlineViewModel != null) {
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            parent.initOnBackPressedDispatcherOwner(lifecycle, force = true)
            headlineComposer.Content(headlineViewModel, modifier = Modifier.align(Alignment.Center))
        }
    }
}

/** Adds the Dynamic Bar island drawn over a centred camera cutout. */
private fun addDynamicBarIsland(
    phoneStatusBarView: PhoneStatusBarView,
    viewModel: AxDynamicBarChipViewModel,
    context: Context,
) {
    val composeView =
        ComposeView(context).apply {
            layoutParams =
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            clipChildren = false
            clipToPadding = false
            setContent {
                val enabled by viewModel.isEnabled.collectAsState()
                if (enabled) {
                    val islandWidth by viewModel.islandReservedWidthPx.collectAsState()
                    DisposableEffect(islandWidth) {
                        phoneStatusBarView.setIslandWidth(islandWidth)
                        onDispose { phoneStatusBarView.setIslandWidth(0) }
                    }
                    DisposableEffect(Unit) {
                        phoneStatusBarView.setIslandHitTest(viewModel::isIslandSwipeTarget)
                        onDispose { phoneStatusBarView.setIslandHitTest(null) }
                    }
                    PlatformTheme {
                        ProvideIslandHaptics(viewModel.hapticsEnabled) {
                            AxDynamicBarIslandHost(viewModel)
                        }
                    }
                }
            }
        }
    phoneStatusBarView.addView(composeView)
}

/** Adds the composable chips shown on the start side of the status bar. */
private fun addStartSideComposable(
    phoneStatusBarView: PhoneStatusBarView,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarViewModel: HomeStatusBarViewModel,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    appHandlesViewModel: AppHandlesViewModel,
    axDynamicBarChipViewModel: AxDynamicBarChipViewModel,
    context: Context,
    islandBoundsState: MutableState<Rect>,
) {
    val startSideExceptHeadsUp =
        phoneStatusBarView.requireViewById<LinearLayout>(R.id.status_bar_start_side_except_heads_up)
    val startSideContainerView =
        phoneStatusBarView.requireViewById<View>(R.id.status_bar_start_side_container)
    val clockView = phoneStatusBarView.requireViewById<Clock>(R.id.clock)

    val composeView =
        ComposeView(context).apply {
            val showDate = Flags.statusBarDate() && statusBarViewModel.useDesktopStatusBar

            layoutParams =
                LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                    )
                    .apply {
                        gravity = android.view.Gravity.CENTER_VERTICAL
                    }

            setContent {
                val statusBarBoundsViewModel =
                    rememberViewModel("HomeStatusBar.Bounds") {
                        statusBarViewModel.statusBarBoundsViewModelFactory.create(
                            startSideContainerView = startSideContainerView,
                            clockView = clockView,
                        )
                    }

                var clockViewModel: ClockViewModel? = null
                if (showDate || ClockModernization.isEnabled) {
                    clockViewModel =
                        rememberViewModel("HomeStatusBar.Clock") {
                            clockViewModelFactory.create(AmPmStyle.Gone)
                        }
                }

                if (ClockModernization.isEnabled) {
                    clockView.visibility = View.GONE
                    WithAdaptiveTint(
                        isDarkProvider = { bounds ->
                            statusBarViewModel.areaDark.isDarkTheme(bounds)
                        }
                    ) { tint ->
                        Clock(
                            clockViewModel = checkNotNull(clockViewModel),
                            textColor = tint,
                            modifier =
                                Modifier.padding(end = 2.dp)
                                    .wrapContentSize()
                                    .onGloballyPositioned { coordinates ->
                                        val boundsInWindow = coordinates.boundsInWindow()
                                        val bounds =
                                            Rect(
                                                boundsInWindow.left.toInt(),
                                                boundsInWindow.top.toInt(),
                                                boundsInWindow.right.toInt(),
                                                boundsInWindow.bottom.toInt(),
                                            )
                                        statusBarBoundsViewModel.updateComposeClockBounds(bounds)
                                    },
                        )
                    }
                }

                if (showDate) {
                    VariableDayDate(
                        longerDateText = checkNotNull(clockViewModel).longerDateText,
                        shorterDateText = clockViewModel.shorterDateText,
                        textColor = colorAttr(R.attr.wallpaperTextColor),
                        modifier =
                            Modifier.padding(horizontal = 4.dp)
                                .wrapContentSize()
                                .onGloballyPositioned { coordinates ->
                                    val boundsInWindow = coordinates.boundsInWindow()
                                    val bounds =
                                        Rect(
                                            boundsInWindow.left.toInt(),
                                            boundsInWindow.top.toInt(),
                                            boundsInWindow.right.toInt(),
                                            boundsInWindow.bottom.toInt(),
                                        )
                                    statusBarBoundsViewModel.updateDateBounds(bounds)
                                },
                    )
                }

                val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val density = context.resources.displayMetrics.density

                val chipsMaxWidth: Dp =
                    remember(
                        appHandlesViewModel.appHandleBounds,
                        statusBarBoundsViewModel.startSideContainerBounds,
                        statusBarBoundsViewModel.dateBounds,
                        statusBarBoundsViewModel.clockBounds,
                        isRtl,
                        density,
                    ) {
                        chipsMaxWidth(
                            appHandles = appHandlesViewModel.appHandleBounds,
                            startSideContainerBounds =
                                statusBarBoundsViewModel.startSideContainerBounds,
                            dateBounds = statusBarBoundsViewModel.dateBounds,
                            clockBounds = statusBarBoundsViewModel.clockBounds,
                            isRtl = isRtl,
                            density = density,
                        )
                    }

                val axEnabled by axDynamicBarChipViewModel.interactor.settings.isEnabled.collectAsState()
                if (axEnabled && rememberIslandHole(axDynamicBarChipViewModel) == null) {
                    AxDynamicBarChip(
                        viewModel = axDynamicBarChipViewModel,
                        modifier = Modifier.widthIn(max = chipsMaxWidth),
                    )
                }
                val chipsVisibilityModel = statusBarViewModel.ongoingActivityChips
                val shouldHideLegacyScreenRecordChip =
                    statusBarViewModel.popupChips.any { it.chipId == QuickActionChipId.ScreenRecord }
                if (chipsVisibilityModel.areChipsAllowed && !shouldHideLegacyScreenRecordChip) {
                    var chipRect by remember { mutableStateOf<Rect?>(null) }
                    val overlapsIsland by remember {
                        derivedStateOf {
                            val chip = chipRect
                            val island = islandBoundsState.value
                            chip != null && !island.isEmpty && Rect.intersects(chip, island)
                        }
                    }
                    val hideProgress by
                        animateFloatAsState(
                            targetValue = if (overlapsIsland) 1f else 0f,
                            animationSpec = tween(durationMillis = 240),
                            label = "chip_overlap_hide",
                        )
                    OngoingActivityChips(
                        chips = chipsVisibilityModel.chips,
                        iconViewStore = iconViewStore,
                        onChipBoundsChanged = statusBarViewModel::onChipBoundsChanged,
                        modifier =
                            Modifier.sysUiResTagContainer()
                                .widthIn(max = chipsMaxWidth)
                                .graphicsLayer {
                                    alpha = 1f - hideProgress
                                    if (hideProgress > 0.01f) {
                                        val radius = 6.dp.toPx() * hideProgress
                                        renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                                    }
                                }
                                .onGloballyPositioned { coordinates ->
                                    val b = coordinates.boundsInWindow()
                                    chipRect =
                                        Rect(
                                            b.left.toInt(),
                                            b.top.toInt(),
                                            b.right.toInt(),
                                            b.bottom.toInt(),
                                        )
                                },
                    )
                }
            }
        }

    if (!Flags.statusBarChipVisibilityJankFix()) {
        // Add the composable container for ongoingActivityChips before the
        // notification_icon_area to maintain the same ordering for ongoing activity
        // chips in the status bar layout.
        val notificationIconAreaIndex =
            startSideExceptHeadsUp.indexOfChild(
                startSideExceptHeadsUp.findViewById(R.id.start_side_notif_and_chip_container)
            )
        startSideExceptHeadsUp.addView(composeView, notificationIconAreaIndex)
    } else {
        // notif_and_chip_container is a FrameLayout so the chips and notif icon container views
        // don't interfere with each other's layout bounds. They are mutually exclusive per the
        // view model
        val startSideNotifAndChipsView =
            phoneStatusBarView.requireViewById<FrameLayout>(
                R.id.start_side_notif_and_chip_container
            )
        startSideNotifAndChipsView.addView(composeView, 0)
    }
}

@VisibleForTesting
fun chipsMaxWidth(
    appHandles: List<Rect>,
    startSideContainerBounds: Rect,
    dateBounds: Rect,
    clockBounds: Rect,
    isRtl: Boolean,
    density: Float,
): Dp {
    val relevantAppHandles =
        appHandles
            .filterNot { it.isEmpty }
            // Only care about app handles in the same possible region as the chips
            .filter { Rect.intersects(it, startSideContainerBounds) }

    // The chips should be next to the date if it is showing, otherwise they should be next to the
    // clock.
    val clockOrDateBounds = if (dateBounds.isEmpty) clockBounds else dateBounds

    val widthInPx =
        if (isRtl) {
                val chipsLeftBasedOnAppHandles =
                    relevantAppHandles.maxOfOrNull { it.right } ?: Int.MIN_VALUE
                val chipsLeftBasedOnContainer = startSideContainerBounds.left
                val chipsLeft = maxOf(chipsLeftBasedOnAppHandles, chipsLeftBasedOnContainer)
                /* width= */ clockOrDateBounds.left - chipsLeft
            } else { // LTR
                val chipsRightBasedOnAppHandles =
                    relevantAppHandles.minOfOrNull { it.left } ?: Int.MAX_VALUE
                val chipsRightBasedOnContainer = startSideContainerBounds.right
                val chipsRight = minOf(chipsRightBasedOnAppHandles, chipsRightBasedOnContainer)
                /* width= */ chipsRight - clockOrDateBounds.right
            }
            .coerceAtLeast(0)

    return (widthInPx / density).dp
}

/** Create a new [UnifiedBattery] and add it to the end of the system_icons container */
private fun addBatteryComposable(
    phoneStatusBarView: PhoneStatusBarView,
    statusBarViewModel: HomeStatusBarViewModel,
) {
    val batteryComposeView =
        ComposeView(phoneStatusBarView.context).apply {
            setContent {
                val viewModel =
                    rememberViewModel(traceName = "UnifiedBattery") {
                        statusBarViewModel.unifiedBatteryViewModel.create()
                    }
                BatteryWithPercent(
                    modifier = Modifier.sysUiResTagContainer().wrapContentSize(),
                    viewModel = viewModel,
                    isDarkProvider = { statusBarViewModel.areaDark },
                    showPercent = viewModel.isBatteryPercentSettingEnabled,
                )
            }
            setId(R.id.battery_composable_view)
        }
    phoneStatusBarView.findViewById<ViewGroup>(R.id.system_icons).apply {
        addView(batteryComposeView, getChildCount() - 1)
    }
}

/**
 * Create a composable that will replace the status_bar_end_side_content. This is added to the end
 * of the status_bar_end_side_container
 */
private fun addEndSideComposable(
    phoneStatusBarView: PhoneStatusBarView,
    statusBarViewModel: HomeStatusBarViewModel,
) {
    val endSideContainerView =
        phoneStatusBarView.requireViewById<View>(R.id.status_bar_end_side_container)
    val systemStatusIconsComposeView =
        ComposeView(phoneStatusBarView.context).apply {
            setContent {
                val endSideWidth by rememberViewWidthAsState(endSideContainerView)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier =
                        Modifier.widthIn(max = with(LocalDensity.current) { endSideWidth.toDp() })
                            .sysUiResTagContainer(),
                ) {
                    SystemStatusIconsContainer(
                        viewModelFactory = statusBarViewModel.systemStatusIconsViewModelFactory,
                        isDark = statusBarViewModel.areaDark,
                        modifier = Modifier.weight(1f, fill = false).sysuiResTag("system_icons"),
                        systemStatusIconBlockListInteractor =
                            statusBarViewModel.systemStatusIconBlockListInteractor,
                    )

                    val viewModel =
                        rememberViewModel(traceName = "UnifiedBattery") {
                            statusBarViewModel.unifiedBatteryViewModel.create()
                        }
                    BatteryWithPercent(
                        viewModel = viewModel,
                        isDarkProvider = { statusBarViewModel.areaDark },
                        modifier = Modifier.wrapContentSize(),
                        showPercent = viewModel.isBatteryPercentSettingEnabled,
                    )
                }
            }
        }

    phoneStatusBarView.findViewById<ViewGroup>(R.id.status_bar_end_side_content).apply {
        addView(systemStatusIconsComposeView)
    }
}

@Composable
private fun SystemStatusIconsContainer(
    viewModelFactory: SystemStatusIconsViewModel.Factory,
    isDark: IsAreaDark,
    modifier: Modifier = Modifier,
    systemStatusIconBlockListInteractor: SystemStatusIconBlocklistInteractor,
) {
    var bounds by remember { mutableStateOf(Rect()) }
    val tint = if (isDark.isDarkTheme(bounds)) Color.White else Color.Black
    SystemStatusIcons(
        viewModelFactory = viewModelFactory,
        tint = tint,
        modifier =
            modifier.onLayoutRectChanged { relativeLayoutBounds ->
                bounds =
                    with(relativeLayoutBounds.boundsInScreen) { Rect(left, top, right, bottom) }
            },
        systemStatusIconBlocklistInteractor = systemStatusIconBlockListInteractor,
    )
}

private fun bindRegionSamplingViewModel(
    displayId: Int,
    phoneStatusBarView: PhoneStatusBarView,
    statusBarRegionSamplingViewModelFactory: StatusBarRegionSamplingViewModel.Factory,
) {
    phoneStatusBarView.repeatWhenAttached {
        phoneStatusBarView.viewModel(
            traceName = "StatusBarRegionSamplingViewModel",
            minWindowLifecycleState = WindowLifecycleState.ATTACHED,
            factory = {
                statusBarRegionSamplingViewModelFactory.create(
                    displayId = displayId,
                    attachStateView = phoneStatusBarView,
                    startSideContainerView =
                        phoneStatusBarView.requireViewById(R.id.status_bar_start_side_container),
                    startSideIconView = phoneStatusBarView.requireViewById(R.id.clock),
                    endSideContainerView =
                        phoneStatusBarView.requireViewById(R.id.status_bar_end_side_container),
                    endSideIconView = phoneStatusBarView.requireViewById(R.id.system_icons),
                )
            },
        ) {
            awaitCancellation()
        }
    }
}

/**
 * Tracks the width of a given [view] in pixels and returns it as a [MutableIntState]. The state is
 * updated whenever the view's layout changes.
 */
@Composable
private fun rememberViewWidthAsState(view: View): MutableIntState {
    val viewWidth = remember(view) { mutableIntStateOf(view.boundsOnScreen.width()) }

    DisposableEffect(view) {
        val layoutListener =
            View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                viewWidth.intValue = view.boundsOnScreen.width()
            }
        view.addOnLayoutChangeListener(layoutListener)

        onDispose { view.removeOnLayoutChangeListener(layoutListener) }
    }
    return viewWidth
}

/**
 * A pointer input modifier that intercepts events and forwards them to a provided view if there is
 * a drag or swipe.
 *
 * It works by:
 * 1. Observing pointer events in the 'Initial' pass, before they reach child composables.
 * 2. Caching events (ACTION_DOWN, ACTION_MOVE) until the vertical drag distance exceeds the system
 *    touch slop.
 * 3. Once the slop is exceeded, it begins "intercepting". It dispatches the entire cached gesture
 *    (starting from ACTION_DOWN) to the provided [view].
 * 4. For the remainder of the gesture, it continues dispatching events directly to the [view] and
 *    consumes them, preventing any child composables from receiving them.
 */
@VisibleForTesting
fun Modifier.forwardDragAndSwipeToShadeRootView(
    view: View,
    touchSlop: Float,
    onDown: (downPosition: Offset, size: IntSize, isConsumed: Boolean) -> Unit,
): Modifier =
    pointerInput(view) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val isConsumed = down.isConsumed

            val cachedEvents = mutableListOf<MotionEvent>()
            var isIntercepting = false

            // Always cache the down event.
            currentEvent.motionEvent?.let { cachedEvents.add(MotionEvent.obtain(it)) }

            onDown(down.position, size, isConsumed)
            try {
                // Loop to process events for the current gesture.
                do {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    val mainChange = event.changes.first()

                    if (isIntercepting) {
                        // If we are already intercepting, dispatch and consume.
                        dispatchAndConsume(event, view)
                    } else {
                        // If not intercepting, check if we should start.
                        val dy = mainChange.position.y - down.position.y
                        if (abs(dy) > touchSlop) {
                            isIntercepting = true

                            // Slop exceeded. Dispatch the cached events...
                            cachedEvents.forEach { view.dispatchTouchEvent(it) }
                            // ...and the current event, then consume it.
                            dispatchAndConsume(event, view)
                        } else {
                            // Slop not exceeded, just cache the event.
                            event.motionEvent?.let { cachedEvents.add(MotionEvent.obtain(it)) }
                        }
                    }

                    // Continue tracking until ALL pointers involved in the gesture are lifted.
                    // This ensures downstream nodes receive their terminal events during
                    // multi-touch gestures.
                } while (event.changes.any { it.pressed })
            } finally {
                // Ensure all cached events are recycled at the end of the gesture.
                cachedEvents.forEach { it.recycle() }
            }
        }
    }

/** Helper to dispatch a copy of the MotionEvent and consume all PointerChanges. */
private fun dispatchAndConsume(event: PointerEvent, legacyView: View) {
    event.motionEvent?.let {
        val copy = MotionEvent.obtain(it)
        try {
            legacyView.dispatchTouchEvent(copy)
        } finally {
            copy.recycle()
        }
    }
    event.changes.forEach { it.consume() }
}

private var overlapDotView: View? = null
private var pendingOverlapCheck: Runnable? = null
private var lastIslandBounds = Rect()
private val hiddenByOverlap = mutableSetOf<View>()

private fun collapseOverlappingStatusIcons(
    statusIconContainer: StatusIconContainer?,
    dotParent: ViewGroup?,
    islandBounds: Rect,
) {
    if (statusIconContainer == null || dotParent == null) return
    lastIslandBounds = islandBounds
    pendingOverlapCheck?.let { statusIconContainer.removeCallbacks(it) }
    val runnable = Runnable {
        applyOverlapState(statusIconContainer, dotParent, islandBounds)
    }
    pendingOverlapCheck = runnable
    statusIconContainer.postDelayed(runnable, 300L)
}

private fun applyOverlapState(
    statusIconContainer: StatusIconContainer,
    dotParent: ViewGroup,
    islandBounds: Rect,
) {
    val childRect = Rect()
    val loc = IntArray(2)
    var anyOverlap = false
    val hasIsland = !islandBounds.isEmpty
    val density = statusIconContainer.resources.displayMetrics.density

    for (i in 0 until statusIconContainer.childCount) {
        val child = statusIconContainer.getChildAt(i)
        if (child.width == 0) continue
        child.getLocationInWindow(loc)
        childRect.set(loc[0], loc[1], loc[0] + child.width, loc[1] + child.height)
        val overlaps =
            hasIsland &&
                iconOverlapsIsland(childRect, islandBounds, density, child in hiddenByOverlap)

        if (overlaps) {
            if (child.visibility == View.VISIBLE) {
                hiddenByOverlap.add(child)
                hideIconWithBlur(child)
            }
            anyOverlap = true
        } else {
            if (hiddenByOverlap.remove(child)) {
                showIconWithBlur(child)
            }
        }
    }

    val dot =
        overlapDotView
            ?: TextView(dotParent.context)
                .apply {
                    text = "•"
                    textSize = 10f
                    setTextColor(android.graphics.Color.WHITE)
                    gravity = Gravity.CENTER
                    dotParent.addView(this, 0)
                }
                .also { overlapDotView = it }
    val dotVisibility = if (anyOverlap) View.VISIBLE else View.GONE
    if (dot.visibility != dotVisibility) {
        dot.visibility = dotVisibility
    }
}

private fun clearOverlapState(
    statusIconContainer: StatusIconContainer,
    dotParent: ViewGroup,
) {
    for (child in hiddenByOverlap) {
        iconBlurAnims.remove(child)?.let { anim ->
            anim.animator.cancel()
            child.alpha = anim.originalAlpha
        }
        child.setRenderEffect(null)
        child.visibility = View.VISIBLE
    }
    hiddenByOverlap.clear()
    overlapDotView?.let { dot ->
        dotParent.removeView(dot)
        overlapDotView = null
    }
}

/**
 * Whether a status icon is under the island. A hidden icon needs a wider berth to come back than
 * a shown one needs to go, so icons at the island's edge don't flicker while it resizes.
 */
private fun iconOverlapsIsland(icon: Rect, island: Rect, density: Float, hidden: Boolean): Boolean {
    if (icon.isEmpty || island.isEmpty) return false
    val margin = ((if (hidden) ICON_SHOW_MARGIN_DP else ICON_HIDE_MARGIN_DP) * density).toInt()
    return icon.bottom > island.top &&
        icon.top < island.bottom &&
        icon.right > island.left - margin &&
        icon.left < island.right + margin
}

private const val ICON_HIDE_MARGIN_DP = 6f
private const val ICON_SHOW_MARGIN_DP = 10f
private val IconHideEasing = PathInterpolator(0.4f, 0f, 1f, 1f)
private val IconShowEasing = PathInterpolator(0f, 0f, 0.2f, 1f)
private const val ICON_BLUR_DURATION_MS = 240L
private const val ICON_BLUR_MAX_RADIUS_DP = 6f

private class IconBlurAnim(
    val animator: ValueAnimator,
    val hiding: Boolean,
    val originalAlpha: Float,
) {
    var progress = 0f
}

private val iconBlurAnims = mutableMapOf<View, IconBlurAnim>()

private fun applyIconBlur(view: View, progress: Float, originalAlpha: Float) {
    val radius = ICON_BLUR_MAX_RADIUS_DP * view.resources.displayMetrics.density * progress
    view.setRenderEffect(
        if (radius < 0.5f) null
        else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
    )
    view.alpha = originalAlpha * (1f - progress)
}

private fun hideIconWithBlur(view: View) {
    val existing = iconBlurAnims[view]
    if (existing != null && existing.hiding) return
    val originalAlpha = existing?.originalAlpha ?: view.alpha
    val from = existing?.progress ?: 0f
    existing?.animator?.cancel()
    runIconBlur(view, hiding = true, from = from, to = 1f, originalAlpha = originalAlpha)
}

private fun showIconWithBlur(view: View) {
    val existing = iconBlurAnims[view]
    if (existing != null && !existing.hiding) return
    val originalAlpha = existing?.originalAlpha ?: view.alpha
    val from = existing?.progress ?: 1f
    existing?.animator?.cancel()
    view.visibility = View.VISIBLE
    runIconBlur(view, hiding = false, from = from, to = 0f, originalAlpha = originalAlpha)
}

private fun runIconBlur(
    view: View,
    hiding: Boolean,
    from: Float,
    to: Float,
    originalAlpha: Float,
) {
    val animator = ValueAnimator.ofFloat(from, to)
    val anim = IconBlurAnim(animator, hiding, originalAlpha).also { it.progress = from }
    iconBlurAnims[view] = anim
    animator.duration = ICON_BLUR_DURATION_MS
    animator.interpolator = if (hiding) IconHideEasing else IconShowEasing
    animator.addUpdateListener {
        anim.progress = it.animatedValue as Float
        applyIconBlur(view, anim.progress, originalAlpha)
    }
    animator.addListener(
        object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (canceled) return
                iconBlurAnims.remove(view)
                view.setRenderEffect(null)
                view.alpha = originalAlpha
                if (hiding) view.visibility = View.INVISIBLE
            }
        }
    )
    applyIconBlur(view, from, originalAlpha)
    animator.start()
}

private fun allowChildrenOutsideBounds(from: ViewGroup, until: ViewGroup) {
    var view: ViewGroup? = from
    while (view != null) {
        view.clipChildren = false
        view.clipToPadding = false
        if (view === until) break
        view = view.parent as? ViewGroup
    }
}
