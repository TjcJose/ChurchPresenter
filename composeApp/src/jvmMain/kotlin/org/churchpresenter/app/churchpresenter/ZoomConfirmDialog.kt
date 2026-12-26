package org.churchpresenter.app.churchpresenter

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.zoom_confirm_apply
import org.churchpresenter.strings.generated.resources.zoom_confirm_cancel
import org.churchpresenter.strings.generated.resources.zoom_confirm_message
import org.churchpresenter.strings.generated.resources.zoom_confirm_title
import org.jetbrains.compose.resources.stringResource

/**
 * Confirms a View → Zoom change before it redraws every window, since that interrupts a recording
 * and blinks the projector. Queued by `stepUiScale`/`actualSizeUiScale`; applied only on Change.
 */
@Composable
internal fun MainWindowScope.ZoomConfirmDialog() {
    val target = root.pendingUiScale ?: return
    AlertDialog(
        onDismissRequest = { root.pendingUiScale = null },
        title = { Text(stringResource(Res.string.zoom_confirm_title)) },
        text = { Text(stringResource(Res.string.zoom_confirm_message)) },
        confirmButton = {
            TextButton(onClick = {
                root.pendingUiScale = null
                applyUiScale(target)
            }) {
                Text(stringResource(Res.string.zoom_confirm_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = { root.pendingUiScale = null }) {
                Text(stringResource(Res.string.zoom_confirm_cancel))
            }
        },
    )
}
