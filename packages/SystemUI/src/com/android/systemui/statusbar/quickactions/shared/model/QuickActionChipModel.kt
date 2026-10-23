/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.shared.model

import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import android.content.Context
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.quickactions.alarm.shared.model.AlarmPopupModel
import com.android.systemui.statusbar.quickactions.charging.shared.model.ChargingPopupModel
import com.android.systemui.statusbar.quickactions.flashlight.shared.model.FlashlightPopupModel
import com.android.systemui.statusbar.quickactions.livescore.shared.model.LiveScoreChipModel
import com.android.systemui.statusbar.quickactions.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.BluetoothBatteryModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupActionModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.SystemEventKind
import com.android.systemui.statusbar.quickactions.popups.ui.viewmodel.StatusBarPopupViewModel
import com.android.systemui.statusbar.quickactions.screenrecord.shared.model.ScreenRecordPopupModel
import com.android.systemui.statusbar.quickactions.stopwatch.shared.model.StopwatchPopupModel
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import com.android.systemui.util.time.SystemClock

/**
 * Ids used to track different types of popup chips. Will be used to ensure only one chip is
 * displaying its popup at a time.
 */
sealed class QuickActionChipId(val value: String) {
    data object MediaControl : QuickActionChipId("MediaControl")

    data object ScreenRecord : QuickActionChipId("ScreenRecord")

    data object LiveScore : QuickActionChipId("LiveScore")

    data object Flashlight : QuickActionChipId("Flashlight")

    data object Stopwatch : QuickActionChipId("Stopwatch")

    data object Alarm : QuickActionChipId("Alarm")

    data object Charging : QuickActionChipId("Charging")

    /** A system event such as a call or a connected device, identified by its event id. */
    data class SystemEvent(val eventId: String) : QuickActionChipId("SystemEvent:$eventId")

    data object AvControlsIndicator : QuickActionChipId("AvControlsIndicator")

    data object ShareScreenPrivacyIndicator : QuickActionChipId("ShareScreenPrivacyIndicator")

    data object AssistantIcon : QuickActionChipId("AssistantIcon")

    data object ImeIndicator : QuickActionChipId("ImeIndicator")

    data object ScreenRecording : QuickActionChipId("ScreenRecording")
}

/**
 * Model for an optionally clickable icon that is displayed on the chip.
 *
 * @param isHighlighted shows a highlighted background around this icon
 * @param tint whether the chip colors the icon; false keeps the colors of an app's own icon
 */
data class ChipIcon(
    val icon: Icon,
    val onClick: (() -> Unit)? = null,
    val isHighlighted: Boolean = false,
    val tint: Boolean = true,
)

/** Content displayed to the right of the popup chip icons */
sealed class ChipContent {
    data class Text(val text: String) : ChipContent()

    data class IconOnly(val icon: Icon) : ChipContent()

    data class Timer(val chronometer: Chronometer, val timeSource: SystemClock) : ChipContent()
}

/** Rich popup contents associated with a status bar chip. */
sealed interface PopupContentModel {
    data object None : PopupContentModel

    data class Media(
        val model: MediaControlChipModel,
        val seekBarStyle: MediaSeekBarStyle = MediaSeekBarStyle.DEFAULT,
        val useRedesignedMedia: Boolean = false,
    ) : PopupContentModel

    data class ScreenRecord(val model: ScreenRecordPopupModel) : PopupContentModel

    data class LiveScore(val model: LiveScoreChipModel) : PopupContentModel

    data class Flashlight(
        val model: FlashlightPopupModel,
        val hapticsViewModelFactory: SliderHapticsViewModel.Factory,
    ) : PopupContentModel

    data class Stopwatch(val model: StopwatchPopupModel) : PopupContentModel

    data class Alarm(val model: AlarmPopupModel) : PopupContentModel

    data class Charging(val model: ChargingPopupModel) : PopupContentModel

