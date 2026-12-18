package org.churchpresenter.app.churchpresenter

import org.churchpresenter.sharedui.models.Tabs
import kotlin.math.roundToInt

/**
 * The top bar's tab order: what the operator dragged it to, held apart from the composable that
 * renders it. Like [MainDesktopLogic], these are pure — no Compose, no view models, no I/O.
 */

/** [tabs] ordered by [tabOrder] (by name); a name [tabOrder] never names keeps its place after them. */
internal fun orderTabs(tabs: List<Tabs>, tabOrder: List<String>): List<Tabs> {
    val rank = tabOrder.withIndex().associate { (index, name) -> name to index }
    return tabs.sortedBy { rank[it.name] ?: Int.MAX_VALUE }
}

/**
 * The full tab order (hidden tabs included) after the visible [reordered] tabs were dragged: the
 * reordered tabs in their new order, then every other tab in its previous [currentOrder] order
 * (enum order for one never ordered).
 */
internal fun tabOrderFromVisible(reordered: List<Tabs>, currentOrder: List<String>): List<String> {
    val reorderedNames = reordered.map { it.name }
    val rest = Tabs.entries.map { it.name }.filter { it !in reorderedNames }
    val rank = currentOrder.withIndex().associate { (index, name) -> name to index }
    return reorderedNames + rest.sortedBy { rank[it] ?: Int.MAX_VALUE }
}

/** Where a drag that has pulled the pointer [offset] pixels from [dragged] drops, in slot terms. */
internal fun dropIndexFor(dragged: Int, offset: Float, stridePx: Float, lastIndex: Int): Int {
    if (dragged < 0 || lastIndex < 0 || stridePx <= 0f) return dragged
    return (dragged + (offset / stridePx).roundToInt()).coerceIn(0, lastIndex)
}

/** How far the tab at [index] slides while a drag is in flight, to open a gap at the drop point. */
internal fun tileShift(index: Int, dragged: Int, drop: Int, offset: Float, stridePx: Float): Float = when {
    dragged < 0 -> 0f
    index == dragged -> offset
    dragged < drop && index in (dragged + 1)..drop -> -stridePx
    dragged > drop && index in drop until dragged -> stridePx
    else -> 0f
}

/** [this] with the tab at [from] moved to [to], or [this] unchanged when that is a no-op. */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from == to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
