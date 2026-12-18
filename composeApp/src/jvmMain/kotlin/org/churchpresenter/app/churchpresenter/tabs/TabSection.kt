package org.churchpresenter.app.churchpresenter.tabs

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.churchpresenter.app.churchpresenter.composables.LabeledTab
import org.churchpresenter.app.churchpresenter.composables.LabeledTabIndicator
import org.churchpresenter.app.churchpresenter.composables.labeledTabMinWidth
import org.churchpresenter.app.churchpresenter.composables.TabStripBackArrow
import org.churchpresenter.app.churchpresenter.composables.TabStripForwardArrow
import org.churchpresenter.app.churchpresenter.dropIndexFor
import org.churchpresenter.app.churchpresenter.moved
import org.churchpresenter.app.churchpresenter.tileShift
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
    // The tab being dragged, how far the pointer has pulled it, and the slot width the gap math
    // works in (the dragged tab's own width, so a gap opens by exactly one slot).
    var dragging by remember { mutableStateOf<Tabs?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    var stridePx by remember { mutableStateOf(0f) }
    // The selected tab by identity, so its highlight follows it through a drag (the index that
    // drives the indicator only settles once the new order is committed).
    val selectedTab = visibleTabs.getOrNull(selectedTabIndex)
    val draggedIndex = dragging?.let { reorder.indexOf(it) } ?: -1
    val dropIndex = dropIndexFor(draggedIndex, dragOffset, stridePx, reorder.lastIndex)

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
                val isDragged = tab == dragging
                // Keyed by identity, not position: a reorder must carry the dragged tab's node
                // (and its running pointerInput) to its new slot, or the gesture restarts.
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
                            // Long-press drag reorders the strip: the dragged tab follows the
                            // pointer and the tabs between it and the drop point slide aside to
                            // open a gap. Short press still selects; a flick without the long
                            // press still scrolls the strip.
                            .zIndex(if (isDragged) 1f else 0f)
                            .graphicsLayer {
                                translationX = tileShift(index, draggedIndex, dropIndex, dragOffset, stridePx)
                                val lift = if (isDragged) 1.04f else 1f
                                scaleX = lift
                                scaleY = lift
                            }
                            .pointerInput(tab) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragging = tab
                                        dragOffset = 0f
                                        stridePx = size.width.toFloat()
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.x
                                    },
                                    onDragEnd = {
                                        val from = reorder.indexOf(tab)
                                        val to = dropIndexFor(from, dragOffset, stridePx, reorder.lastIndex)
                                        if (to != from) onReorderTabs(reorder.moved(from, to))
                                        dragging = null
                                        dragOffset = 0f
                                        stridePx = 0f
                                    },
                                    onDragCancel = {
                                        dragging = null
                                        dragOffset = 0f
                                        stridePx = 0f
                                    },
                                )
                            }
                            // Right-click the title to nudge the tab one slot toward the front:
                            // the drag is for the big moves, this is the precise step.
                            .pointerInput(tab) {
                                awaitEachGesture {
                                    val event = awaitPointerEvent()
                                    if (event.buttons.isSecondaryPressed) {
                                        val idx = reorder.indexOf(tab)
                                        if (idx > 0) onReorderTabs(reorder.moved(idx, idx - 1))
                                    }
                                }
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
