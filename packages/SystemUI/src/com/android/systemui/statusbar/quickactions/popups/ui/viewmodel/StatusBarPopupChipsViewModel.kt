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

package com.android.systemui.statusbar.quickactions.popups.ui.viewmodel

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.shared.system.TaskStackChangeListener
import com.android.systemui.shared.system.TaskStackChangeListeners
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.StatusBarVisibilityInteractor
import com.android.systemui.statusbar.quickactions.alarm.ui.viewmodel.AlarmPopupChipViewModel
import com.android.systemui.statusbar.quickactions.charging.ui.viewmodel.ChargingPopupChipViewModel
import com.android.systemui.statusbar.quickactions.assistant.StatusBarAssistantIcon
import com.android.systemui.statusbar.quickactions.assistant.ui.viewmodel.AssistantIconViewModel
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.AvControlsChipViewModel
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import com.android.systemui.statusbar.quickactions.flashlight.ui.viewmodel.FlashlightPopupChipViewModel
import com.android.systemui.statusbar.quickactions.ime.ui.viewmodel.ImeIndicatorChipViewModel
import com.android.systemui.statusbar.quickactions.liveactivity.ui.viewmodel.LiveActivityPopupChipsViewModel
import com.android.systemui.statusbar.quickactions.livescore.ui.viewmodel.LiveScorePopupChipViewModel
import com.android.systemui.statusbar.quickactions.media.ui.viewmodel.MediaControlChipViewModel
import com.android.systemui.statusbar.quickactions.popups.StatusBarPopupChips
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.LOCKSCREEN
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandFeatureEnabled
import com.android.systemui.statusbar.quickactions.screenrecord.ui.viewmodel.LargeScreenRecordingChipViewModel
import com.android.systemui.statusbar.quickactions.screenrecord.ui.viewmodel.ScreenRecordPopupChipViewModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.SystemEventKind
import com.android.systemui.statusbar.quickactions.shared.model.PopupContentModel
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import com.android.systemui.statusbar.quickactions.sharescreen.ui.viewmodel.ShareScreenPrivacyIndicatorViewModel
import com.android.systemui.statusbar.quickactions.stopwatch.ui.viewmodel.StopwatchPopupChipViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * View model deciding which system process chips to show in the status bar. Emits a list of
 * [QuickActionChipModel]s.
 */
