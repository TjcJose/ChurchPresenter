package org.churchpresenter.appsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.auto_refocus_idle_seconds
import org.churchpresenter.strings.generated.resources.auto_refocus_idle_seconds_value
import org.churchpresenter.strings.generated.resources.auto_refocus_on_idle
import org.churchpresenter.strings.generated.resources.auto_refocus_on_idle_hint
import org.churchpresenter.theme.AppShape
import org.churchpresenter.theme.components.KeyButton
import org.jetbrains.compose.resources.stringResource

/**
 * The auto-refocus switch and its idle-duration row. Kept in its own file (rather than beside the
 * other General card rows) so the card and the settings file each stay under their size limits.
 */
@Composable
internal fun RefocusIdleSettingsRows(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    GeneralToggleRow(
        label = Res.string.auto_refocus_on_idle,
        hint = stringResource(Res.string.auto_refocus_on_idle_hint),
        checked = settings.keyboardShortcutSettings.refocusOnIdle,
        onCheckedChange = { on ->
            onSettingsChange { s ->
                s.copy(keyboardShortcutSettings = s.keyboardShortcutSettings.copy(refocusOnIdle = on))
            }
        },
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    RefocusIdleSecondsRow(
        seconds = settings.keyboardShortcutSettings.refocusIdleSeconds,
        onSecondsChange = { seconds ->
            onSettingsChange { s ->
                s.copy(keyboardShortcutSettings = s.keyboardShortcutSettings.copy(refocusIdleSeconds = seconds))
            }
        },
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

/** The idle durations [RefocusIdleSecondsRow] cycles through, in seconds. */
private val REFOCUS_IDLE_SECONDS = listOf(10, 20, 30, 60)

/**
 * The idle time before the active tab re-focuses: the label on the left, a button on the right that
 * cycles through [REFOCUS_IDLE_SECONDS] on every press.
 */
@Composable
private fun RefocusIdleSecondsRow(
    seconds: Int,
    onSecondsChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.auto_refocus_idle_seconds),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        KeyButton(
            onClick = {
                val index = REFOCUS_IDLE_SECONDS.indexOf(seconds)
                val next = REFOCUS_IDLE_SECONDS[(index + 1).mod(REFOCUS_IDLE_SECONDS.size)]
                onSecondsChange(next)
            },
            modifier = Modifier.testTag("auto_refocus_idle_seconds_button"),
            shape = AppShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Text(
                text = stringResource(Res.string.auto_refocus_idle_seconds_value, seconds),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}
