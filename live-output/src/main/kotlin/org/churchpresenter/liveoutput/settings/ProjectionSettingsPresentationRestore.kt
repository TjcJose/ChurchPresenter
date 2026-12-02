package org.churchpresenter.liveoutput.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.ProjectionSettings
import org.churchpresenter.sharedui.composables.SettingSwitchRow
import org.churchpresenter.sharedui.composables.SettingsSection
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.presentation
import org.churchpresenter.strings.generated.resources.restore_presentation_on_clear
import org.churchpresenter.strings.generated.resources.restore_presentation_on_clear_hint
import org.jetbrains.compose.resources.stringResource

/** Whether Clear returns to a presentation covered by other content, instead of blanking the display. */
@Composable
internal fun PresentationRestoreSection(
    proj: ProjectionSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    SettingsSection(title = stringResource(Res.string.presentation)) {
        SettingSwitchRow(
            label = Res.string.restore_presentation_on_clear,
            checked = proj.restorePresentationOnClear,
            onCheckedChange = { restore ->
                onSettingsChange { settings ->
                    settings.copy(
                        projectionSettings = settings.projectionSettings.copy(restorePresentationOnClear = restore),
                    )
                }
            },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(Res.string.restore_presentation_on_clear_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}
