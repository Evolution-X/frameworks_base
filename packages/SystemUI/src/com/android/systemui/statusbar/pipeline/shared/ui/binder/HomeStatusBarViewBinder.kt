/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.shared.ui.binder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import com.android.app.animation.Interpolators
import com.android.systemui.android.batterybar.BatteryBarController
import com.android.systemui.android.logo.LogoImage
import com.android.systemui.clock.ClockModernization
import com.android.systemui.display.dagger.PerDisplaySingleton
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.mediaprojection.domain.model.MediaProjectionStopDialogModel
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.AnimatingIn
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.AnimatingOut
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.RunningChipAnim
import com.android.systemui.statusbar.notification.icon.NotificationIconsInCompose
import com.android.systemui.statusbar.phone.LyricViewController
import com.android.systemui.statusbar.pipeline.shared.domain.model.ClockPosition
import com.android.systemui.statusbar.pipeline.shared.ui.model.VisibilityModel
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.policy.Clock
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import javax.inject.Inject
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Interface to assist with binding the [CollapsedStatusBarFragment] to [HomeStatusBarViewModel].
 * Used only to enable easy testing of [CollapsedStatusBarFragment].
 */
interface HomeStatusBarViewBinder {
    /**
     * Binds the view to the view-model.
     *
     * If non-null, chip animations control the animation of the system icon area to support the
     * chip animations.
     */
    fun bind(
        displayId: Int,
        view: View,
        viewModel: HomeStatusBarViewModel,
        systemEventChipAnimateIn: ((View) -> Unit)?,
        systemEventChipAnimateOut: ((View) -> Unit)?,
    )
}

@PerDisplaySingleton
class HomeStatusBarViewBinderImpl @Inject constructor() : HomeStatusBarViewBinder {
    private data class Padding(
        val start: Int, val top: Int, val end: Int, val bottom: Int,
    )

