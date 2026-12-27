/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Region
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.UserHandle
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.settingslib.R as SettingsR
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.plugins.VolumeDialogController
import com.android.systemui.res.R
import com.android.systemui.volume.Events
import com.android.systemui.volume.VolumeDialogControllerImpl
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialogPluginScope
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogCallbacksInteractor
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogStateInteractor
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogVisibilityInteractor
import com.android.systemui.volume.dialog.domain.model.VolumeDialogEventModel
import com.android.systemui.volume.dialog.shared.model.VolumeDialogStateModel
import com.android.systemui.volume.dialog.shared.model.VolumeDialogVisibilityModel
import com.android.systemui.volume.domain.interactor.VolumePanelNavigationInteractor
import com.android.systemui.volume.ui.navigation.VolumeNavigator
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import lineageos.providers.LineageSettings

/**
 * Displays the edge-flowing [PlasmaVolumeView] in place of the stock volume dialog when the
 * Plasma volume panel style is selected.
 */
@VolumeDialogPluginScope
class PlasmaVolumeDialogLauncher
@Inject
constructor(
    @Application private val context: Context,
    private val controller: VolumeDialogController,
    private val stateInteractor: VolumeDialogStateInteractor,
    private val callbacksInteractor: VolumeDialogCallbacksInteractor,
    private val visibilityInteractor: VolumeDialogVisibilityInteractor,
    private val volumeNavigator: VolumeNavigator,
    private val volumePanelNavigationInteractor: VolumePanelNavigationInteractor,
) {
    private val icons = HashMap<Int, Drawable?>()

    /** Shows the plasma volume overlay and suspends until it finishes dismissing. */
    suspend fun show() = coroutineScope {
        val initialState =
            withTimeoutOrNull(LOAD_TIMEOUT_MS) {
                stateInteractor.volumeDialogState.first { it.streamModels.isNotEmpty() }
            } ?: stateInteractor.volumeDialogState.first()
        val initialMix = read(initialState) ?: return@coroutineScope

        val windowManager = context.getSystemService(WindowManager::class.java) ?: return@coroutineScope
        var idleSignal = CompletableDeferred<Unit>()
        lateinit var view: PlasmaVolumeView
        view = PlasmaVolumeView(
            context,
            object : PlasmaVolumeView.Listener {
                override fun onLevel(what: PlasmaLoudness, level: Int) {
                    controller.setActiveStream(what.stream, false)
                    controller.setStreamVolume(what.stream, level, false)
                }

                override fun onRinger(mode: Int) {
                    controller.setRingerMode(mode, false)
                    if (mode == AudioManager.RINGER_MODE_NORMAL) {
                        ensureRingAudible()
                    }
                }

                override fun onAppVolumeClicked() {
                    volumeNavigator.openVolumePanel(
                        volumePanelNavigationInteractor.getAppVolumePanelRoute()
                    )
                    visibilityInteractor.dismissDialog(Events.DISMISS_REASON_SETTINGS_CLICKED)
                    Events.writeEvent(Events.EVENT_SETTINGS_CLICK)
                }

                override fun onTouch() {
                    controller.userActivity()
                    visibilityInteractor.resetDismissTimeout()
                }

                override fun onSpace(touchable: Region) {
                    view.rootSurfaceControl?.setTouchableRegion(touchable)
                }

                override fun onDismissRequested(reason: Int) {
                    visibilityInteractor.dismissDialog(reason)
                }

                override fun onIdle() {
                    if (!idleSignal.isCompleted) {
                        idleSignal.complete(Unit)
                    }
                }

                override fun patience(millis: Int): Int {
                    val a11y = context.getSystemService(AccessibilityManager::class.java)
                        ?: return millis
                    return a11y.getRecommendedTimeoutMillis(
                        millis,
                        AccessibilityManager.FLAG_CONTENT_TEXT or
                            AccessibilityManager.FLAG_CONTENT_CONTROLS,
                    )
                }
            },
        )

        var latestMix = initialMix
        lastRingLevel = initialState.streamModels[AudioManager.STREAM_RING]?.level
        view.setAppVolumeVisible(shouldShowAppVolume())
        val params = createWindowParams()
        place(view, params)
        runCatching { windowManager.addView(view, params) }.onFailure { return@coroutineScope }

        val work = launch("[Volume]plasma") {
            launch("state") {
                callbacksInteractor.event
                    .filterIsInstance<VolumeDialogEventModel.StateChanged>()
                    .collect { event ->
                        val next = read(event.state) ?: return@collect
                        latestMix = next
                        lastRingLevel = event.state.states.get(AudioManager.STREAM_RING)?.level
                        view.setAppVolumeVisible(shouldShowAppVolume())
                        view.update(next)
                    }
            }
            launch("show") {
                callbacksInteractor.event
                    .filterIsInstance<VolumeDialogEventModel.ShowRequested>()
                    .collect {
                        if (view.isOut) {
                            view.setAppVolumeVisible(shouldShowAppVolume())
                            view.show(latestMix)
                        }
                    }
            }
            launch("keepAlive") {
                while (isActive) {
                    if (view.isOut && (view.isOpen || view.isTouching)) {
                        visibilityInteractor.resetDismissTimeout()
                    }
                    delay(KEEP_ALIVE_MS)
                }
            }
        }

        try {
            view.show(initialMix)
            awaitHidden(
                view = view,
                latestMixProvider = { latestMix },
                idleSignalProvider = { idleSignal },
                resetIdleSignal = { idleSignal = CompletableDeferred() },
            )
        } finally {
            work.cancel()
            view.vanish()
            if (view.isAttachedToWindow) {
                runCatching { windowManager.removeViewImmediate(view) }
            }
        }
    }

    private suspend fun awaitHidden(
        view: PlasmaVolumeView,
        latestMixProvider: () -> PlasmaLoudness.Mix,
        idleSignalProvider: () -> CompletableDeferred<Unit>,
        resetIdleSignal: () -> Unit,
    ) {
        while (true) {
            val hidden =
                visibilityInteractor.dialogVisibility.first {
                    it !is VolumeDialogVisibilityModel.Visible
                }
            val reason = (hidden as? VolumeDialogVisibilityModel.Dismissed)?.reason
            if (reason == Events.DISMISS_REASON_SCREEN_OFF) {
                view.vanish()
                return
            }
            view.hide()
            if (view.isIdle()) return
            val reopened = withTimeoutOrNull(EXIT_TIMEOUT_MS) {
                val result = CompletableDeferred<Boolean>()
                coroutineScope {
                    val visible = launch("visible") {
                        visibilityInteractor.dialogVisibility.first {
                            it is VolumeDialogVisibilityModel.Visible
                        }
                        result.complete(true)
                    }
                    val idle = launch("idle") {
                        idleSignalProvider().await()
                        result.complete(false)
                    }
                    val value = result.await()
                    visible.cancel()
                    idle.cancel()
                    value
                }
            } ?: false
            if (!reopened) return
            resetIdleSignal()
            view.show(latestMixProvider())
        }
    }

    private fun shouldShowAppVolume(): Boolean {
        val showAppVolume = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.SHOW_APP_VOLUME,
            0,
            UserHandle.USER_CURRENT,
        )
        if (showAppVolume != 1) return false
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return false
        return audioManager.listAppVolumes().any { it.isActive }
    }

    private fun ensureRingAudible() {
        val ringLevel = lastRingLevel ?: return
        if (ringLevel <= 0) {
            controller.setStreamVolume(AudioManager.STREAM_RING, 1, false)
        }
    }

    @Volatile
    private var lastRingLevel: Int? = null

    private fun read(model: VolumeDialogStateModel): PlasmaLoudness.Mix? {
        if (model.streamModels.isEmpty()) return null
        val active = if (model.activeStream < 0) AudioManager.STREAM_MUSIC else model.activeStream
        val streams = ArrayList<Int>(USUAL_STREAMS.size + 1).apply {
            addAll(USUAL_STREAMS)
            if (!contains(active)) add(0, active)
        }
        val all = ArrayList<PlasmaLoudness>()
        var main: PlasmaLoudness? = null
        for (stream in streams) {
            val streamModel = model.streamModels[stream] ?: continue
            val item = readStream(
                stream = stream,
                level = streamModel.level,
                levelMin = streamModel.levelMin,
                levelMax = streamModel.levelMax,
                muted = streamModel.muted,
                remoteLabel = streamModel.remoteLabel,
                routedToBluetooth = streamModel.routedToBluetooth,
            )
            all.add(item)
            if (stream == active) main = item
        }
        return main?.let { PlasmaLoudness.Mix(it, all, model.ringerModeInternal) }
    }

    private fun read(state: VolumeDialogController.State): PlasmaLoudness.Mix? {
        val active = if (state.activeStream < 0) AudioManager.STREAM_MUSIC else state.activeStream
        val streams = ArrayList<Int>(USUAL_STREAMS.size + 1).apply {
            addAll(USUAL_STREAMS)
            if (!contains(active)) add(0, active)
        }
        val all = ArrayList<PlasmaLoudness>()
        var main: PlasmaLoudness? = null
        for (stream in streams) {
            val streamState = state.states.get(stream) ?: continue
            val item = readStream(
                stream = stream,
                level = streamState.level,
                levelMin = streamState.levelMin,
                levelMax = streamState.levelMax,
                muted = streamState.muted,
                remoteLabel = streamState.remoteLabel,
                routedToBluetooth = streamState.routedToBluetooth,
            )
            all.add(item)
            if (stream == active) main = item
        }
        return main?.let { PlasmaLoudness.Mix(it, all, state.ringerModeInternal) }
    }

    private fun readStream(
        stream: Int,
        level: Int,
        levelMin: Int,
        levelMax: Int,
        muted: Boolean,
        remoteLabel: String?,
        routedToBluetooth: Boolean,
    ): PlasmaLoudness {
        val name = when (stream) {
            AudioManager.STREAM_MUSIC -> context.getString(R.string.stream_music)
            AudioManager.STREAM_RING -> context.getString(R.string.stream_ring)
            AudioManager.STREAM_NOTIFICATION -> context.getString(R.string.stream_notification)
            AudioManager.STREAM_ALARM -> context.getString(R.string.stream_alarm)
            AudioManager.STREAM_VOICE_CALL, STREAM_BLUETOOTH_SCO ->
                context.getString(R.string.stream_voice_call)
            AudioManager.STREAM_ACCESSIBILITY -> context.getString(R.string.stream_accessibility)
            STREAM_ASSISTANT -> context.getString(R.string.stream_assistant)
            else ->
                if (stream >= VolumeDialogControllerImpl.DYNAMIC_STREAM_REMOTE_START_INDEX &&
                    !remoteLabel.isNullOrEmpty()
                ) {
                    remoteLabel
                } else {
                    context.getString(R.string.stream_music)
                }
        }
        val iconRes = when (stream) {
            AudioManager.STREAM_MUSIC -> if (routedToBluetooth) R.drawable.ic_volume_media_bt else 0
            AudioManager.STREAM_RING ->
                if (muted) R.drawable.ic_volume_ringer_mute else R.drawable.ic_volume_ringer
            AudioManager.STREAM_NOTIFICATION -> R.drawable.ic_notifications_active
            AudioManager.STREAM_ALARM -> R.drawable.ic_volume_alarm
            AudioManager.STREAM_VOICE_CALL -> R.drawable.ic_phone_expressive
            STREAM_BLUETOOTH_SCO -> R.drawable.ic_volume_bt_sco
            AudioManager.STREAM_ACCESSIBILITY -> R.drawable.ic_volume_accessibility
            else ->
                if (stream >= VolumeDialogControllerImpl.DYNAMIC_STREAM_REMOTE_START_INDEX) {
                    SettingsR.drawable.ic_volume_remote
                } else {
                    0
                }
        }
        val icon = if (iconRes == 0) null else getIcon(iconRes)
        return PlasmaLoudness(
            stream = stream,
            name = name,
            icon = icon,
            level = if (muted) 0 else level,
            least = levelMin,
            most = levelMax,
        )
    }

    private fun getIcon(resId: Int): Drawable? =
        icons.getOrPut(resId) { context.getDrawable(resId)?.mutate() }

    private fun place(view: PlasmaVolumeView, params: WindowManager.LayoutParams) {
        val windowManager = context.getSystemService(WindowManager::class.java) ?: return
        val display = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        val bounds = windowManager.maximumWindowMetrics.bounds
        val cutout = display?.cutout
        val upright = bounds.height() >= bounds.width()
        var right = LineageSettings.Secure.getInt(
            context.contentResolver,
            LineageSettings.Secure.VOLUME_PANEL_ON_LEFT,
            0,
        ) != 1
        if (cutout != null && (if (right) cutout.safeInsetRight else cutout.safeInsetLeft) > 0) {
            right = !right
        }
        params.height = PlasmaVolumeView.heightPx(context)
        params.y = PlasmaVolumeView.topPx(
            context,
            bounds.height(),
            if (upright) PlasmaVolumeView.HEIGHT_FRACTION else 0.5f,
        )
        params.gravity = Gravity.TOP or (if (right) Gravity.RIGHT else Gravity.LEFT)
        view.setSide(if (right) PlasmaVolumeView.Side.RIGHT else PlasmaVolumeView.Side.LEFT)
    }

    private fun createWindowParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            (PlasmaVolumeView.WIDTH_DP * context.resources.displayMetrics.density).roundToInt(),
            0,
            WindowManager.LayoutParams.TYPE_VOLUME_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            privateFlags = privateFlags or WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
            title = "PlasmaVolumeDialog"
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

    private companion object {
        const val LOAD_TIMEOUT_MS = 200L
        const val EXIT_TIMEOUT_MS = 900L
        const val KEEP_ALIVE_MS = 1000L
        const val STREAM_BLUETOOTH_SCO = 6
        const val STREAM_ASSISTANT = 11
        val USUAL_STREAMS = listOf(
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM,
        )
    }
}
