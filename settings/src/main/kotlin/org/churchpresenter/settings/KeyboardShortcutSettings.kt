package org.churchpresenter.settings

import kotlinx.serialization.Serializable
import org.churchpresenter.core.models.shortcuts.KeyChord

/**
 * The user's keyboard rebindings.
 *
 * **Only what the user changed is stored, never the full table.** Two things follow from that, and
 * both are the reason for it: a release that improves a default reaches everyone who never touched
 * that action, and an action dropped from `ShortcutAction` decodes to an ignored map entry instead
 * of failing the whole settings load.
 *
 * Keyed by `ShortcutAction.name`. An entry mapped to an **empty list** is meaningful — it is the
 * user unbinding the action, which is not the same as having no entry at all.
 */
@Serializable
data class KeyboardShortcutSettings(
    val overrides: Map<String, List<KeyChord>> = emptyMap(),
    /**
     * Opening Bible, Songs or Dictionary puts the caret in its search box, so typing starts a search
     * at once. Not when that tab is already live or was opened from the schedule: the keyboard stays
     * on what is live there, so the step keys keep working.
     */
    val focusSearchOnTabOpen: Boolean = true,
    /**
     * Hand keyboard focus back to the active tab when the operator has been idle: if the window is
     * in front and the tab is active but does not hold focus (the operator clicked the preview panel
     * or the schedule, for instance), then after [refocusIdleSeconds] of no key or mouse input the
     * tab is focused again, so its arrow keys and Go Live key work without clicking first.
     */
    val refocusOnIdle: Boolean = true,
    /** How long the operator can be idle before [refocusOnIdle] re-focuses the active tab. */
    val refocusIdleSeconds: Int = 20,
)
