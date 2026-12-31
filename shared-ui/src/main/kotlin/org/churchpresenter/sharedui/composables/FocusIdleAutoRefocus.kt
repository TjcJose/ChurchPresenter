package org.churchpresenter.sharedui.composables

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Window-level keyboard/mouse idle tracking behind the focus-lost rescue's auto-refocus. The main
 * window root marks input on every key press (its `onPreviewKeyEvent`) and pointer press or scroll
 * ([Modifier.focusIdleInputHook]); the rescue reads [idleMillis] to decide whether the operator has
 * stopped long enough to hand keyboard focus back to the active tab.
 */
class FocusIdleTracker {
    // Compose state so the rescue observes input without polling and without recomposing the
    // window: nothing in composition reads it, only the rescue's snapshotFlow does.
    internal val lastInputMs = mutableStateOf(System.currentTimeMillis())

    /** Any key press, pointer press or scroll anywhere in the main window. */
    fun markInput() {
        lastInputMs.value = System.currentTimeMillis()
    }

    /** How long since the last input, in millis. */
    fun idleMillis(): Long = System.currentTimeMillis() - lastInputMs.value
}

/**
 * What the focus-lost rescue needs to auto-refocus an idle operator: the window's [tracker] and how
 * long to wait ([timeoutMillis]) after the last input. The main window root provides it as
 * [LocalFocusIdleAutoRefocus]; `null` (the default) leaves the feature off.
 */
class FocusIdleAutoRefocus(
    val tracker: FocusIdleTracker,
    val timeoutMillis: Long,
)

/** The window root's idle auto-refocus configuration; `null` (the default) disables it. */
val LocalFocusIdleAutoRefocus = compositionLocalOf<FocusIdleAutoRefocus?> { null }

/**
 * Root-modifier input hook: records a pointer press or scroll as operator input, so the rescue's
 * idle countdown starts over. Deliberately ignores pointer *moves* — resting the cursor is not an
 * operation. Attach to the main window root, next to its `onPreviewKeyEvent` (which records keys).
 */
fun Modifier.focusIdleInputHook(tracker: FocusIdleTracker): Modifier = pointerInput(tracker) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) {
                tracker.markInput()
            }
        }
    }
}