class StatusBarPopupChipsViewModel
@AssistedInject
constructor(
    @Assisted private val displayId: Int,
    @Application private val context: Context,
    private val keyguardTransitionInteractor: KeyguardTransitionInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val quickActionsInteractor: QuickActionsInteractor,
    private val statusBarVisibilityInteractor: StatusBarVisibilityInteractor,
    mediaControlChipFactory: MediaControlChipViewModel.Factory,
    avControlsChipFactory: AvControlsChipViewModel.Factory,
    shareScreenPrivacyIndicatorFactory: ShareScreenPrivacyIndicatorViewModel.Factory,
    assistantIconFactory: AssistantIconViewModel.Factory,
    imeIndicatorChipFactory: ImeIndicatorChipViewModel.Factory,
    largeScreenRecordingChipViewModelFactory: LargeScreenRecordingChipViewModel.Factory,
    screenRecordChipFactory: ScreenRecordPopupChipViewModel.Factory,
    liveScoreChipFactory: LiveScorePopupChipViewModel.Factory,
    flashlightChipFactory: FlashlightPopupChipViewModel.Factory,
    stopwatchChipFactory: StopwatchPopupChipViewModel.Factory,
    alarmChipFactory: AlarmPopupChipViewModel.Factory,
    chargingChipFactory: ChargingPopupChipViewModel.Factory,
    systemEventChipsFactory: SystemEventPopupChipsViewModel.Factory,
    liveActivityChipsFactory: LiveActivityPopupChipsViewModel.Factory,
) : HydratedActivatable() {

    private val mediaControlChip by lazy { mediaControlChipFactory.create() }
    private val avControlsChip by lazy { avControlsChipFactory.create() }
    private val shareScreenPrivacyIndicator by lazy { shareScreenPrivacyIndicatorFactory.create() }
    private val assistantIcon by lazy { assistantIconFactory.create() }
    private val imeIndicatorChip by lazy { imeIndicatorChipFactory.create(displayId) }
    private val largeScreenRecordingChip by lazy {
        largeScreenRecordingChipViewModelFactory.create()
    }
    private val screenRecordChip by lazy { screenRecordChipFactory.create() }
    private val liveScoreChip by lazy { liveScoreChipFactory.create() }
    private val flashlightChip by lazy { flashlightChipFactory.create() }
    private val stopwatchChip by lazy { stopwatchChipFactory.create() }
    private val alarmChip by lazy { alarmChipFactory.create() }
    private val chargingChip by lazy { chargingChipFactory.create() }
    private val systemEventChips by lazy { systemEventChipsFactory.create() }
    private val liveActivityChips by lazy { liveActivityChipsFactory.create() }

    /** Whether this instance drives the lock screen island rather than a status bar one. */
    private var isForLockscreen = false

    /** Makes this the lock screen instance. Call before activation. */
    fun forLockscreen(): StatusBarPopupChipsViewModel = apply { isForLockscreen = true }

    private var isDynamicIslandEnabled by mutableStateOf(readDynamicIslandEnabled())
    private var isLockscreenEnabled by mutableStateOf(readLockscreenEnabled())
    private val dynamicIslandObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                isDynamicIslandEnabled = readDynamicIslandEnabled()
                isLockscreenEnabled = readLockscreenEnabled()
                if (!isDynamicIslandEnabled || (isForLockscreen && !isLockscreenEnabled)) {
                    currentShownPopupChipId = null
                }
            }
        }

    private var isOnLockscreen by mutableStateOf(false)

    /** Package of the top activity, so a chip is not shown over the app it stands for. */
    private var foregroundPackage by mutableStateOf<String?>(null)

    private val taskStackListener =
        object : TaskStackChangeListener {
            override fun onTaskStackChanged() {
                updateForegroundPackage()
            }
        }

    private fun updateForegroundPackage() {
        val top = ActivityManagerWrapper.getInstance().runningTask?.topActivity?.packageName
        if (top != foregroundPackage) {
            foregroundPackage = top
            // Opening or switching apps puts an opened island away.
            currentShownPopupChipId = null
        }
    }

    /**
     * Whether this chip belongs to the app now in the foreground. Like an iOS Live Activity, the
     * media chip steps aside while its own player is open.
     */
    private fun QuickActionChipModel.PopupChip.isOwnedByForegroundApp(): Boolean {
        val open = foregroundPackage ?: return false
        return when (val content = popupContent) {
            is PopupContentModel.Media -> content.model.packageName == open
            is PopupContentModel.SystemEvent -> content.ownerPackage == open
            else -> false
        }
    }

    /** Whether the notification shade or QS is expanding, expanded, or being dragged. */
    private var isShadeVisible by
        mutableStateOf(
            shadeInteractor.isAnyExpanded.value ||
                shadeInteractor.anyExpansion.value > 0f ||
                shadeInteractor.isUserInteracting.value
        )

    /** The ID of the current chip that is currently active, or `null` if no chip is active. */
    private val currentActiveQuickActionId: QuickActionChipId?
        get() = quickActionsInteractor.activePanel?.chipId.takeIf { isShadeWindowOnThisDisplay }

    private var currentShownPopupChipId by mutableStateOf<QuickActionChipId?>(null)

    private val isShadeWindowOnThisDisplay by
        statusBarVisibilityInteractor.isShadeWindowOnThisDisplay.hydratedStateOf(
            traceName = "isShadeWindowOnThisDisplay"
        )

    /** Chips swiped away, with what they showed then; they return once that changes. */
    private val hiddenChips = mutableStateMapOf<QuickActionChipId, Any?>()

    /** What a hidden chip has to change to come back: another song, or another stage of a call. */
    private fun QuickActionChipModel.PopupChip.hideKey(): Any? =
        when (val content = popupContent) {
            is PopupContentModel.Media ->
                listOf(
                    content.model.packageName,
                    content.model.songName?.toString(),
                    content.model.artistName?.toString(),
                )
            is PopupContentModel.SystemEvent ->
                if (content.kind == SystemEventKind.Call) {
                    content.isRinging to (content.callStartTimeMs != null)
                } else {
                    null
                }
            else -> null
        }

    /** Privacy indicators say that a camera or the screen is in use and are never swiped away. */
    private fun QuickActionChipId.isHideable(): Boolean =
        this != QuickActionChipId.AvControlsIndicator &&
            this != QuickActionChipId.ShareScreenPrivacyIndicator

    private val incomingQuickActionChipBundle: QuickActionChipBundle by derivedStateOf {
        QuickActionChipBundle(
            media = mediaControlChip.chip,
            privacy = avControlsChip.chip,
            shareScreen = shareScreenPrivacyIndicator.chip,
            assistant = assistantIcon.chip,
            ime = imeIndicatorChip.chip,
            largeScreenRecording = largeScreenRecordingChip.chip,
            screenRecord = screenRecordChip.chip,
            liveScore = liveScoreChip.chip,
            flashlight = flashlightChip.chip,
            stopwatch = stopwatchChip.chip,
            alarm = alarmChip.chip,
            charging = chargingChip.chip,
        )
    }

    /** The island sits under the shade, so it is hidden only where the shade window is. */
    private val isShadeCoveringIsland: Boolean
        get() = isShadeVisible && isShadeWindowOnThisDisplay

    /** Whether the island this instance drives can be on screen. */
    private val isIslandVisible: Boolean
        get() =
            isDynamicIslandEnabled &&
                !isShadeCoveringIsland &&
                (if (isForLockscreen) isOnLockscreen && isLockscreenEnabled else !isOnLockscreen)

    /**
     * Whether this chip may show over a locked screen. Notification contents, the clipboard and the
     * recent apps stay private until the device is unlocked.
     */
    private fun QuickActionChipModel.PopupChip.isAllowedOnLockscreen(): Boolean {
        val content = popupContent as? PopupContentModel.SystemEvent ?: return true
        return when (content.kind) {
            SystemEventKind.Charging,
            SystemEventKind.Unlock,
            SystemEventKind.Bluetooth,
            SystemEventKind.Hotspot,
            SystemEventKind.Vpn,
            SystemEventKind.Ringer,
            SystemEventKind.Call,
            SystemEventKind.Timer,
            SystemEventKind.Recording,
            SystemEventKind.NowPlaying -> true
            SystemEventKind.Clipboard,
            SystemEventKind.Notification,
            SystemEventKind.Ongoing,
            SystemEventKind.RecentApps,
            SystemEventKind.LiveUpdate -> false
        }
    }

    val shownQuickActionChips: List<QuickActionChipModel> by derivedStateOf {
        if (!isIslandVisible) {
            return@derivedStateOf emptyList()
        }

        val bundle = incomingQuickActionChipBundle
        val candidateChips =
            if (isDynamicIslandEnabled) {
                listOfNotNull(
                    bundle.screenRecord,
                    bundle.liveScore,
                    bundle.flashlight,
                    bundle.stopwatch,
                    bundle.alarm,
                    bundle.media,
                    bundle.charging,
                    // These open panels that belong to the status bar.
                    bundle.privacy.takeIf { StatusBarPopupChips.isEnabled && !isForLockscreen },
                    bundle.shareScreen.takeIf {
                        StatusBarPopupChips.isEnabled && !isForLockscreen
                    },
                ) + systemEventChips.chips + liveChips()
            } else if (StatusBarPopupChips.isEnabled) {
                listOfNotNull(
                    bundle.media,
                    bundle.privacy,
                    bundle.shareScreen,
                    bundle.largeScreenRecording,
                )
            } else {
                // Keep media ticker available even when popup chips modernization is disabled.
                listOfNotNull(bundle.media)
            }

        candidateChips
            .filterIsInstance<QuickActionChipModel.PopupChip>()
            // The top app is behind the lock screen, so no chip steps aside for it there.
            .filter {
                if (isForLockscreen) it.isAllowedOnLockscreen() else !it.isOwnedByForegroundApp()
            }
            .filterNot { chip ->
                chip.chipId in hiddenChips && hiddenChips[chip.chipId] == chip.hideKey()
            }
            .map { chip ->
                val isShown =
                    (chip.chipId == currentActiveQuickActionId) ||
                        (chip.chipId == currentShownPopupChipId)
                chip.copy(
                    isPopupShown = isShown,
                    showPopup = { currentShownPopupChipId = chip.chipId },
                    hidePopup = {
                        if (currentShownPopupChipId == chip.chipId) {
                            currentShownPopupChipId = null
                        }
                        quickActionsInteractor.close()
                    },
                    hide = {
                        if (chip.chipId.isHideable()) {
                            hiddenChips[chip.chipId] = chip.hideKey()
                            if (currentShownPopupChipId == chip.chipId) {
                                currentShownPopupChipId = null
                            }
                            quickActionsInteractor.close()
                        }
                    },
                    togglePopup = { _, anchorBounds ->
                        chip.popupViewModelFactory?.let { factory ->
                            quickActionsInteractor.toggle(
                                QuickActionPanelModel(
                                    chipId = chip.chipId,
                                    anchorBounds = anchorBounds,
                                    panelContentViewModelFactory = factory,
                                )
                            )
                        } ?: run {
                            if (currentShownPopupChipId == chip.chipId) {
                                currentShownPopupChipId = null
                            } else {
                                currentShownPopupChipId = chip.chipId
                            }
                        }
                    },
                )
            } +
            (if (StatusBarPopupChips.isEnabled && !isForLockscreen) {
                listOfNotNull(bundle.assistant, bundle.ime).filter {
                    it !is QuickActionChipModel.Hidden
                }
            } else {
                emptyList()
            })
    }

    /**
     * Opens the charging popup briefly when a charger is connected, then puts it away unless
     * something else has taken over. Skipped while the island is not visible, so a charger
     * connected while it is hidden is not announced later.
     */
    private suspend fun peekChargingOnPlugIn() {
        chargingChip.plugIns.collectLatest {
            if (!isIslandVisible) {
                return@collectLatest
            }
            // The chip is built from the same battery flows and can land just after the event.
            withTimeoutOrNull(CHARGING_PEEK_WAIT_MS) {
                snapshotFlow { incomingQuickActionChipBundle.charging }
                    .first { it is QuickActionChipModel.PopupChip }
            } ?: return@collectLatest
            currentShownPopupChipId = QuickActionChipId.Charging
            delay(CHARGING_PEEK_MS)
            if (currentShownPopupChipId == QuickActionChipId.Charging) {
                currentShownPopupChipId = null
            }
        }
    }

    /**
     * Live Updates, minus the one the stopwatch card already shows: that card has the stopwatch's
     * own controls.
     */
    private fun liveChips(): List<QuickActionChipModel.PopupChip> {
        val stopwatchKey =
            ((incomingQuickActionChipBundle.stopwatch as? QuickActionChipModel.PopupChip)
                    ?.popupContent as? PopupContentModel.Stopwatch)
                ?.model
                ?.notificationKey
                ?: return liveActivityChips.chips
        val stopwatchLiveChipId = QuickActionChipId.SystemEvent("live:$stopwatchKey")
        return liveActivityChips.chips.filterNot { it.chipId == stopwatchLiveChipId }
    }

    /**
     * Opens the popup of a call while it rings and puts it away once the call is picked up, ends or
     * moves on. Like the charging peek it is skipped while the island is not visible, and the
     * popup steps aside on the dialler's own screen through [isOwnedByForegroundApp].
     */
    private suspend fun showRingingCall() {
        var held: QuickActionChipId? = null
        snapshotFlow {
                systemEventChips.chips
                    .firstOrNull { (it.popupContent as? PopupContentModel.SystemEvent)?.isRinging == true }
                    ?.chipId
            }
            .distinctUntilChanged()
            .collect { ringingId ->
                held?.let { if (currentShownPopupChipId == it) currentShownPopupChipId = null }
                held = null
                if (ringingId != null && isIslandVisible) {
                    currentShownPopupChipId = ringingId
                    held = ringingId
                }
            }
    }

    /**
     * Opens the card of a call that is not ringing, such as one placed from the dialler, for a few
     * seconds the first time it shows in the island, even beside other activities. Only chips the
     * island shows count, so nothing opens while it is hidden or on the dialler's own screen, and a
     * popup that is already open is left alone. A ringing call belongs to [showRingingCall] and
     * counts as shown, so answering it does not open its card a second time.
     */
    private suspend fun peekCallOnFirstShow() = coroutineScope {
        val peeked = mutableSetOf<QuickActionChipId>()
        var peekJob: Job? = null
        snapshotFlow {
                val calls =
                    systemEventChips.chips.filter {
                        (it.popupContent as? PopupContentModel.SystemEvent)?.kind ==
                            SystemEventKind.Call
                    }
                CallPeekState(
                    calls = calls.map { it.chipId }.toSet(),
                    ringing =
                        calls
                            .filter {
                                (it.popupContent as? PopupContentModel.SystemEvent)?.isRinging ==
                                    true
                            }
                            .map { it.chipId }
                            .toSet(),
                    shown = shownQuickActionChips.map { it.chipId }.toSet(),
                    popupOpen = currentShownPopupChipId != null,
                )
            }
            .distinctUntilChanged()
            .collect { state ->
                peeked.retainAll(state.calls)
                peeked += state.ringing
                if (state.popupOpen) return@collect
                val call =
                    (state.calls - peeked).firstOrNull { it in state.shown } ?: return@collect
                peeked += call
                currentShownPopupChipId = call
                peekJob?.cancel()
                peekJob = launch {
                    delay(CALL_PEEK_MS)
                    if (currentShownPopupChipId == call) currentShownPopupChipId = null
                }
            }
    }

    /**
     * Opens the popup of an event chip that asks for it, such as an unlock or a notification, for
     * the time it names, the first time the island shows the chip for that request. Like the call
     * peek it only counts chips the island shows, and leaves a popup that is already open alone.
     */
    private suspend fun peekRequestedPopups() = coroutineScope {
        val peeked = mutableMapOf<QuickActionChipId, Long>()
        var peekJob: Job? = null
        snapshotFlow {
                val requests =
                    systemEventChips.chips
                        .filter { it.autoPopupRequest != null }
                        .associate { it.chipId to it.autoPopupRequest!! }
                val shown = shownQuickActionChips.map { it.chipId }.toSet()
                requests.filterKeys { it in shown } to (currentShownPopupChipId != null)
            }
            .distinctUntilChanged()
            .collect { (requests, popupOpen) ->
                peeked.keys.retainAll(requests.keys)
                if (popupOpen) return@collect
                val (id, request) =
                    requests.entries.firstOrNull { peeked[it.key] != it.value } ?: return@collect
                peeked[id] = request
                val chip = systemEventChips.chips.firstOrNull { it.chipId == id } ?: return@collect
                currentShownPopupChipId = id
                chip.onAutoPopupShown()
                peekJob?.cancel()
                peekJob = launch {
                    delay(chip.autoPopupDurationMs)
                    if (currentShownPopupChipId == id) currentShownPopupChipId = null
                }
            }
    }

    /** Tells an event chip that its popup opened or closed, however that came about. */
    private suspend fun notifyPopupLifecycle() {
        var previous: QuickActionChipId? = null
        snapshotFlow { currentShownPopupChipId }
            .distinctUntilChanged()
            .collect { current ->
                val chips = systemEventChips.chips
                chips.firstOrNull { it.chipId == previous }?.onPopupHidden?.invoke()
                chips.firstOrNull { it.chipId == current }?.onPopupShown?.invoke()
                previous = current
            }
    }

    private data class CallPeekState(
        val calls: Set<QuickActionChipId>,
        val ringing: Set<QuickActionChipId>,
        val shown: Set<QuickActionChipId>,
        val popupOpen: Boolean,
    )

    override suspend fun onActivated() {
        coroutineScope {
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(
                    Settings.System.STATUS_BAR_SHOW_DYNAMIC_ISLAND
                ),
                false,
                dynamicIslandObserver,
                UserHandle.USER_ALL,
            )
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(LOCKSCREEN),
                false,
                dynamicIslandObserver,
                UserHandle.USER_ALL,
            )
            dynamicIslandObserver.onChange(false)

            TaskStackChangeListeners.getInstance().registerTaskStackListener(taskStackListener)
            updateForegroundPackage()

            launch {
                keyguardTransitionInteractor.isFinishedIn(KeyguardState.LOCKSCREEN)
                    .collectLatest {
                        // A popup opened on one side of the lock does not carry over.
                        if (isOnLockscreen != it) currentShownPopupChipId = null
                        isOnLockscreen = it
                    }
            }

            launch {
                combine(
                        shadeInteractor.isAnyExpanded,
                        shadeInteractor.anyExpansion,
                        shadeInteractor.isUserInteracting,
                    ) { expanded, expansion, interacting ->
                        // The lock screen itself counts as an expanded panel.
                        (expanded && !isForLockscreen) || expansion > 0f || interacting
                    }
                    .distinctUntilChanged()
                    .collect { visible ->
                        isShadeVisible = visible
                        // Drop an open island popup so it is not left behind once the shade closes.
                        if (visible) currentShownPopupChipId = null
                    }
            }

            launch { avControlsChip.activate() }
            launch { mediaControlChip.activate() }
            launch { shareScreenPrivacyIndicator.activate() }
            launch { largeScreenRecordingChip.activate() }
            launch { screenRecordChip.activate() }
            launch { liveScoreChip.activate() }
            launch { flashlightChip.activate() }
            launch { stopwatchChip.activate() }
            launch { alarmChip.activate() }
            launch { chargingChip.activate() }
            launch { systemEventChips.activate() }
            launch { liveActivityChips.activate() }
            launch { peekChargingOnPlugIn() }
            launch { showRingingCall() }
            launch { peekCallOnFirstShow() }
            launch { peekRequestedPopups() }
            launch { notifyPopupLifecycle() }
            launch {
                // A swiped-away chip comes back once it ends or shows something new.
                snapshotFlow {
                        val bundle = incomingQuickActionChipBundle
                        (listOf(
                                bundle.media,
                                bundle.screenRecord,
                                bundle.liveScore,
                                bundle.flashlight,
                                bundle.stopwatch,
                                bundle.alarm,
                                bundle.charging,
                            ) + systemEventChips.chips + liveChips())
                            .filterIsInstance<QuickActionChipModel.PopupChip>()
                            .associate { it.chipId to it.hideKey() }
                    }
                    .collect { present ->
                        hiddenChips.keys.toList().forEach { id ->
                            if (id !in present || present[id] != hiddenChips[id]) {
                                hiddenChips.remove(id)
                            }
                        }
                    }
            }
            if (StatusBarAssistantIcon.isEnabled) {
                launch { assistantIcon.activate() }
            }
            launch { imeIndicatorChip.activate() }

            launch {
                snapshotFlow {
                        val activeId = currentActiveQuickActionId ?: return@snapshotFlow false
                        val bundle = incomingQuickActionChipBundle

                        bundle.asList.find { it.chipId == activeId } is QuickActionChipModel.Hidden
                    }
                    .filter { isHidden -> isHidden }
                    .collect { quickActionsInteractor.close() }
            }

            launch {
                snapshotFlow {
                        val activeId = currentShownPopupChipId ?: return@snapshotFlow false
                        val bundle = incomingQuickActionChipBundle

                        bundle.asList.find { it.chipId == activeId } is QuickActionChipModel.Hidden
                    }
                    .filter { isHidden -> isHidden }
                    .collect { currentShownPopupChipId = null }
            }

            try {
                awaitCancellation()
            } finally {
                context.contentResolver.unregisterContentObserver(dynamicIslandObserver)
                TaskStackChangeListeners.getInstance().unregisterTaskStackListener(taskStackListener)
            }
        }
    }

    private data class QuickActionChipBundle(
        val media: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.MediaControl),
        val privacy: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.AvControlsIndicator),
        val shareScreen: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ShareScreenPrivacyIndicator),
        val assistant: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.AssistantIcon),
        val ime: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ImeIndicator),
        val largeScreenRecording: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ScreenRecording),
        val screenRecord: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.ScreenRecord),
        val liveScore: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.LiveScore),
        val flashlight: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.Flashlight),
        val stopwatch: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.Stopwatch),
        val alarm: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.Alarm),
        val charging: QuickActionChipModel =
            QuickActionChipModel.Hidden(chipId = QuickActionChipId.Charging),
    ) {
        val asList: List<QuickActionChipModel>
            get() =
                listOf(
                    media,
                    privacy,
                    shareScreen,
                    assistant,
                    ime,
                    largeScreenRecording,
                    screenRecord,
                    liveScore,
                    flashlight,
                    stopwatch,
                    alarm,
                    charging,
                )
    }

    private fun readDynamicIslandEnabled(): Boolean {
        return Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.STATUS_BAR_SHOW_DYNAMIC_ISLAND,
            0,
            UserHandle.USER_CURRENT,
        ) != 0
    }

    private fun readLockscreenEnabled(): Boolean =
        context.contentResolver.readDynamicIslandFeatureEnabled(LOCKSCREEN, defaultValue = false)

    @AssistedFactory
    interface Factory {
        fun create(displayId: Int): StatusBarPopupChipsViewModel
    }

    private companion object {
        const val CHARGING_PEEK_MS = 3_500L
        const val CHARGING_PEEK_WAIT_MS = 1_000L
        const val CALL_PEEK_MS = 5_000L
    }
}
