package org.churchpresenter.sharedui.composables

import org.churchpresenter.sharedui.guide.LocalGuideSession
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Window as AwtWindow
import org.churchpresenter.theme.components.RaisedButton

/** The banner's gap from what is above and below it. */
private val BANNER_GAP = 8.dp
private const val RESCUE_ATTEMPTS = 10
private const val RESCUE_INTERVAL_MS = 100L

/**
 * Creates and drives the focus-lost rescue for one tab. [active] gates the banner and the
 * auto-heal (e.g. false while the tab has no keyboard-navigable content yet). The caller must
 * wire the tab root's `onFocusChanged { state.onFocusChanged(it.hasFocus) }` and render
 * [FocusLostBanner] where the warning should appear.
 */
@Composable
fun rememberFocusLostRescue(
    hostWindow: AwtWindow?,
    focusRequester: FocusRequester,
    active: Boolean = true,
): FocusLostRescueState {
    val scope = rememberCoroutineScope()
    val state = remember(hostWindow, focusRequester) {
        FocusLostRescueState(hostWindow, focusRequester, scope)
    }
    state.active = active
    state.windowFocused = LocalWindowInfo.current.isWindowFocused
    val requester by rememberUpdatedState(focusRequester)
    val guide = LocalGuideSession.current
    // macOS swallows the first click on an inactive window — the rescue banner's onClick
    // never fires from that click. Re-take keyboard focus whenever the window comes back to
    // the foreground with no focus owner inside the tab, so ANY activation click (banner,
    // content, title bar) or Cmd+Tab revives the keys immediately. AWT hands keyboard focus
    // back to the Compose panel asynchronously after activation — a single immediate request
    // is silently dropped (verified hands-on) — so retry briefly until the tab actually owns
    // focus again.
    LaunchedEffect(state.windowFocused) {
        val lost = state.windowFocused && !state.tabHasFocus && state.active
        if (lost && guide?.wickTyping != true) {
            state.restoreAwtFocusOwner()
            repeat(RESCUE_ATTEMPTS) {
                // The click that brought the window back may have been into Wick's text box.
                if (guide?.wickTyping == true) return@LaunchedEffect
                requester.requestFocus()
                delay(RESCUE_INTERVAL_MS)
                if (state.tabHasFocus) return@LaunchedEffect
            }
        }
    }
    // Auto-refocus after idle: if the window is in front, this tab is active but does not hold
    // focus (the operator clicked the preview panel or the schedule), and the operator has not
    // touched the keyboard or mouse for the configured timeout, hand the tab focus back so its
    // arrow keys and Go Live key work without clicking the banner first. Event-driven: the
    // snapshotFlow observes the focus state and the window's last input, so nothing polls, and the
    // `delay` is a single suspension to the end of the idle period — re-armed by the next input's
    // snapshot write.
    val idleAutoRefocus = LocalFocusIdleAutoRefocus.current
    LaunchedEffect(state.windowFocused, state.active, idleAutoRefocus) {
        val auto = idleAutoRefocus ?: return@LaunchedEffect
        snapshotFlow {
            AutoRefocusSnapshot(
                windowFocused = state.windowFocused,
                active = state.active,
                tabHasFocus = state.tabHasFocus,
                wickTyping = guide?.wickTyping == true,
                lastInputMs = auto.tracker.lastInputMs.value,
            )
        }.collect { c ->
            // Each check is its own early return: one compound condition here is complex enough to
            // trip detekt's ComplexCondition, and four single checks read the same.
            if (!c.windowFocused) return@collect
            if (!c.active) return@collect
            if (c.tabHasFocus) return@collect
            if (c.wickTyping) return@collect
            val wait = (auto.timeoutMillis - (System.currentTimeMillis() - c.lastInputMs)).coerceAtLeast(0)
            if (wait > 0) delay(wait)
            // Re-check with fresh state: input during the wait restarts the countdown on the next
            // snapshot emission, and any focus regained — or Wick typing — aborts the refocus.
            if (state.shouldAutoRefocus(auto.tracker.idleMillis(), auto.timeoutMillis) &&
                guide?.wickTyping != true
            ) {
                state.restoreAwtFocusOwner()
                requester.requestFocus()
            }
        }
    }
    return state
}

/** What the idle auto-refocus observes; see the [rememberFocusLostRescue] effect that collects it. */
private data class AutoRefocusSnapshot(
    val windowFocused: Boolean,
    val active: Boolean,
    val tabHasFocus: Boolean,
    val wickTyping: Boolean,
    val lastInputMs: Long,
)

/** The rescue banner. Renders nothing while focus is healthy. */
@Composable
fun FocusLostBanner(
    state: FocusLostRescueState,
    text: String,
    modifier: Modifier = Modifier,
    /** See [FocusHintBanner]. */
    topPadding: Dp = BANNER_GAP,
    /** See [FocusHintBanner]. */
    fillWidth: Boolean = true,
) {
    if (!state.bannerVisible) return
    FocusHintBanner(
        text = text,
        onClick = { state.rescue() },
        modifier = modifier,
        topPadding = topPadding,
        fillWidth = fillWidth,
    )
}

/**
 * The banner itself: a wide, tinted, non-focusable button that says why the keyboard is not
 * responding and takes it back when clicked.
 *
 * Separated from [FocusLostBanner] because the *other* way to lose keyboard control is to still
 * have the caret in a search box, which is not a lost focus at all -- the tab still `hasFocus`,
 * so [FocusLostRescueState.bannerVisible] is false and the rescue has nothing to heal. Same
 * picture, same words, different reason; see SongsTab's search banner.
 */
@Composable
fun FocusHintBanner(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * The gap above the banner. Zero where whatever sits above already ends in a margin of its
     * own -- a tab's top card does -- so the banner is not twice as far from it as from what follows.
     */
    topPadding: Dp = BANNER_GAP,
    /**
     * Whether the banner spans the width it is in. A corner hint floats over a tab's content
     * instead, where a full-width bar would cover the content and the flow would shift.
     */
    fillWidth: Boolean = true,
) {
    RaisedButton(
        onClick = onClick,
        modifier = modifier
            .let { if (fillWidth) it.fillMaxWidth() else it }
            .padding(start = 16.dp, end = 16.dp, top = topPadding, bottom = BANNER_GAP)
            // min-height, not fixed: in narrow panels the text wraps to two lines.
            .heightIn(min = 48.dp)
            // MUST stay non-focusable: a click on a focusable button takes focus, which
            // hides this very banner, which destroys the focused node, which clears focus,
            // which re-shows the banner — an infinite show/hide oscillation (observed live
            // via focus logging).
            .focusProperties { canFocus = false },
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        )
    ) {
        Text(text = text, style = MaterialTheme.typography.titleSmall)
    }
}

/** Root-modifier press hook: heals the AWT window-focus wedge on any press inside the tab
 *  (see [FocusLostRescueState.onPointerPress]). Attach to the same node as the tab's
 *  focusRequester/focusable chain. */
fun Modifier.focusRescuePressHook(state: FocusLostRescueState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press) state.onPointerPress()
        }
    }
}

/** Deepest AWT Canvas under [c] — the Skiko/Compose render surface that must own AWT
 *  keyboard focus for key events to reach Compose at all. */
internal fun findAwtCanvas(c: Component): Component? = when (c) {
    is Canvas -> c
    is Container -> c.components.firstNotNullOfOrNull { findAwtCanvas(it) }
    else -> null
}
