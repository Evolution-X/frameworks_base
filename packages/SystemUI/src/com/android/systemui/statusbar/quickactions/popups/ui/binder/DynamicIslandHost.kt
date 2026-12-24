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

package com.android.systemui.statusbar.quickactions.popups.ui.binder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.android.keyguard.AlphaOptimizedLinearLayout
import com.android.systemui.res.R
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.statusbar.layout.ui.viewmodel.AppHandlesViewModel
import com.android.systemui.statusbar.phone.PhoneStatusBarView
import com.android.systemui.statusbar.phone.StatusIconContainer
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.quickactions.popups.ui.compose.DynamicIslandAnchor
import com.android.systemui.statusbar.quickactions.popups.ui.compose.DynamicIslandEdge
import com.android.systemui.statusbar.quickactions.popups.ui.compose.StatusBarDynamicIslandContainer
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandAvoidsAppHandles
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandCameraCenterOffsetYPx
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandHoleRect
import com.android.systemui.statusbar.quickactions.popups.ui.compose.dynamicIslandStartEdgePx
import com.android.systemui.statusbar.quickactions.popups.ui.compose.resolveDynamicIslandAnchor
import com.android.systemui.statusbar.quickactions.popups.ui.compose.resolveDynamicIslandCutoutEdge
import com.android.systemui.statusbar.window.StatusBarWindowStateController
import com.android.systemui.statusbar.window.StatusBarWindowStateListener
import kotlin.math.roundToInt

/**
 * Puts the Dynamic Island in a status bar and keeps it there: in the centered area or beside a
 * start-side camera, in its own window for a side camera, with the end-side views it covers
 * hidden.
 */
class DynamicIslandHost(
    private val context: Context,
    private val phoneStatusBarView: PhoneStatusBarView,
    private val statusBarViewModel: HomeStatusBarViewModel,
    private val appHandlesViewModel: AppHandlesViewModel,
    private val statusBarWindowStateController: StatusBarWindowStateController,
) {
    /** Where the collapsed island is on screen, empty while it is hidden or expanded. */
    val boundsState: MutableState<Rect> = mutableStateOf(Rect())

    // Stay null when the status icons are in Compose, where there is nothing to hide.
    private var statusIconContainerRef: StatusIconContainer? = null
    private var overlapDotParentRef: ViewGroup? = null

    /** Hides the end-side views under the island. Call before [attach]. */
    fun bindStatusIcons(statusIconContainer: StatusIconContainer, dotParent: ViewGroup) {
        statusIconContainerRef = statusIconContainer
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
    }

    /** Adds the island to the status bar. */
    fun attach() {
        // The island starts out in the centered area.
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
            boundsState.value = effective
            collapseOverlappingStatusIcons(
                statusIconContainerRef,
                overlapDotParentRef,
                effective,
            )
        }

        // Edge holding the camera. Anything but TOP means the island is docked to a side
        // camera by [sideEdgeHost] and this status bar copy stays out of composition.
        val islandEdgeState = mutableStateOf(DynamicIslandEdge.TOP)

        // An open card is a focusable child window of the status bar. When an app hides the bar
        // the card goes invisible with it but would still be given focus, which the input
        // dispatcher never grants to an invisible window: the next key then ends in a "System UI
        // isn't responding" dialog. So no card is open here while the bar is hidden.
        val statusBarShowing = mutableStateOf(statusBarWindowStateController.windowIsShowing())

        fun popupChips() = statusBarViewModel.islandViewModel.shownQuickActionChips

        fun updateStatusBarShowing() {
            val showing = statusBarWindowStateController.windowIsShowing()
            if (statusBarShowing.value == showing) return
            statusBarShowing.value = showing
            // A side camera's island has a window of its own, which stays up without the bar.
            if (!showing && islandEdgeState.value == DynamicIslandEdge.TOP) {
                popupChips().filter { it.isPopupShown }.forEach { it.hidePopup() }
            }
        }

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
                                val chips = popupChips()
                                StatusBarDynamicIslandContainer(
                                    chips =
                                        if (statusBarShowing.value) {
                                            chips
                                        } else {
                                            chips.map { it.copy(isPopupShown = false) }
                                        },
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
                                    hasHiddenChips =
                                        statusBarViewModel.islandViewModel.hasHiddenChips,
                                    onRestoreHiddenChips =
                                        statusBarViewModel.islandViewModel::restoreHiddenChips,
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
                    chips = popupChips(),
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
        val windowStateListener = StatusBarWindowStateListener { updateStatusBarShowing() }
        phoneStatusBarView.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    statusBarWindowStateController.addListener(windowStateListener)
                    updateStatusBarShowing()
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
                    statusBarWindowStateController.removeListener(windowStateListener)
                    islandResolver.unregisterContentObserver(islandOffsetObserver)
                    sideEdgeHost.hide()
                }
            }
        )

        val islandVisibilityResetListener =
            ViewTreeObserver.OnGlobalLayoutListener {
                if (!composeView.isShown) {
                    boundsState.value = Rect()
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
    }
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

/**
 * Everything at the end of the status bar the island can reach: each icon in every icon group (the
 * status icons, and the demo mode icons beside them), and the views beside the icons (the user
 * switcher, the right clock and logo).
 */
private fun overlapCandidates(parent: ViewGroup) =
    buildList<View> {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child === overlapDotView) continue
            if (child.id != R.id.system_icons || child !is ViewGroup) {
                add(child)
                continue
            }
            for (j in 0 until child.childCount) {
                val group = child.getChildAt(j)
                if (group is StatusIconContainer) {
                    for (k in 0 until group.childCount) add(group.getChildAt(k))
                } else {
                    add(group)
                }
            }
        }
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

    for (child in overlapCandidates(dotParent)) {
        // Gone views take no room; a view hidden here keeps its size.
        if (child.width == 0 || child.visibility == View.GONE) continue
        if (child.visibility == View.INVISIBLE && child !in hiddenByOverlap) continue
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
    // The dot leads the end side, which is where the island reaches; move it out beside the
    // island once it is laid out.
    dot.post { placeOverlapDot(dot, islandBounds) }
}

private fun placeOverlapDot(dot: View, islandBounds: Rect) {
    if (dot.visibility != View.VISIBLE || islandBounds.isEmpty) {
        dot.translationX = 0f
        return
    }
    val loc = IntArray(2)
    dot.getLocationInWindow(loc)
    val restingLeft = loc[0] - dot.translationX
    val gap = 2f * dot.resources.displayMetrics.density
    dot.translationX =
        if (dot.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            minOf(0f, islandBounds.left - gap - (restingLeft + dot.width))
        } else {
            maxOf(0f, islandBounds.right + gap - restingLeft)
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
        // Leave a view its owner has since set to gone.
        if (child.visibility == View.INVISIBLE) child.visibility = View.VISIBLE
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
