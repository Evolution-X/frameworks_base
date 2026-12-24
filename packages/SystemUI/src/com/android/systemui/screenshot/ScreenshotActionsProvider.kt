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

package com.android.systemui.screenshot

import android.app.assist.AssistContent
import android.content.Context
import android.net.Uri
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.log.DebugLogger.debugLog
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screenshot.ScreenshotActionsController.Companion.BUTTON_UNINITIALIZED
import com.android.systemui.screenshot.ui.viewmodel.ActionButton
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

typealias ScrollClickCallback = ((Uri) -> Unit)

/**
 * Provides actions for screenshots. This class can be overridden by a vendor-specific SysUI
 * implementation.
 */
interface ScreenshotActionsProvider {
    fun onScrollChipReady(onClick: ScrollClickCallback)

    fun onScrollChipInvalidated(remove: Boolean = false)

    fun setCompletedScreenshot(result: ScreenshotSavedResult)

    /**
     * Provide the AssistContent for the focused task if available, null if the focused task isn't
     * known or didn't return data.
     */
    fun onAssistContent(assistContent: AssistContent?) {}

    interface Factory {
        fun create(
            requestId: UUID,
            request: ScreenshotData,
            actionExecutor: ActionExecutor,
            actionsCallback: ScreenshotActionsController.ActionsCallback,
        ): ScreenshotActionsProvider
    }
}

class DefaultScreenshotActionsProvider
@AssistedInject
constructor(
    private val context: Context,
    actionsFactory: DefaultScreenshotActions.Factory,
    screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
    @param:Application private val applicationScope: CoroutineScope,
    @Assisted val requestId: UUID,
    @Assisted val request: ScreenshotData,
    @Assisted val actionExecutor: ActionExecutor,
    @Assisted val actionsCallback: ScreenshotActionsController.ActionsCallback,
) : ScreenshotActionsProvider {
    private var onScrollClick: ScrollClickCallback? = null
    private var scrollButtonId: Int = BUTTON_UNINITIALIZED
    private var pendingAction: (suspend (ScreenshotSavedResult) -> Unit)? = null
    private var result: ScreenshotSavedResult? = null
    private val actions: DefaultScreenshotActions =
        actionsFactory.create(actionExecutor, request, this::defer)

    val scrollAppearance =
        actions.resolveIds(R.drawable.ic_screenshot_scroll, null, R.string.screenshot_scroll_label)

    private val saveToStorageAppearance =
        actions.resolveIds(
            R.drawable.ic_screenshot_save,
            null,
            R.string.screenshot_save_to_storage_label,
        )

    private val isClipboardOnly: Boolean
        get() =
            Settings.System.getIntForUser(
                context.contentResolver,
                Settings.System.SCREENSHOT_CLIPBOARD_ONLY,
                0,
                UserHandle.USER_CURRENT,
            ) == 1

    init {
        actionsCallback.providePreviewAction(actions.previewAction())
        actionsCallback.provideActionButton(actions.shareButton())
        if (isClipboardOnly) {
            actionsCallback.provideActionButton(
                ActionButton(saveToStorageAppearance) {
                    debugLog(LogConfig.DEBUG_ACTIONS) { "Save to storage tapped" }
                    actionsCallback.saveToStorage()
                }
            )
        } else if (screenCaptureRecordFeaturesInteractor.isLargeScreen) {
            actionsCallback.provideActionButton(actions.copyButton())
        } else {
            // The edit button is intentionally hidden on large-screen devices since the screenshot
            // thumbnail serves the same action.
            actionsCallback.provideActionButton(actions.editButton())
        }

        if (screenCaptureRecordFeaturesInteractor.isLargeScreen) {
            if (actions.hasImageViewer()) {
                // Check if there is an appropriate package to open up the screenshot's directory
                // before showing the open button.
                actionsCallback.provideActionButton(actions.openButton())
            }
        }
        if (!isClipboardOnly) {
            actionsCallback.provideActionButton(actions.deleteButton(applicationScope))
        }

        if (LensScreenshotReceiver.isGSAEnabled(context)) {
            actionsCallback.provideActionButton(actions.lensButton())
        }
    }

    override fun onScrollChipReady(onClick: ScrollClickCallback) {
        onScrollClick = onClick
        if (scrollButtonId == BUTTON_UNINITIALIZED) {
            scrollButtonId =
                actionsCallback.provideActionButton(
                    ActionButton(scrollAppearance) {
                        defer { result -> onScrollClick?.invoke(result.uri) }
                    }
                )
        }
    }

    override fun onScrollChipInvalidated(remove: Boolean) {
        onScrollClick = null
        if (remove && scrollButtonId != BUTTON_UNINITIALIZED) {
            actionsCallback.updateActionButtonVisibility(scrollButtonId, false)
        }
    }

    override fun setCompletedScreenshot(result: ScreenshotSavedResult) {
        if (this.result != null) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Replacing completed screenshot result" }
        }
        this.result = result
        pendingAction?.also { applicationScope.launch { it.invoke(result) } }
        pendingAction = null
    }

    override fun onAssistContent(assistContent: AssistContent?) {
        actions.webUri = assistContent?.webUri
    }

    private fun defer(onResult: suspend (ScreenshotSavedResult) -> Unit) {
        result?.let { applicationScope.launch { onResult.invoke(it) } }
            ?: run { pendingAction = onResult }
    }

    @AssistedFactory
    interface Factory : ScreenshotActionsProvider.Factory {
        override fun create(
            requestId: UUID,
            request: ScreenshotData,
            actionExecutor: ActionExecutor,
            actionsCallback: ScreenshotActionsController.ActionsCallback,
        ): DefaultScreenshotActionsProvider
    }

    companion object {
        private const val TAG = "ScreenshotActionsPrvdr"
    }
}