    override fun bind(
        displayId: Int,
        view: View,
        viewModel: HomeStatusBarViewModel,
        systemEventChipAnimateIn: ((View) -> Unit)?,
        systemEventChipAnimateOut: ((View) -> Unit)?,
    ) {
        // Set some top-level views to gone before we get started
        val primaryChipView: View = view.requireViewById(R.id.ongoing_activity_chip_primary)
        val systemInfoView = view.requireViewById<View>(R.id.status_bar_end_side_content)
        val leftClock: Clock = view.requireViewById(R.id.clock)
        val centerClock: Clock? = view.findViewById(R.id.clock_center)
        val rightClock: Clock? = view.findViewById(R.id.clock_right)
        val legacyNotificationIcons =
            if (NotificationIconsInCompose.isEnabled) {
                null
            } else {
                view.requireViewById<View>(R.id.notificationIcons)
            }
        val batteryView: View? = view.findViewById(R.id.battery_composable_view)

        val leftPaddingInit = leftClock.capturePadding()
        val centerPaddingInit = centerClock?.capturePadding()
        val rightPaddingInit = rightClock?.capturePadding()

        // GONE because this shouldn't take space in the layout
        primaryChipView.hideInitially(state = View.GONE)
        systemInfoView.hideInitially()
        leftClock.hideInitially(state = View.GONE)
        centerClock?.hideInitially(state = View.GONE)
        rightClock?.hideInitially(state = View.GONE)
        legacyNotificationIcons?.hideInitially()

        val batteryBar: BatteryBarController = view.requireViewById(R.id.battery_bar)
        val leftLogo: LogoImage = view.requireViewById(R.id.statusbar_logo)

        val leftSideArea: View =
            view.requireViewById(R.id.status_bar_start_side_except_heads_up)
        val centeredArea: View? = view.findViewById(R.id.centered_area)
        val lyricView =
            object : LyricViewController(view.context, view) {
                private var isNotificationIconsVisible = true
                private var hideForHun = false

                override fun showLyricView(animate: Boolean) {
                    if (!isNotificationIconsVisible || hideForHun) {
                        hideLyricView(animate)
                        return
                    }
                    leftSideArea.hide(View.INVISIBLE, animate)
                    centeredArea?.hide(View.INVISIBLE, animate)
                    this.view.show(animate)
                }

                override fun hideLyricView(animate: Boolean) {
                    this.view.hide(View.INVISIBLE, animate)
                    // Only restore these views if nothing else needs them hidden right now.
                    // Otherwise we'd fight the HUN or chip logic for the same region.
                    if (isNotificationIconsVisible && !hideForHun) {
                        leftSideArea.show(animate)
                        centeredArea?.show(animate)
                    }
                }

                fun updateConditions(isNotificationIconsVisible: Boolean, hideForHun: Boolean) {
                    this.isNotificationIconsVisible = isNotificationIconsVisible
                    this.hideForHun = hideForHun
                    if (isLyricStarted()) {
                        showLyricView(true)
                    } else {
                        hideLyricView(true)
                    }
                }
            }
        lyricView.view.hideInitially()

        view.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                val lightsOutView: View = view.requireViewById(R.id.notification_lights_out)
                launch {
                    viewModel.areNotificationsLightsOut.collect { show ->
                        animateLightsOutView(lightsOutView, show)
                    }
                }

                if (com.android.media.projection.flags.Flags.showStopDialogPostCallEnd()) {
                    launch {
                        viewModel.mediaProjectionStopDialogDueToCallEndedState.collect { stopDialog
                            ->
                            if (stopDialog is MediaProjectionStopDialogModel.Shown) {
                                stopDialog.createAndShowDialog()
                            }
                        }
                    }
                }

                // TODO(b/393445203): figure out the best story for this stub view. This crashes
                // if we move it up to the top of [bind]
                val operatorNameView = view.requireViewById<View>(R.id.operator_name_frame)
                operatorNameView.isVisible = false

                StatusBarOperatorNameViewBinder.bind(
                    operatorNameView,
                    viewModel.operatorNameViewModel,
                    viewModel.areaTint,
                )
                launch {
                    viewModel.shouldShowOperatorNameView.collect { operatorNameView.isVisible = it }
                }

                if (!ClockModernization.isEnabled) {
                    val context = view.context
                    val clockChipConfig = MutableStateFlow(context.readClockChipConfig())
                    launch {
                        val chipObserver =
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    clockChipConfig.value = context.readClockChipConfig()
                                }
                            }
                        listOf(
                                Settings.System.STATUSBAR_CLOCK_CHIP,
                                Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_START_COLOR,
                                Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_END_COLOR,
                                Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_ANGLE,
                                Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_MASK_TEXT,
                                Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_COLOR_MODE,
                            )
                            .forEach { key ->
                                context.contentResolver.registerContentObserver(
                                    Settings.System.getUriFor(key),
                                    false,
                                    chipObserver,
                                    UserHandle.USER_ALL,
                                )
                            }
                        // Auto mode follows the accent palette, which changes with wallpaper/theme.
                        val accentCallbacks =
                            object : ComponentCallbacks {
                                override fun onConfigurationChanged(newConfig: Configuration) {
                                    val accent = ClockChipGradientDrawable.accentColors(context)
                                    clockChipConfig.update {
                                        if (it.accentColors == accent) it
                                        else it.copy(accentColors = accent)
                                    }
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onLowMemory() {}
                            }
                        context.applicationContext.registerComponentCallbacks(accentCallbacks)
                        try {
                            awaitCancellation()
                        } finally {
                            context.applicationContext.unregisterComponentCallbacks(accentCallbacks)
                            context.contentResolver.unregisterContentObserver(chipObserver)
                        }
                    }

                    launch {
                        var lastChipConfig: ClockChipConfig? = null
                        var lastGradientStart: Int? = null
                        var lastGradientEnd: Int? = null
                        var lastActiveClock: Clock? = null
                        combine(
                                viewModel.isClockVisible,
                                viewModel.clockPosition,
                                viewModel.hideStartSideContentForHeadsUp,
                                clockChipConfig,
                            ) { visibilityModel, position, hideForHeadsUp, chipConfig ->
                                ClockBindState(visibilityModel, position, hideForHeadsUp, chipConfig)
                            }
                            .collect { (visibilityModel, position, hideForHeadsUp, chipConfig) ->
                                val activeClock =
                                    when (position) {
                                        ClockPosition.Start -> leftClock
                                        ClockPosition.Center -> centerClock ?: leftClock
                                        ClockPosition.End -> rightClock ?: leftClock
                                    }
                                listOfNotNull(leftClock, centerClock, rightClock)
                                    .filter { it !== activeClock }
                                    .forEach { it.visibility = View.GONE }
                                activeClock.adjustVisibility(
                                    if (position == ClockPosition.Start && hideForHeadsUp) {
                                        visibilityModel.copy(visibility = View.GONE)
                                    } else {
                                        visibilityModel
                                    }
                                )

                                // Only touch chip UI when needed. Gradient colors and angle
                                // only matter for the custom gradient style. Compare resolved
                                // colours so auto mode only re-applies when the accent changes.
                                val (gradientStart, gradientEnd) =
                                    ClockChipGradientDrawable.resolveColors(
                                        colorMode = chipConfig.gradientColorMode,
                                        customStart = chipConfig.gradientStartColor,
                                        customEnd = chipConfig.gradientEndColor,
                                        accent = chipConfig.accentColors,
                                    )
                                val gradientParamsChanged =
                                    chipConfig.style == CHIP_STYLE_CUSTOM_GRADIENT &&
                                        (lastGradientStart != gradientStart ||
                                            lastGradientEnd != gradientEnd ||
                                            lastChipConfig?.gradientAngle !=
                                                chipConfig.gradientAngle ||
                                            lastChipConfig?.gradientMaskText !=
                                                chipConfig.gradientMaskText)
                                if (
                                    lastChipConfig?.style != chipConfig.style ||
                                        lastActiveClock !== activeClock ||
                                        gradientParamsChanged
                                ) {
                                    applyClockChip(
                                        context = context,
                                        chipStyle = chipConfig.style,
                                        activeClock = activeClock,
                                        clocks =
                                            listOf(
                                                leftClock to leftPaddingInit,
                                                centerClock to centerPaddingInit,
                                                rightClock to rightPaddingInit,
                                            ),
                                        gradientStartColor = gradientStart,
                                        gradientEndColor = gradientEnd,
                                        gradientAngle = chipConfig.gradientAngle,
                                        gradientMaskText = chipConfig.gradientMaskText,
                                    )
                                    lastChipConfig = chipConfig
                                    lastGradientStart = gradientStart
                                    lastGradientEnd = gradientEnd
                                    lastActiveClock = activeClock
                                }
                            }
                    }
                }

