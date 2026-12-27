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
 *
 */

package com.android.systemui.keyguard.ui.binder

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.util.StateSet
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.doOnDetach
import androidx.core.view.isInvisible
import androidx.lifecycle.Lifecycle
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.keyguard.logging.DeviceEntryIconLogger
import com.android.systemui.Dependency
import com.android.systemui.Flags
import com.android.systemui.biometrics.UdfpsIconDrawable
import com.android.systemui.common.ui.view.BackgroundBlurAlphaSync
import com.android.systemui.common.ui.view.TouchHandlingView
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.keyguard.ui.view.DeviceEntryIconView
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryBackgroundViewModel
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryForegroundViewModel
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryIconViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.qs.shared.style.GlassRimDrawable
import com.android.systemui.qs.shared.style.LockscreenGlass
import com.android.systemui.qs.shared.style.ShadeGlassState
import com.android.systemui.res.R
import com.android.systemui.shared.system.BlurUtils.isLockscreenBlurEnabled
import com.android.systemui.statusbar.VibratorHelper
import com.android.systemui.tuner.TunerService
import com.android.systemui.util.kotlin.DisposableHandles
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.MSDLPlayer
import kotlin.math.min
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import android.provider.Settings
import android.os.UserHandle
import com.android.internal.util.evolution.Utils

object DeviceEntryIconViewBinder {
    private const val TAG = "DeviceEntryIconViewBinder"
    private const val LOCKSCREEN_HIDE_LOCK_ICON = "lockscreen_hide_lock_icon"

    private final val UDFPS_ICON: String =
            "system:" + Settings.System.UDFPS_ICON

