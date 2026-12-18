package org.churchpresenter.bibletab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.churchpresenter.icons.generated.resources.Res as IconRes
import org.churchpresenter.icons.generated.resources.ic_close
import org.churchpresenter.sharedui.composables.FocusLostRescueState
import org.churchpresenter.sharedui.composables.searchKeyboardBannerText
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.close
import org.churchpresenter.strings.generated.resources.tab_focus_lost
import org.churchpresenter.theme.AppShape
import org.churchpresenter.theme.components.KeyIconButton
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The compact "why the keys are standing down" hint that lives in the search row, just before the
 * mode chip, instead of a banner: appearing and disappearing inside the row never shifts the page.
 * Shows focus loss first, then the caret-in-search case; the operator can dismiss it with its ×,
 * which hides it for the rest of the session.
 */
@Composable
internal fun BibleTabScope.BibleSearchHint(
    focusRescue: FocusLostRescueState,
    viewModel: BibleViewModel,
) {
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return

    val (text, onClick) = when {
        focusRescue.bannerVisible ->
            stringResource(Res.string.tab_focus_lost) to { focusRescue.rescue() }
        searchFieldFocused ->
            searchKeyboardBannerText(currentIsPresenting) to { switchSearchLive(viewModel) }
        else -> return
    }
    SearchHintPill(text = text, onClick = onClick, onClose = { dismissed = true })
}

/**
 * The pill form of the hint: compact enough to sit inside the 42dp search field, just before the
 * mode chip, so the operator can dismiss it with the × for the rest of the session.
 *
 * MUST stay non-focusable, for the same reason as [org.churchpresenter.sharedui.composables.FocusHintBanner]:
 * a click that took focus would clear the search box's focus, hiding the hint it explains, which
 * clears focus, which re-shows it.
 */
@Composable
private fun SearchHintPill(
    text: String,
    onClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 30.dp)
            .widthIn(max = 220.dp)
            .focusProperties { canFocus = false },
        shape = AppShape(15.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(start = 10.dp, end = 2.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            KeyIconButton(
                onClick = onClose,
                modifier = Modifier.size(24.dp).focusProperties { canFocus = false },
            ) {
                Icon(
                    painter = painterResource(IconRes.drawable.ic_close),
                    contentDescription = stringResource(Res.string.close),
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
}