                if (batteryView != null) {
                    launch { viewModel.isBatteryVisible.collect { batteryView.isVisible = it } }
                }

                launch {
                    viewModel.isNotificationIconContainerVisibleFlow.collect {
                        legacyNotificationIcons?.adjustVisibility(it)
                        batteryBar.adjustVisibility(it)
                    }
                }

                launch {
                    viewModel.isStatusBarLogoVisible.collect {
                        val allowed = it.visibility == View.VISIBLE
                        leftLogo.setAllowedBySystem(allowed)
                        if (leftLogo.isLogoEnabled()) {
                            leftLogo.adjustVisibility(it)
                        } else {
                            // Logo disabled or placed on the end side: keep the empty view
                            // out of the layout; LogoImage owns its visibility in that case.
                            leftLogo.hide(View.GONE, shouldAnimateChange = false)
                        }
                    }
                }

                launch {
                    combine(
                            viewModel.isNotificationIconContainerVisibleFlow,
                            viewModel.hideStartSideContentForHeadsUp,
                        ) { isNotifIconsVisible, hideForHun ->
                            isNotifIconsVisible to hideForHun
                        }
                        .collect { (isNotifIconsVisible, hideForHun) ->
                            lyricView.updateConditions(
                                isNotificationIconsVisible =
                                    isNotifIconsVisible.visibility == View.VISIBLE,
                                hideForHun = hideForHun,
                            )
                        }
                }