    /**
     * Updates UI for:
     * - device entry containing view (parent view for the below views)
     *     - touch handling view (transparent, no UI)
     *     - foreground icon view (lock/unlock/fingerprint)
     *     - background view (optional)
     */
    @SuppressLint("ClickableViewAccessibility")
    @JvmStatic
    fun bind(
        applicationScope: CoroutineScope,
        mainImmediateDispatcher: CoroutineDispatcher,
        windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
        view: DeviceEntryIconView,
        viewModel: DeviceEntryIconViewModel,
        fgViewModel: DeviceEntryForegroundViewModel,
        bgViewModel: DeviceEntryBackgroundViewModel,
        falsingManager: FalsingManager,
        vibratorHelper: VibratorHelper,
        msdlPlayer: MSDLPlayer,
        logger: DeviceEntryIconLogger,
        overrideColor: Color? = null,
    ): DisposableHandle {
        val disposables = DisposableHandles()

        val packageInstalled = Utils.isPackageInstalled(
            view.context, "org.evolution.udfps.icons"
        )

        val tunerScope =
            CoroutineScope(
                applicationScope.coroutineContext +
                    SupervisorJob(applicationScope.coroutineContext[Job])
            )
        disposables += DisposableHandle { tunerScope.cancel() }

        val shouldUseCustomUdfpsIcon: StateFlow<Boolean> = callbackFlow {
            val callback = object : TunerService.Tunable {
                override fun onTuningChanged(key: String, newValue: String?) {
                    if (key == UDFPS_ICON) {
                        trySend(TunerService.parseIntegerSwitch(newValue, false)).isSuccess
                    }
                }
            }
            Dependency.get(TunerService::class.java).addTunable(callback, UDFPS_ICON)

            awaitClose { Dependency.get(TunerService::class.java).removeTunable(callback) }
        }.stateIn(
            scope = tunerScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

        val hideLockIcon =
            callbackFlow<Boolean> {
                    val tunerService = Dependency.get(TunerService::class.java)
                    val callback =
                        object : TunerService.Tunable {
                            override fun onTuningChanged(key: String, newValue: String?) {
                                if (key == LOCKSCREEN_HIDE_LOCK_ICON) {
                                    trySend(TunerService.parseIntegerSwitch(newValue, false))
                                }
                            }
                        }
                    tunerService.addTunable(callback, LOCKSCREEN_HIDE_LOCK_ICON)
                    awaitClose { tunerService.removeTunable(callback) }
                }
                .distinctUntilChanged()
                .shareIn(
                    tunerScope,
                    SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
                    replay = 1,
                )

        val isLockIconHidden =
            combine(viewModel.iconType, hideLockIcon) { type, hide ->
                    hide &&
                        (type == DeviceEntryIconView.IconType.LOCK ||
                            type == DeviceEntryIconView.IconType.UNLOCK)
                }
                .distinctUntilChanged()

        val isIconVisible =
            combine(viewModel.isVisible, isLockIconHidden) { visible, hidden -> visible && !hidden }
        val isLongPressEnabled =
            combine(viewModel.isLongPressEnabled, isLockIconHidden) { enabled, hidden ->
                enabled && !hidden
            }
        val accessibilityState =
            combine(
                viewModel.accessibilityDelegateHint,
                viewModel.isVisible,
                isLockIconHidden,
            ) { hint, visible, hidden ->
                val effectiveHint =
                    if (hidden) DeviceEntryIconView.AccessibilityHintType.NONE else hint
                effectiveHint to (visible && !hidden)
            }
        val foregroundViewModel =
            combine(fgViewModel.viewModel, hideLockIcon) { model, hide ->
                if (
                    hide &&
                        (model.type == DeviceEntryIconView.IconType.LOCK ||
                            model.type == DeviceEntryIconView.IconType.UNLOCK)
                ) {
                    model.copy(type = DeviceEntryIconView.IconType.NONE)
                } else {
                    model
                }
            }

        val touchHandlingView = view.touchHandlingView
        val fgIconView = view.iconView
        val bgView = view.bgView
        touchHandlingView.listener =
            object : TouchHandlingView.Listener {
                override fun onLongPressDetected(view: View, x: Int, y: Int) {
                    if (falsingManager.isFalseLongTap(FalsingManager.LOW_PENALTY)) {
                        logger.d(
                            "Long press rejected because it is not a11yAction and it is" +
                                "a falseLongTap"
                        )
                        return
                    }
                    if (!Flags.msdlFeedback()) {
                        vibratorHelper.performHapticFeedback(view, HapticFeedbackConstants.CONFIRM)
                    }
                    applicationScope.launch {
                        view.clearFocus()
                        view.clearAccessibilityFocus()
                        viewModel.onUserInteraction()
                    }
                }
            }
        val layoutChangeListener =
            View.OnLayoutChangeListener {
                v,
                left,
                top,
                right,
                bottom,
                oldLeft,
                oldTop,
                oldRight,
                oldBottom ->
                val width = right - left
                val height = bottom - top
                if (height <= 0 || width <= 0) {
                    return@OnLayoutChangeListener
                }
                if (height == oldBottom - oldTop && width == oldRight - oldLeft) {
                    return@OnLayoutChangeListener
                }
                v?.background?.let {
                    if (it is BackgroundBlurDrawable) {
                        it.setCornerRadius(min(height, width).toFloat() / 2f)
                    }
                }
            }

        disposables +=
            view.repeatWhenAttached(mainImmediateDispatcher) {
                repeatOnLifecycle(Lifecycle.State.CREATED) {
                    launch("$TAG#viewModel.useBackgroundProtection") {
                        viewModel.useBackgroundProtection.collect { useBackgroundProtection ->
                            if (shouldUseCustomUdfpsIcon.value && packageInstalled) {
                                bgView.visibility = View.GONE
                            } else {
                                bgView.visibility = if (useBackgroundProtection) View.VISIBLE else View.GONE
                            }
                        }
                    }
                    launch("$TAG#shouldUseCustomUdfpsIcon") {
                        shouldUseCustomUdfpsIcon.collect { useCustomIcon ->
                            if (useCustomIcon && packageInstalled) {
                                bgView.visibility = View.GONE
                            } else {
                                bgView.visibility = if (viewModel.useBackgroundProtection.value) View.VISIBLE else View.GONE
                            }
                        }
                    }
                    launch("$TAG#viewModel.burnInOffsets") {
                        viewModel.burnInOffsets.collect { burnInOffsets ->
                            view.translationX = burnInOffsets.x.toFloat()
                            view.translationY = burnInOffsets.y.toFloat()
                            view.aodFpDrawable.progress = burnInOffsets.progress
                        }
                    }

                    launch("$TAG#viewModel.deviceEntryViewAlpha") {
                        viewModel.deviceEntryViewAlpha.collect { alpha -> view.alpha = alpha }
                    }
                }
            }

        disposables +=
            view.repeatWhenAttached {
                // Repeat on CREATED so that the view will always observe the entire
                // GONE => AOD transition (even though the view may not be visible until the middle
                // of the transition.
                repeatOnLifecycle(Lifecycle.State.CREATED) {
                    launch("$TAG#viewModel.isVisible") {
                        isIconVisible.collect { isVisible ->
                            logger.logDeviceEntryIconIsClickable(isVisible)
                            touchHandlingView.isInvisible = !isVisible
                        }
                    }
                    launch("$TAG#viewModel.isLongPressEnabled") {
                        isLongPressEnabled.collect { isEnabled ->
                            logger.logDeviceEntryIconIsLongPressEnabled(isEnabled)
                            touchHandlingView.setLongPressHandlingEnabled(isEnabled)
                        }
                    }
                    launch("$TAG#viewModel.isUdfpsSupported") {
                        viewModel.isUdfpsSupported.collect { udfpsSupported ->
                            touchHandlingView.longPressDuration =
                                if (udfpsSupported) {
                                    {
                                        view.resources
                                            .getInteger(
                                                R.integer.config_udfpsDeviceEntryIconLongPress
                                            )
                                            .toLong()
                                    }
                                } else {
                                    {
                                        view.resources
                                            .getInteger(R.integer.config_lockIconLongPress)
                                            .toLong()
                                    }
                                }
                        }
                    }
                    launch("$TAG#viewModel.accessibilityDelegateHint") {
                        accessibilityState.collect { (hint, isVisible) ->
                            view.accessibilityHintType = hint
                            if (hint != DeviceEntryIconView.AccessibilityHintType.NONE) {
                                view.setOnClickListener {
                                    if (Flags.msdlFeedback()) {
                                        val token =
                                            if (
                                                hint ==
                                                    DeviceEntryIconView.AccessibilityHintType.ENTER
                                            ) {
                                                MSDLToken.UNLOCK
                                            } else {
                                                MSDLToken.LONG_PRESS
                                            }
                                        msdlPlayer.playToken(token)
                                    } else {
                                        vibratorHelper.performHapticFeedback(
                                            view,
                                            HapticFeedbackConstants.CONFIRM,
                                        )
                                    }
                                    applicationScope.launch {
                                        view.clearFocus()
                                        view.clearAccessibilityFocus()
                                        viewModel.onUserInteraction()
                                    }
                                }
                            } else {
                                view.setOnClickListener(null)
                            }
                            view.isClickable = isVisible
                        }
                    }

                    if (Flags.msdlFeedback()) {
                        launch("$TAG#viewModel.isPrimaryBouncerShowing") {
                            viewModel.deviceDidNotEnterFromDeviceEntryIcon.collect {
                                // If we did not enter from the icon, we did not play device entry
                                // haptics. Therefore, we play the token for long-press instead.
                                msdlPlayer.playToken(MSDLToken.LONG_PRESS)
                            }
                        }
                    }
                }
            }

        disposables +=
            fgIconView.repeatWhenAttached {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    // Start with an empty state
                    logger.d("Initializing device entry fgIconView")
                    fgIconView.setImageState(StateSet.NOTHING, /* merge */ false)
                    launch("$TAG#fpIconView.viewModel") {
                        foregroundViewModel.collect { viewModel ->
                            logger.logUpdateDeviceEntryIconImageState(viewModel)
                            fgIconView.setImageState(
                                view.getIconState(viewModel.type, viewModel.useAodVariant),
                                /* merge */ false,
                            )
                            fgIconView.contentDescription =
                                if (viewModel.type.contentDescriptionResId != -1) {
                                    fgIconView.resources.getString(
                                        viewModel.type.contentDescriptionResId
                                    )
                                } else {
                                    null
                                }
                            fgIconView.imageTintList =
                                ColorStateList.valueOf(overrideColor?.toArgb() ?: viewModel.tint)
                            if (fgIconView.drawable.current !is UdfpsIconDrawable) {
                                fgIconView.setPadding(
                                    viewModel.padding,
                                    viewModel.padding,
                                    viewModel.padding,
                                    viewModel.padding
                                )
                            } else {
                                fgIconView.setPadding(0, 0, 0, 0)
                            }
                            // Invalidate, just in case the padding changes just after icon changes
                            fgIconView.invalidate()
                        }
                    }
                }
            }

        disposables +=
            bgView.repeatWhenAttached(mainImmediateDispatcher) {
                repeatOnLifecycle(Lifecycle.State.CREATED) {
                    launch("$TAG#bgViewModel.alpha") {
                        bgViewModel.alpha.collect { alpha -> bgView.alpha = alpha }
                    }

                    launch("$TAG#bgViewModel.color") {
                        combine(
                                bgViewModel.color,
                                ShadeGlassState.changes(bgView.context),
                                windowRootViewBlurInteractor.isBlurCurrentlySupported,
                                CosFeatures.state(bgView.context, CosFeature.LockscreenGlass),
                            ) { color, glass, blur, cos ->
                                val blurs = blur && isLockscreenBlurEnabled()
                                val onCosGlass = cos && blurs
                                // The ColorOS glass has an edge of its own.
                                val onGlass = glass && blurs && !cos
                                // A new one each time, as the look of the rim may have changed.
                                bgView.foreground =
                                    if (onGlass) GlassRimDrawable(bgView.context) else null
                                when {
                                    onCosGlass -> Color.Transparent.toArgb()
                                    onGlass && color != 0 -> LockscreenGlass.surface(bgView.context)
                                    else -> color
                                }
                            }
                            .collect { color ->
                                if (!shouldUseCustomUdfpsIcon.value || !packageInstalled) {
                                    bgView.imageTintList = ColorStateList.valueOf(color)
                                } else {
                                    bgView.imageTintList = null
                                }
                            }
                    }

                    if (isLockscreenBlurEnabled()) {
                        bgView.background =
                            bgView.viewRootImpl.createBackgroundBlurDrawable().apply {
                                setBlurRadius(
                                    bgView.context.resources.getDimensionPixelOffset(
                                        R.dimen.fingerprint_icon_blur_radius
                                    )
                                )
                                // Alpha blending doesn't work correctly with the default.
                                // Seems like the default mode is revealing content behind
                                // and without a fully opaque blur surface, it's not fading
                                // out blur correctly transitioning to for example bouncer.
                                setXfermode(null)
                                // The layout listener only runs when the size changes. If the view
                                // already has its size, the blur would stay a square.
                                setCornerRadius(min(bgView.width, bgView.height) / 2f)
                                setVisible(false, false)
                            }
                        bgView.addOnLayoutChangeListener(layoutChangeListener)
                        // The blur region only knows the drawable's own alpha: follow the alpha
                        // the icon is really drawn with (keyguard root fade on unlock, shade
                        // drag) so the blur does not outlive the icon.
                        val blurAlphaSync =
                            BackgroundBlurAlphaSync(bgView) {
                                    bgView.background as? BackgroundBlurDrawable
                                }
                                .start()
                        bgView.doOnDetach {
                            bgView.removeOnLayoutChangeListener(layoutChangeListener)
                            blurAlphaSync.dispose()
                        }

                        launch("$TAG#glassBlurRadius") {
                            val radius =
                                bgView.resources.getDimensionPixelOffset(
                                    R.dimen.fingerprint_icon_blur_radius
                                )
                            ShadeGlassState.changes(bgView.context).collect { glass ->
                                (bgView.background as? BackgroundBlurDrawable)?.setBlurRadius(
                                    if (glass) LockscreenGlass.blurRadius(radius) else radius
                                )
                            }
                        }

                        launch("$TAG#windowRootViewBlurInteractor.isBlurCurrentlySupported") {
                            windowRootViewBlurInteractor.isBlurCurrentlySupported.collect {
                                isSupported ->
                                bgView.background?.setVisible(isSupported, false)
                            }
                        }

                        launch("$TAG#bgViewModel.blurDrawableAlpha") {
                            bgViewModel.blurDrawableAlpha.collect { blurDrawableAlpha ->
                                val needsToRefresh =
                                    blurDrawableAlpha > 0 && bgView.background?.alpha == 0
                                bgView.background?.alpha = (255 * blurDrawableAlpha).toInt()
                                if (needsToRefresh) {
                                    // Force setting bounds so that BackgroundBlurDrawable to
                                    // retrieve the view position and triggers its internal
                                    // position update listener to get the render node bounds
                                    // to send to SF. Without this, the position update
                                    // listener stops listening when alpha is set to 0.
                                    // Without any redraw that involves a position update,
                                    // (view.invalidate() doesn't work), the internal bounds
                                    // don't get updated.
                                    bgView.background?.setBounds(
                                        0,
                                        0,
                                        bgView.width,
                                        bgView.height,
                                    )
                                }
                            }
                        }
                    }
                }
            }

        return disposables
    }
}
