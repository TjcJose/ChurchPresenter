package org.churchpresenter.bibletab

import org.churchpresenter.sharedui.guide.guideTarget
import org.churchpresenter.sharedui.guide.GuideTargets
import org.churchpresenter.sharedui.composables.SearchFieldFocus
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import org.churchpresenter.theme.AppShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.churchpresenter.icons.generated.resources.Res as IconRes
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.bible_search_mode_auto
import org.churchpresenter.strings.generated.resources.customize_group_reference
import org.churchpresenter.strings.generated.resources.bible_search_mode_text
import org.churchpresenter.strings.generated.resources.bible_search_mode_tooltip
import org.churchpresenter.icons.generated.resources.ic_search
import org.churchpresenter.strings.generated.resources.mode
import org.churchpresenter.strings.generated.resources.scope
import org.churchpresenter.strings.generated.resources.search
import org.churchpresenter.theme.components.DropdownSelector
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import org.churchpresenter.theme.elevationPalette
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.Role
import org.churchpresenter.theme.raisedHover
import org.churchpresenter.sharedui.composables.searchBarCard

/**
 * The smart search box, its scope and mode selectors, and the search button.
 *
 * Below 440dp the four cannot share a row, so it stacks into a column — which is why this measures
 * itself rather than being told how wide it is.
 */
/** The square search button that ends the row, in both of its layouts. */
@Composable
private fun SearchSubmitButton(onSubmit: () -> Unit) {
    Box(
        modifier = Modifier.size(42.dp)
            .raisedHover(AppShape(10.dp), elevationPalette().accent, elevationPalette())
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                onSubmit()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(IconRes.drawable.ic_search),
            contentDescription = stringResource(Res.string.search),
            modifier = Modifier.size(16.dp),
            tint = elevationPalette().accent.ink
        )
    }
}

@Composable
internal fun BibleSearchRow(
    searchQuery: String,
    searchPlaceholder: String,
    searchMode: BibleSearchMode,
    scopeOptions: List<String>,
    selectedScope: String,
    modeOptions: List<String>,
    selectedMode: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onCycleSearchMode: () -> Unit,
    onScopeSelected: (Int) -> Unit,
    onModeSelected: (Int) -> Unit,
    searchFocus: SearchFieldFocus = remember { SearchFieldFocus() },
    /** A compact hint drawn inside the field, before the mode chip; see [BibleSearchField.hint]. */
    hint: @Composable () -> Unit = {},
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().searchBarCard()) {
        val searchIsNarrow = maxWidth < 440.dp

        if (searchIsNarrow) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BibleSearchField(
                    value = searchQuery,
                    placeholder = searchPlaceholder,
                    onValueChange = onQueryChange,
                    onClear = onClear,
                    onSubmit = onSubmit,
                    onFocusChanged = onFocusChanged,
                    modeChip = {
                        SearchModeChip(
                            searchMode,
                            onCycleSearchMode,
                            modifier = Modifier.guideTarget(GuideTargets.BIBLE_SEARCH_MODE),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().guideTarget(GuideTargets.BIBLE_SEARCH),
                    focus = searchFocus,
                    hint = hint,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DropdownSelector(
                        label = stringResource(Res.string.scope),
                        items = scopeOptions,
                        selected = selectedScope,
                        onSelectedChange = { newValue ->
                            onScopeSelected(scopeOptions.indexOf(newValue).coerceAtLeast(0))
                        }
                    )
                    DropdownSelector(
                        label = stringResource(Res.string.mode),
                        items = modeOptions,
                        selected = selectedMode,
                        onSelectedChange = { newValue ->
                            onModeSelected(modeOptions.indexOf(newValue).coerceAtLeast(0))
                        }
                    )
                    SearchSubmitButton(onSubmit)
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                BibleSearchField(
                    value = searchQuery,
                    placeholder = searchPlaceholder,
                    onValueChange = onQueryChange,
                    onClear = onClear,
                    onSubmit = onSubmit,
                    onFocusChanged = onFocusChanged,
                    modeChip = {
                        SearchModeChip(
                            searchMode,
                            onCycleSearchMode,
                            modifier = Modifier.guideTarget(GuideTargets.BIBLE_SEARCH_MODE),
                        )
                    },
                    modifier = Modifier.weight(1f).guideTarget(GuideTargets.BIBLE_SEARCH),
                    focus = searchFocus,
                    hint = hint,
                )
                DropdownSelector(
                    label = stringResource(Res.string.scope),
                    items = scopeOptions,
                    selected = selectedScope,
                    onSelectedChange = { newValue ->
                        onScopeSelected(scopeOptions.indexOf(newValue).coerceAtLeast(0))
                    }
                )
                DropdownSelector(
                    label = stringResource(Res.string.mode),
                    items = modeOptions,
                    selected = selectedMode,
                    onSelectedChange = { newValue ->
                        onModeSelected(modeOptions.indexOf(newValue).coerceAtLeast(0))
                    }
                )
                SearchSubmitButton(onSubmit)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchModeChip(searchMode: BibleSearchMode, onCycle: () -> Unit, modifier: Modifier = Modifier) {
    val (label, container, content) = when (searchMode) {
        BibleSearchMode.AUTO -> Triple(
            Res.string.bible_search_mode_auto,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimary
        )
        BibleSearchMode.REFERENCE -> Triple(
            Res.string.customize_group_reference,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.onSecondary
        )
        BibleSearchMode.TEXT -> Triple(
            Res.string.bible_search_mode_text,
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.onTertiary
        )
    }
    TooltipArea(
        tooltip = {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface,
                shape = MaterialTheme.shapes.extraSmall,
                tonalElevation = 4.dp
            ) {
                Text(
                    text = stringResource(Res.string.bible_search_mode_tooltip),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = Alignment.BottomCenter,
            offset = DpOffset(0.dp, 4.dp)
        )
    ) {
        val palette = elevationPalette()
        val fill = if (searchMode == BibleSearchMode.AUTO) palette.accent else palette.tinted(container, content)
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        Box(
            modifier = modifier
                .raisedHover(AppShape(8.dp), fill, palette, pressed = pressed, lift = 2.dp)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onCycle),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.05.sp
                ),
                color = fill.ink,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

/**
 * The quick-pick row under the search box when the typed token names several books: one chip per
 * candidate, numbered so a digit key picks it, with its book name and initials. The highlighted
 * chip is what Enter picks.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BibleBookCandidates(
    candidates: List<Int>,
    books: List<String>,
    highlighted: Int,
    onPick: (Int) -> Unit,
    onHighlight: (Int) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp),
    ) {
        candidates.forEachIndexed { position, bookIndex ->
            val name = books.getOrNull(bookIndex).orEmpty()
            val initials = BibleBookInitials.of(name)
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val active = highlighted == position || hovered
            Row(
                modifier = Modifier
                    .clip(AppShape(8.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) {
                        onHighlight(position)
                        onPick(bookIndex)
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "$position",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                if (initials.isNotEmpty()) {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