                launch {
                    val context = view.context
                    val lyricEnabledUri: Uri =
                        Settings.Secure.getUriFor(Settings.Secure.STATUS_BAR_SHOW_LYRIC)
                    val lyricContentObserver =
                        object : ContentObserver(Handler(Looper.getMainLooper())) {
                            override fun onChange(selfChange: Boolean, uri: Uri?) {
                                lyricView.setEnabled(
                                    Settings.Secure.getIntForUser(
                                        context.contentResolver,
                                        Settings.Secure.STATUS_BAR_SHOW_LYRIC,
                                        0,
                                        UserHandle.USER_CURRENT,
                                    ) != 0
                                )
                            }
                        }
                    context.contentResolver.registerContentObserver(
                        lyricEnabledUri,
                        false,
                        lyricContentObserver,
                        UserHandle.USER_ALL,
                    )
                    lyricContentObserver.onChange(false, lyricEnabledUri)
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching {
                            context.contentResolver.unregisterContentObserver(lyricContentObserver)
                        }
                    }
                }

                launch {
                    viewModel.systemInfoCombinedVis.collect { (baseVis, animState) ->
                        // Broadly speaking, the baseVis controls the view.visibility, and
                        // the animation state uses only alpha to achieve its effect. This
                        // means that we can always modify the visibility, and if we're
                        // animating we can use the animState to handle it. If we are not
                        // animating, then we can use the baseVis default animation
                        if (animState.isAnimatingChip()) {
                            // Just apply the visibility of the view, but don't animate
                            systemInfoView.visibility = baseVis.visibility
                            // Now apply the animation state, with its animator
                            when (animState) {
                                AnimatingIn -> {
                                    systemEventChipAnimateIn?.invoke(systemInfoView)
                                }
                                AnimatingOut -> {
                                    systemEventChipAnimateOut?.invoke(systemInfoView)
                                }
                                else -> {
                                    // Nothing to do here
                                }
                            }
                        } else {
                            systemInfoView.adjustVisibility(baseVis)
                        }
                    }
                }
            }
        }
    }

    private data class ClockBindState(
        val visibilityModel: VisibilityModel,
        val position: ClockPosition,
        val hideForHeadsUp: Boolean,
        val chipConfig: ClockChipConfig,
    )

    private data class ClockChipConfig(
        val style: Int,
        val gradientStartColor: Int,
        val gradientEndColor: Int,
        val gradientAngle: Float,
        val gradientMaskText: Boolean,
        val gradientColorMode: Int = ClockChipGradientDrawable.COLOR_MODE_AUTO,
        /** Current Material accent pair, used by auto mode and as custom-mode fallback. */
        val accentColors: Pair<Int, Int> = 0 to 0,
    )

    private fun Context.readClockChipConfig(): ClockChipConfig =
        ClockChipConfig(
            style =
                Settings.System.getIntForUser(
                    contentResolver,
                    Settings.System.STATUSBAR_CLOCK_CHIP,
                    0,
                    UserHandle.USER_CURRENT,
                ),
            gradientStartColor =
                Settings.System.getIntForUser(
                    contentResolver,
                    Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_START_COLOR,
                    DEFAULT_GRADIENT_START_COLOR,
                    UserHandle.USER_CURRENT,
                ),
            gradientEndColor =
                Settings.System.getIntForUser(
                    contentResolver,
                    Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_END_COLOR,
                    DEFAULT_GRADIENT_END_COLOR,
                    UserHandle.USER_CURRENT,
                ),
            gradientAngle =
                Settings.System.getIntForUser(
                        contentResolver,
                        Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_ANGLE,
                        DEFAULT_GRADIENT_ANGLE,
                        UserHandle.USER_CURRENT,
                    )
                    .toFloat(),
            gradientMaskText =
                Settings.System.getIntForUser(
                    contentResolver,
                    Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_MASK_TEXT,
                    0,
                    UserHandle.USER_CURRENT,
                ) == GRADIENT_TEXT_STYLE_MASK,
            gradientColorMode =
                Settings.System.getIntForUser(
                    contentResolver,
                    Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_COLOR_MODE,
                    ClockChipGradientDrawable.COLOR_MODE_AUTO,
                    UserHandle.USER_CURRENT,
                ),
            accentColors = ClockChipGradientDrawable.accentColors(this),
        )

    private fun View.capturePadding() = Padding(paddingStart, paddingTop, paddingEnd, paddingBottom)

    private fun dpToPx(context: Context, dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    private fun applyClockChip(
        context: Context,
        chipStyle: Int,
        activeClock: Clock,
        clocks: List<Pair<Clock?, Padding?>>,
        gradientStartColor: Int = DEFAULT_GRADIENT_START_COLOR,
        gradientEndColor: Int = DEFAULT_GRADIENT_END_COLOR,
        gradientAngle: Float = DEFAULT_GRADIENT_ANGLE.toFloat(),
        gradientMaskText: Boolean = false,
    ) {
        // Always reset first so the previous active clock loses chip when position changes
        clocks.forEach { (clock, padding) ->
            if (clock == null || padding == null) return@forEach
            clock.setBackgroundResource(0)
            clock.setPaddingRelative(padding.start, padding.top, padding.end, padding.bottom)
            clock.setMaskTextMode(false)
            // Back to the dark/light tint handled by Clock via DarkIconDispatcher, otherwise a
            // clock that had a filled chip keeps its static colour once the chip is gone.
            clock.setStaticColor(false)
        }

        if (chipStyle == 0) return

        if (chipStyle == CHIP_STYLE_CUSTOM_GRADIENT) {
            applyGradient(
                activeClock,
                gradientStartColor,
                gradientEndColor,
                gradientAngle,
                context,
                maskTextMode = gradientMaskText,
            )
            return
        }

        val clockBackgrounds = listOf(
            R.drawable.sb_date_bg1,
            R.drawable.sb_date_bg2,
            R.drawable.sb_date_bg3,
            R.drawable.sb_date_bg4,
            R.drawable.sb_date_bg5,
            R.drawable.sb_date_bg6,
            R.drawable.sb_date_bg7,
            R.drawable.sb_date_bg8,
            R.drawable.sb_date_bg9,
            R.drawable.sb_date_bg10,
            R.drawable.sb_date_bg11,
            R.drawable.sb_date_bg12
        )

        if (chipStyle < 1 || chipStyle > clockBackgrounds.size) {
            activeClock.setStaticColor(false)
            return
        }

        val chipTopBottomPadding = context.resources.getDimensionPixelSize(
            R.dimen.status_bar_clock_chip_tb_padding)
        val chipLeftRightPadding = context.resources.getDimensionPixelSize(
            R.dimen.status_bar_clock_chip_lr_padding)

        activeClock.setBackgroundResource(clockBackgrounds[chipStyle - 1])
        activeClock.setPadding(
            chipLeftRightPadding,
            chipTopBottomPadding,
            chipLeftRightPadding,
            chipTopBottomPadding
        )
        activeClock.setTextAlignment(View.TEXT_ALIGNMENT_CENTER)
        // Set text color for visibility on filled chip backgrounds: white on dark
        // chips, dark on chips with a light/near-white center (LIGHT_CHIP_STYLES).
        // Styles 2 and 8 are outline-only (transparent background), so use normal color
        if (chipStyle != 2 && chipStyle != 8) {
            activeClock.setStaticColor(true)
            activeClock.setTextColor(
                if (chipStyle in LIGHT_CHIP_STYLES) CHIP_TEXT_DARK else Color.WHITE
            )
        } else {
            activeClock.setStaticColor(false)
        }
        // For outline styles (2, 8), let Clock's DarkIconDispatcher handle the color
    }

    private fun applyGradient(
        clock: Clock,
        startColor: Int,
        endColor: Int,
        angleDeg: Float,
        context: Context,
        maskTextMode: Boolean = false,
    ) {
        val chipTopBottomPadding = context.resources.getDimensionPixelSize(
            R.dimen.status_bar_clock_chip_tb_padding)
        val chipLeftRightPadding = context.resources.getDimensionPixelSize(
            R.dimen.status_bar_clock_chip_lr_padding)

        // Callers only get here when a gradient parameter changed, so just build a new pill.
        clock.background = ClockChipGradientDrawable(
            startColor = startColor,
            endColor = endColor,
            angleDeg = angleDeg,
        )
        clock.setPadding(chipLeftRightPadding, chipTopBottomPadding,
            chipLeftRightPadding, chipTopBottomPadding)
        clock.setTextAlignment(View.TEXT_ALIGNMENT_CENTER)
        clock.setStaticColor(true)
        if (maskTextMode) {
            // The text is punched out of the chip, so it needs an opaque colour.
            clock.setTextColor(Color.WHITE)
            clock.setMaskTextMode(true)
        } else {
            clock.setMaskTextMode(false)
            clock.setTextColor(chipTextColorFor(startColor, endColor))
        }
    }

    /** White or black clock text, whichever contrasts more with the middle of the gradient. */
    private fun chipTextColorFor(startColor: Int, endColor: Int): Int {
        val mid = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(startColor, endColor, 0.5f), 255)
        val whiteContrast = ColorUtils.calculateContrast(Color.WHITE, mid)
        val blackContrast = ColorUtils.calculateContrast(Color.BLACK, mid)
        return if (whiteContrast >= blackContrast) Color.WHITE else Color.BLACK
    }

    private fun SystemEventAnimationState.isAnimatingChip() =
        when (this) {
            AnimatingIn,
            AnimatingOut,
            RunningChipAnim -> true
            else -> false
        }

    private fun animateLightsOutView(view: View, visible: Boolean) {
        view.animate().cancel()

        val alpha = if (visible) 1f else 0f
        val duration = if (visible) 750L else 250L
        val visibility = if (visible) View.VISIBLE else View.GONE

        if (visible) {
            view.alpha = 0f
            view.visibility = View.VISIBLE
        }

        view
            .animate()
            .alpha(alpha)
            .setDuration(duration)
            .setListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        view.alpha = alpha
                        view.visibility = visibility
                        // Unset the listener, otherwise this may persist for
                        // another view property animation
                        view.animate().setListener(null)
                    }
                }
            )
            .start()
    }

    private fun View.adjustVisibility(model: VisibilityModel) {
        if (model.visibility == View.VISIBLE) {
            this.show(model.shouldAnimateChange)
        } else {
            this.hide(model.visibility, model.shouldAnimateChange)
        }
    }

    /**
     * Hide the view for initialization, but skip if it's already hidden and does not cancel
     * animations.
     */
    private fun View.hideInitially(state: Int = View.INVISIBLE) {
        if (visibility == View.INVISIBLE || visibility == View.GONE) {
            return
        }
        alpha = 0f
        visibility = state
    }

    // See CollapsedStatusBarFragment#hide.
    private fun View.hide(state: Int = View.INVISIBLE, shouldAnimateChange: Boolean) {
        animate().cancel()

        if (
            (visibility == View.INVISIBLE && state == View.INVISIBLE) ||
                (visibility == View.GONE && state == View.GONE)
        ) {
            return
        }
        val isAlreadyHidden = visibility == View.INVISIBLE || visibility == View.GONE
        if (!shouldAnimateChange || isAlreadyHidden) {
            alpha = 0f
            visibility = state
            return
        }

        animate()
            .alpha(0f)
            .setDuration(FADE_OUT_DURATION.toLong())
            .setStartDelay(0)
            .setInterpolator(Interpolators.ALPHA_OUT)
            .withEndAction { visibility = state }
    }

    // See CollapsedStatusBarFragment#show.
    private fun View.show(shouldAnimateChange: Boolean) {
        animate().cancel()
        if (visibility == View.VISIBLE && alpha >= 1f) {
            return
        }
        visibility = View.VISIBLE
        if (!shouldAnimateChange) {
            alpha = 1f
            return
        }
        animate()
            .alpha(1f)
            .setDuration(FADE_IN_DURATION.toLong())
            .setInterpolator(Interpolators.ALPHA_IN)
            .setStartDelay(FADE_IN_DELAY.toLong())
            // We need to clean up any pending end action from animateHide if we call both hide and
            // show in the same frame before the animation actually gets started.
            // cancel() doesn't really remove the end action.
            .withEndAction(null)

        // TODO(b/364360986): Synchronize the motion with the Keyguard fading if necessary.
    }

    companion object {
        private const val CHIP_STYLE_CUSTOM_GRADIENT = 13
        private const val DEFAULT_GRADIENT_START_COLOR = 0xFFFF6B6B.toInt()
        private const val DEFAULT_GRADIENT_END_COLOR = 0xFF4ECDC4.toInt()
        private const val DEFAULT_GRADIENT_ANGLE = 0

        // Chip styles (1-based, matches statusbar_clock_chip) with a light/near-white
        // center that needs dark clock text. Keep in sync with Evolver's
        // ClockBackgroundChipPreference.
        private val LIGHT_CHIP_STYLES = setOf(5)
        private const val CHIP_TEXT_DARK = 0xFF1B1B1F.toInt()
        private const val GRADIENT_TEXT_STYLE_MASK = 1

        /** Animation durations for status bar. Used to be defined in the fragment */
        const val FADE_IN_DURATION = 320
        const val FADE_OUT_DURATION = 160
        const val FADE_IN_DELAY = 50
    }
}