    data class SystemEvent(
        val kind: SystemEventKind,
        val title: String,
        val text: String,
        val actions: List<PopupActionModel>,
        val progress: Float? = null,
        /** Whether the progress has no known end, so the bar keeps moving instead of filling. */
        val indeterminate: Boolean = false,
        /** The app's own colour for the card, when the event comes from an app. */
        val accent: Color? = null,
        val icon: Icon? = null,
        val prominentText: String? = null,
        val image: Icon? = null,
        val bluetoothBatteries: List<BluetoothBatteryModel> = emptyList(),
        /** Wall-clock start of a connected call; shows a running timer in the popup. */
        val callStartTimeMs: Long? = null,
        /** Whether this is a call that is still ringing; the island opens its popup for it. */
        val isRinging: Boolean = false,
        /** Package of the app the event stands for, so it steps aside while that app is open. */
        val ownerPackage: String? = null,
        /** The in-call card's buttons, when the call offers them; null keeps the plain popup. */
        val call: CallPopupModel? = null,
        /** Name of the app the event comes from, shown above the title. */
        val appName: String? = null,
        /** Elapsed-realtime end of a running timer; the popup counts down to it. */
        val timerEndElapsedRealtimeMs: Long? = null,
        /** What is left on a paused timer. */
        val timerRemainingMs: Long? = null,
        val timerPaused: Boolean = false,
    ) : PopupContentModel
}

/** The in-call card's buttons; a `null` action means the calling app doesn't offer it. */
data class CallPopupModel(
    val incoming: Boolean,
    val connected: Boolean,
    val photo: Icon?,
    val onAnswer: (() -> Unit)?,
    val onDecline: (() -> Unit)?,
    val onEnd: (() -> Unit)?,
    val speakerOn: Boolean,
    val onSpeaker: (() -> Unit)?,
    val muted: Boolean,
    val onMute: (() -> Unit)?,
    val onOpen: (() -> Unit)?,
)

/** Model for individual status bar quick action chips. */
sealed class QuickActionChipModel {
    abstract val logName: String
    abstract val chipId: QuickActionChipId

    data class Hidden(override val chipId: QuickActionChipId, val shouldAnimate: Boolean = true) :
        QuickActionChipModel() {
        override val logName = "Hidden(id=$chipId, anim=$shouldAnimate)"
    }

    data class LaunchChip(
        override val chipId: QuickActionChipId,
        val chipContent: ChipContent,
        val onClick: (Context?) -> Unit = {},
        val isSelected: Boolean = false,
        val contentDescription: ContentDescription? = null,
    ) : QuickActionChipModel() {
        override val logName = "Launch(id=$chipId, selected=$isSelected)"
    }

    data class PopupChip(
        override val chipId: QuickActionChipId,
        /** Icons shown on the chip when no specific hover behavior. */
        val icons: List<ChipIcon>,
        val chipContent: ChipContent? = null,
        /**
         * Text beside the icon, on the leading side of the camera. Fills the side that the single
         * icon of a utility chip leaves empty.
         */
        val startText: String? = null,
        /** Replaces the content color of a utility chip, e.g. to show the charging state. */
        val contentTint: Color? = null,
        /** Determines the colors used for the chip. Defaults to system themed colors. */
        val colors: ChipColors = ChipColors.SystemTheme,
        val isPopupShown: Boolean = false,
        val togglePopup: (Context, RectF) -> Unit = { _, _ -> },
        val showPopup: () -> Unit = {},
        val hidePopup: () -> Unit = {},
        /** Swipes the chip away until what it shows changes. */
        val hide: () -> Unit = {},
        val contentDescription: ContentDescription? = null,
        val popupViewModelFactory: StatusBarPopupViewModel.Factory? = null,
        val popupContent: PopupContentModel = PopupContentModel.None,
        /**
         * A new value asks the island to open this chip's popup once, for [autoPopupDurationMs],
         * the first time the island shows the chip.
         */
        val autoPopupRequest: Long? = null,
        val autoPopupDurationMs: Long = 0L,
        /** Called when the popup opened by [autoPopupRequest] is up. */
        val onAutoPopupShown: () -> Unit = {},
        /** Called when the popup of this chip opens, however it was opened. */
        val onPopupShown: () -> Unit = {},
        /** Called when the popup of this chip closes. */
        val onPopupHidden: () -> Unit = {},
    ) : QuickActionChipModel() {
        override val logName = "Shown(id=$chipId, toggled=$isPopupShown)"
    }
}

val QuickActionChipModel.PopupChip.chipText: String?
    get() = (chipContent as? ChipContent.Text)?.text

