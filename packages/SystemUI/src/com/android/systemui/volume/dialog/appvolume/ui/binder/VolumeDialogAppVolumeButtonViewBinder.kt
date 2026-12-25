package com.android.systemui.volume.dialog.appvolume.ui.binder

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageButton
import com.android.app.tracing.coroutines.launchInTraced
import com.android.app.tracing.coroutines.launchTraced
import com.android.systemui.res.R
import com.android.systemui.volume.Events
import com.android.systemui.volume.dialog.appvolume.ui.viewmodel.VolumeDialogAppVolumeButtonViewModel
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialogScope
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogExpansionInteractor
import com.android.systemui.volume.dialog.ui.binder.ViewBinder
import com.android.systemui.volume.dialog.ui.viewmodel.VolumeDialogViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.onEach

/** Binds the app volume button view. */
@VolumeDialogScope
class VolumeDialogAppVolumeButtonViewBinder
@Inject
constructor(
    private val viewModel: VolumeDialogAppVolumeButtonViewModel,
    private val dialogViewModel: VolumeDialogViewModel,
    private val expansionInteractor: VolumeDialogExpansionInteractor,
) : ViewBinder {
    override fun CoroutineScope.bind(view: View) {
        // The horizontal dialog has no app volume button.
        val appVolumeButton = view.findViewById<ImageButton>(R.id.app_volume_icon) ?: return

        launchTraced("VDAVBVB#addTouchableBounds") {
            dialogViewModel.addTouchableBounds(appVolumeButton)
        }

        viewModel.isVisible
            .onEach { isVisible ->
                appVolumeButton.visibility =
                    if (isVisible) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
            }
            .launchInTraced("VDAVBVB#isVisible", this)

        // Match the settings button's dynamic Material You primary accent color, unless the volume
        // panel look colors the button like its own buttons.
        if (expansionInteractor.look?.bindAppVolumeButton(appVolumeButton) != true) {
            appVolumeButton.imageTintList =
                ColorStateList.valueOf(
                    appVolumeButton.context.getColor(
                        com.android.internal.R.color.materialColorPrimary
                    )
                )
        }

        appVolumeButton.setOnClickListener {
            viewModel.onButtonClicked()
            Events.writeEvent(Events.EVENT_SETTINGS_CLICK)
        }
    }
}
