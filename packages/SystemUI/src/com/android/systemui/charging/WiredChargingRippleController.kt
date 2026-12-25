/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.systemui.charging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemProperties
import android.view.Surface
import android.view.View
import android.view.WindowManager
import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger
import com.android.settingslib.Utils
import com.android.systemui.charging.dagger.ChargingRippleUiThread
import com.android.systemui.charging.styles.ChargingStyleView
import com.android.systemui.charging.styles.ChargingStyles
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.flags.FeatureFlags
import com.android.systemui.flags.Flags
import com.android.systemui.res.R
import com.android.systemui.statusbar.commandline.Command
import com.android.systemui.statusbar.commandline.CommandRegistry
import com.android.systemui.statusbar.policy.BatteryController
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.surfaceeffects.view.ripple.RippleView
import com.android.systemui.util.time.SystemClock
import java.io.PrintWriter
import javax.inject.Inject
import kotlin.math.min
import kotlin.math.pow

private const val MAX_DEBOUNCE_LEVEL = 3
private const val BASE_DEBOUNCE_TIME = 2000

/**
 * Controls the ripple effect that shows when wired charging begins. The ripple uses the accent
 * color of the current theme.
 */
@SysUISingleton
class WiredChargingRippleController
@Inject
constructor(
    commandRegistry: CommandRegistry,
    private val batteryController: BatteryController,
    private val configurationController: ConfigurationController,
    featureFlags: FeatureFlags,
    private val context: Context,
    private val windowManager: WindowManager,
    private val systemClock: SystemClock,
    private val uiEventLogger: UiEventLogger,
    @ChargingRippleUiThread private val uiHandler: Handler,
    private val rippleViewProvider: RippleViewProvider,
) {
    private var pluggedIn: Boolean = false
    private val rippleEnabled: Boolean =
        featureFlags.isEnabled(Flags.CHARGING_RIPPLE) &&
            !SystemProperties.getBoolean("persist.debug.suppress-charging-ripple", false)
    private var normalizedPortPosX: Float =
        context.resources.getFloat(R.dimen.physical_charger_port_location_normalized_x)
    private var normalizedPortPosY: Float =
        context.resources.getFloat(R.dimen.physical_charger_port_location_normalized_y)
    private val windowLayoutParams =
        WindowManager.LayoutParams().apply {
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.MATCH_PARENT
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            format = PixelFormat.TRANSLUCENT
            type = WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG
            fitInsetsTypes = 0 // Ignore insets from all system bars
            title = "Wired Charging Animation"
            flags =
                (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            setTrustedOverlay()
        }
    private var drawnView: ChargingStyleView? = null
    private var themedView: View? = null
    private var lastTriggerTime: Long? = null
    private var debounceLevel = 0

    private val rippleView: RippleView by lazy {
        assertOnChargingRippleUiThread()
        rippleViewProvider.get()
    }

    init {
        pluggedIn = batteryController.isPluggedIn
        commandRegistry.registerCommand("charging-ripple") { ChargingRippleCommand() }
        updateRippleColor()
    }

    private fun assertOnChargingRippleUiThread() {
        if (ChargingRippleDedicatedWindowThread.isEnabled) {
            check(Looper.myLooper() == uiHandler.looper) {
                "Must be called on ChargingRippleUiThread"
            }
        }
    }

    private fun Handler.postIfNeeded(block: () -> Unit) {
        if (Looper.myLooper() == this.looper) {
            block()
        } else {
            this.post(block)
        }
    }

    fun registerCallbacks() {
        val batteryStateChangeCallback =
            object : BatteryController.BatteryStateChangeCallback {
                override fun onBatteryLevelChanged(
                    level: Int,
                    nowPluggedIn: Boolean,
                    charging: Boolean,
                ) {
                    // Suppresses the ripple when the state change comes from wireless charging or
                    // its dock.
                    if (
                        batteryController.isPluggedInWireless ||
                            batteryController.isChargingSourceDock
                    ) {
                        return
                    }

                    if (!pluggedIn && nowPluggedIn) {
                        startRippleWithDebounce()
                    }
                    pluggedIn = nowPluggedIn
                }
            }
        batteryController.addCallback(batteryStateChangeCallback)

        val configurationChangedListener =
            object : ConfigurationController.ConfigurationListener {
                override fun onUiModeChanged() {
                    updateRippleColor()
                }

                override fun onThemeChanged() {
                    updateRippleColor()
                }

                override fun onConfigChanged(newConfig: Configuration?) {
                    normalizedPortPosX =
                        context.resources.getFloat(
                            R.dimen.physical_charger_port_location_normalized_x
                        )
                    normalizedPortPosY =
                        context.resources.getFloat(
                            R.dimen.physical_charger_port_location_normalized_y
                        )
                }
            }
        configurationController.addCallback(configurationChangedListener)
    }

    // Lazily debounce ripple to avoid triggering ripple constantly (e.g. from flaky chargers).
    internal fun startRippleWithDebounce() {
        val now = systemClock.elapsedRealtime()
        // Debounce wait time = 2 ^ debounce level
        if (
            lastTriggerTime == null ||
                (now - lastTriggerTime!!) > BASE_DEBOUNCE_TIME * (2.0.pow(debounceLevel))
        ) {
            // Not waiting for debounce. Start ripple.
            startRippleOnUiThread()
            debounceLevel = 0
        } else {
            // Still waiting for debounce. Ignore ripple and bump debounce level.
            debounceLevel = min(MAX_DEBOUNCE_LEVEL, debounceLevel + 1)
        }
        lastTriggerTime = now
    }

    @ChargingRippleUiThread
    fun startRipple() {
        assertOnChargingRippleUiThread()
        val style = ChargingStyles.selected(context)
        if (style != ChargingStyles.DEFAULT) {
            val view = ChargingStyles.drawn(context, style)
            if (view != null) {
                startDrawn(view)
                return
            }
        }
        if (context.resources.getBoolean(R.bool.config_useCustomChargingAnim)) {
            startThemed()
            return
        }
        if (rippleView.rippleInProgress() || rippleView.parent != null) {
            // Skip if ripple is still playing, or not playing but already added the parent
            // (which might happen just before the animation starts or right after
            // the animation ends.)
            return
        }
        windowLayoutParams.packageName = context.opPackageName
        rippleView.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewDetachedFromWindow(view: View) {}

                override fun onViewAttachedToWindow(view: View) {
                    layoutRipple()
                    rippleView.startRipple(Runnable { windowManager.removeView(rippleView) })
                    uiEventLogger.log(WiredChargingRippleEvent.CHARGING_RIPPLE_PLAYED)
                    rippleView.removeOnAttachStateChangeListener(this)
                }
            }
        )
        windowManager.addView(rippleView, windowLayoutParams)
    }

    /** The animation of a theme overlay, a series of images or a ring around the level. */
    @ChargingRippleUiThread
    private fun startThemed() {
        if (themedView != null) return
        val mode = context.resources.getInteger(R.integer.config_chargingAnimMode)
        val view: View
        val play: (Runnable) -> Unit
        if (mode == CHARGING_ANIM_MODE_CIRCLE) {
            val circle = AXChargingCircleView(context)
            circle.setBatteryLevel(levelOf(batteryIntent()))
            circle.preloadRes()
            view = circle
            play = { circle.startAnimation(it) }
        } else {
            val frames = AXRippleView(context)
            frames.preloadRes()
            view = frames
            play = { frames.startRipple(it) }
        }
        themedView = view
        windowLayoutParams.packageName = context.opPackageName
        view.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewDetachedFromWindow(v: View) {}

                override fun onViewAttachedToWindow(v: View) {
                    view.removeOnAttachStateChangeListener(this)
                    play(
                        Runnable {
                            // Can be called more than once
                            if (themedView === view) {
                                themedView = null
                                if (view.isAttachedToWindow) windowManager.removeView(view)
                            }
                        }
                    )
                }
            }
        )
        windowManager.addView(view, windowLayoutParams)
        uiEventLogger.log(WiredChargingRippleEvent.CHARGING_RIPPLE_PLAYED)
    }

    private fun batteryIntent(): Intent? =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    private fun levelOf(battery: Intent?): Int =
        (battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0).coerceIn(0, 100)

    @ChargingRippleUiThread
    private fun startDrawn(view: ChargingStyleView) {
        if (drawnView != null) return
        val sticky = batteryIntent()
        view.level = levelOf(sticky)
        describe(view, sticky)
        // The charger often reads low at plug-in, so follow it while the animation plays.
        val updates =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (drawnView === view) describe(view, intent)
                }
            }
        context.registerReceiver(
            updates,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            /* broadcastPermission= */ null,
            if (ChargingRippleDedicatedWindowThread.isEnabled) uiHandler else null,
            Context.RECEIVER_NOT_EXPORTED,
        )
        val port = portPosition()
        view.portX = port.x
        view.portY = port.y
        drawnView = view
        windowLayoutParams.packageName = context.opPackageName
        view.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewDetachedFromWindow(v: View) {}

                override fun onViewAttachedToWindow(v: View) {
                    view.removeOnAttachStateChangeListener(this)
                    view.play {
                        if (drawnView === view) drawnView = null
                        try {
                            context.unregisterReceiver(updates)
                        } catch (_: IllegalArgumentException) {}
                        if (view.isAttachedToWindow) windowManager.removeView(view)
                    }
                }
            }
        )
        windowManager.addView(view, windowLayoutParams)
        uiEventLogger.log(WiredChargingRippleEvent.CHARGING_RIPPLE_PLAYED)
    }

    private fun describe(view: ChargingStyleView, battery: Intent?) {
        view.speed = ChargingStyles.speed(battery)
        view.label = ChargingStyles.label(context, view.speed, ChargingStyles.watts(battery))
    }

    private fun portPosition(): PointF =
        when (context.display?.rotation) {
            Surface.ROTATION_90 -> PointF(normalizedPortPosY, 1 - normalizedPortPosX)
            Surface.ROTATION_180 -> PointF(1 - normalizedPortPosX, 1 - normalizedPortPosY)
            Surface.ROTATION_270 -> PointF(1 - normalizedPortPosY, normalizedPortPosX)
            else -> PointF(normalizedPortPosX, normalizedPortPosY)
        }

    private fun startRippleOnUiThread() {
        if (ChargingRippleDedicatedWindowThread.isEnabled) {
            uiHandler.postIfNeeded { startRipple() }
        } else {
            startRipple()
        }
    }

    @ChargingRippleUiThread
    private fun layoutRipple() {
        val bounds = windowManager.currentWindowMetrics.bounds
        val width = bounds.width()
        val height = bounds.height()
        val maxDiameter = Integer.max(width, height) * 2f
        rippleView.setMaxSize(maxDiameter, maxDiameter)
        when (context.display?.rotation) {
            Surface.ROTATION_0 -> {
                rippleView.setCenter(width * normalizedPortPosX, height * normalizedPortPosY)
            }

            Surface.ROTATION_90 -> {
                rippleView.setCenter(width * normalizedPortPosY, height * (1 - normalizedPortPosX))
            }

            Surface.ROTATION_180 -> {
                rippleView.setCenter(
                    width * (1 - normalizedPortPosX),
                    height * (1 - normalizedPortPosY),
                )
            }

            Surface.ROTATION_270 -> {
                rippleView.setCenter(width * (1 - normalizedPortPosY), height * normalizedPortPosX)
            }
        }
    }

    private fun updateRippleColor() {
        uiHandler.postIfNeeded {
            rippleView.setColor(
                Utils.getColorAttr(context, android.R.attr.colorAccent).defaultColor
            )
        }
    }

    companion object {
        private const val CHARGING_ANIM_MODE_CIRCLE = 1
    }

    inner class ChargingRippleCommand : Command {
        override fun execute(pw: PrintWriter, args: List<String>) {
            startRippleOnUiThread()
        }

        override fun help(pw: PrintWriter) {
            pw.println("Usage: adb shell cmd statusbar charging-ripple")
        }
    }

    enum class WiredChargingRippleEvent(private val _id: Int) : UiEventLogger.UiEventEnum {
        @UiEvent(doc = "Wired charging ripple effect played") CHARGING_RIPPLE_PLAYED(829);

        override fun getId() = _id
    }
}
