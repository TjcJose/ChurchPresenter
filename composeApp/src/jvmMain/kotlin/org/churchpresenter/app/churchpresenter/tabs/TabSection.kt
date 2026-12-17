package org.churchpresenter.app.churchpresenter.tabs

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.churchpresenter.app.churchpresenter.composables.LabeledTab
import org.churchpresenter.app.churchpresenter.composables.LabeledTabIndicator
import org.churchpresenter.app.churchpresenter.composables.labeledTabMinWidth
import org.churchpresenter.app.churchpresenter.composables.TabStripBackArrow
import org.churchpresenter.app.churchpresenter.composables.TabStripForwardArrow
import org.churchpresenter.settings.TabLabelMargin
import org.churchpresenter.settings.TabLabelStyle
import org.jetbrains.compose.resources.stringResource
import org.churchpresenter.sharedui.guide.GuideTargets
import org.churchpresenter.sharedui.guide.guideTarget
import org.churchpresenter.sharedui.models.Tabs
import org.churchpresenter.sharedui.models.labelRes

@Composable
fun TabSection(
    modifier: Modifier = Modifier,
    visibleTabs: List<Tabs> = Tabs.entries,
    selectedTabIndex: Int = 0,
    labelStyle: TabLabelStyle = TabLabelStyle.TEXT,
    labelMargin: TabLabelMargin = TabLabelMargin.NORMAL,
    onTabSelected: (Int) -> Unit,
    onReorderTabs: (List<Tabs>) -> Unit = {},
) {
    val scrollState = remember { ScrollState(0) }
    // The order as the operator drags it, before [onReorderTabs] commits it. Reset when the tabs
    // change from outside (a tab hidden or shown), so a drag never fights a hidden-tab change.
    var reorder by remember(visibleTabs) { mutableStateOf(visibleTabs) }
    var dragDelta by remember { mutableStateOf(0f) }
    // The selected tab by identity, so its highlight follows it through a drag (the index that
    // drives the indicator only settles once the new order is committed).
    val selectedTab = visibleTabs.getOrNull(selectedTabIndex)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabStripBackArrow(scrollState)

        PrimaryScrollableTabRow(
            selectedTabIndex = selectedTabIndex,
            modifier = Modifier.weight(1f),
            scrollState = scrollState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            edgePadding = 0.dp,
            minTabWidth = labeledTabMinWidth(labelStyle, labelMargin),
            indicator = { LabeledTabIndicator(selectedTabIndex) },
            divider = {},
        ) {
            reorder.forEachIndexed { index, tab ->
                val selected = tab == selectedTab
                // Keyed by identity, not position: a swap must carry the dragged tab's node (and
                // its running pointerInput) to its new slot, or the gesture restarts and the drag
                // cancels at the first swap.
                key(tab) {
                    LabeledTab(
                        name = getStringName(tab),
                        icon = tabIcon(tab),
                        selected = selected,
                        labelStyle = labelStyle,
                        labelMargin = labelMargin,
                        onClick = { onTabSelected.invoke(index) },
                        modifier = Modifier
                            .guideTarget(GuideTargets.mainTab(tab))
                            // Long-press drag reorders the strip: past half the tab's width the tab
                            // swaps with its neighbour, and the new order is committed on release.
                            // Short press still selects; a horizontal flick without the long press
                            // still scrolls the strip.
                            .pointerInput(tab) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragDelta = 0f },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragDelta += amount.x
                                        val threshold = (size.width * 0.5f).coerceAtLeast(24f)
                                        var current = reorder.indexOf(tab)
                                        while (dragDelta > threshold && current < reorder.lastIndex) {
                                            reorder = reorder.toMutableList().apply {
                                                add(current + 1, removeAt(current))
                                            }
                                            dragDelta -= threshold
                                            current++
                                        }
                                        while (dragDelta < -threshold && current > 0) {
                                            reorder = reorder.toMutableList().apply {
                                                add(current - 1, removeAt(current))
                                            }
                                            dragDelta += threshold
                                            current--
                                        }
                                    },
                                    onDragEnd = {
                                        dragDelta = 0f
                                        if (reorder != visibleTabs) onReorderTabs(reorder)
                                    },
                                    onDragCancel = { dragDelta = 0f },
                                )
                            },
                        textStyle = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected)
                            MaterialTheme.colorScheme.onSurface
                        else
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f),
                    )
                }
            }
        }

        TabStripForwardArrow(scrollState)
    }
}

@Composable
internal fun getStringName(tabs: Tabs): String = stringResource(tabs.labelRes)

internal fun tabIcon(tab: Tabs): ImageVector = when (tab) {
    Tabs.BIBLE -> Icons.AutoMirrored.Filled.MenuBook
    Tabs.SONGS -> Icons.Filled.MusicNote
    Tabs.HYMN -> Icons.Filled.LibraryMusic
    Tabs.PICTURES -> Icons.Filled.Image
    Tabs.PRESENTATION -> Icons.Filled.Slideshow
    Tabs.MEDIA -> Icons.Filled.Movie
    Tabs.RECORDING -> Icons.Filled.RadioButtonChecked
    Tabs.LOWER_THIRD -> Icons.Filled.Subtitles
    Tabs.ANNOUNCEMENTS -> Icons.Filled.Campaign
    Tabs.CANVAS -> Icons.Filled.Dashboard
    Tabs.QA -> Icons.Filled.QuestionAnswer
    Tabs.STT -> Icons.Filled.Mic
    Tabs.CROSSWORD -> Icons.Filled.GridOn
    Tabs.DICTIONARY -> Icons.Filled.Book
    Tabs.COMPANION_SURFACE -> Icons.Filled.Apps
    Tabs.SIGNAGE -> Icons.Filled.Tv
}
