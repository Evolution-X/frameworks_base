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

package com.android.systemui.statusbar.quickactions.media.ui.viewmodel

import android.content.Context
import com.android.systemui.Flags
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.media.domain.interactor.MediaControlChipInteractor
import com.android.systemui.statusbar.quickactions.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.quickactions.shared.model.ChipIcon
import com.android.systemui.statusbar.quickactions.shared.model.PopupChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipStyle
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionChipViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/**
 * [QuickActionChipViewModel] for a media control chip in the status bar. This view model is
 * responsible for converting the [MediaControlChipModel] to a [QuickActionChipModel] that can be
 * used to display a media control chip.
 */
class MediaControlChipViewModel
@AssistedInject
constructor(
    @Application private val applicationContext: Context,
    mediaControlChipInteractor: MediaControlChipInteractor,
    private val popupViewModelFactory: MediaControlPopupViewModel.Factory,
) : QuickActionChipViewModel, HydratedActivatable() {

    /**
     * A snapshot [State] of the current [QuickActionChipModel]. This emits a new
     * [QuickActionChipModel] whenever the underlying [MediaControlChipModel] changes.
     */
    override val chip: QuickActionChipModel by
        mediaControlChipInteractor.mediaControlChipModel
            .distinctUntilChanged { old, new ->
                if (old == null && new == null) return@distinctUntilChanged true
                if (old == null || new == null) return@distinctUntilChanged false
                val oldHasAction = old.playOrPause != null
                val newHasAction = new.playOrPause != null
                old.instanceId == new.instanceId &&
                    old.appName == new.appName &&
                    old.songName?.toString() == new.songName?.toString() &&
                    oldHasAction == newHasAction &&
                    old.playOrPause?.contentDescription?.toString() ==
                        new.playOrPause?.contentDescription?.toString()
            }
            // TODO(b/519016760): Remove this temporary debounce fix once the underlying media
            // session flashing is resolved.
            .transformLatest { model ->
                if (model == null) {
                    delay(HIDE_DEBOUNCE_DELAY_MS)
                }
                emit(model)
            }
            .map { model -> toPopupChipModel(model) }
            .hydratedStateOf(
                initialValue = QuickActionChipModel.Hidden(QuickActionChipId.MediaControl)
            )

    private fun toPopupChipModel(model: MediaControlChipModel?): QuickActionChipModel {
        if (model == null || model.songName.isNullOrEmpty()) {
            return QuickActionChipModel.Hidden(QuickActionChipId.MediaControl)
        }

        val useUpdatedMediaChip = Flags.updatedMediaChip()
        val songTitle = normalizeSongTitle(model.songName.toString(), model.artistName?.toString())

        return if (useUpdatedMediaChip) {
            QuickActionChipModel.PopupChip(
                chipId = QuickActionChipId.MediaControl,
                icons = listOf(model.getDefaultIcon()),
                chipContent = PopupChipContent.Text(songTitle),
                style = QuickActionChipStyle.DynamicHover,
                popupViewModelFactory = popupViewModelFactory,
                hoverIcons = listOf(model.createIcon()),
            )
        } else {
            QuickActionChipModel.PopupChip(
                chipId = QuickActionChipId.MediaControl,
                icons = listOf(model.createIcon()),
                chipContent = PopupChipContent.Text(songTitle),
                popupViewModelFactory = popupViewModelFactory,
            )
        }
    }

    private fun MediaControlChipModel.createIcon(): ChipIcon {
        val playOrPause = playOrPause ?: return getDefaultIcon()
        val icon = playOrPause.icon ?: return getDefaultIcon()
        val action = playOrPause.action ?: return getDefaultIcon()

        val contentDescription =
            ContentDescription.Loaded(description = playOrPause.contentDescription.toString())

        val artworkOrAppIcon =
            when (this) {
                is MediaControlChipModel.Legacy -> {
                    (artworkIcon ?: appIcon)?.loadDrawable(applicationContext)?.let {
                        Icon.Loaded(drawable = it, contentDescription = contentDescription)
                    }
                }
                is MediaControlChipModel.Compose -> artworkIcon ?: appIcon
            }

        if (artworkOrAppIcon != null) {
            return ChipIcon(
                icon = artworkOrAppIcon,
                onClick = { action.run() },
                isHighlighted = false,
            )
        }

        // Fallback to action icon if no artwork/app icon
        val copyIcon = icon.constantState?.newDrawable()?.mutate() ?: icon
        return ChipIcon(
            icon = Icon.Loaded(drawable = copyIcon, contentDescription = contentDescription),
            onClick = { action.run() },
            isHighlighted = true,
        )
    }

    /** fallback in case [MediaControlChipModel.playOrPause] is incomplete */
    private fun MediaControlChipModel.getDefaultIcon(): ChipIcon {
        val contentDescription = appName?.let { ContentDescription.Loaded(description = it) }

        val defaultIcon =
            when (this) {
                is MediaControlChipModel.Legacy -> {
                    (artworkIcon ?: appIcon)?.loadDrawable(applicationContext)?.let {
                        Icon.Loaded(drawable = it, contentDescription = contentDescription)
                    }
                        ?: Icon.Resource(
                            resId = com.android.internal.R.drawable.ic_audio_media,
                            contentDescription = contentDescription,
                        )
                }

                is MediaControlChipModel.Compose -> artworkIcon ?: appIcon
            }

        return ChipIcon(icon = defaultIcon)
    }

    companion object {
        private const val HIDE_DEBOUNCE_DELAY_MS = 1000L
    }

    @AssistedFactory
    interface Factory {
        fun create(): MediaControlChipViewModel
    }

    private fun normalizeSongTitle(title: String, artist: String?): String {
        if (title.isBlank()) return title
        val separatorRegex = Regex("\\s*[-–—|•]\\s*")
        val parts = title.split(separatorRegex, limit = 2)
        if (parts.size != 2) return title

        val left = parts[0].trim()
        val right = parts[1].trim()
        if (left.isBlank() || right.isBlank()) return title

        val artistKey = artist?.toComparableKey() ?: return title
        val leftKey = left.toComparableKey()
        val rightKey = right.toComparableKey()

        return when {
            leftKey.contains(artistKey) -> right
            rightKey.contains(artistKey) -> left
            else -> title
        }
    }

    private fun String.toComparableKey(): String {
        return lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
