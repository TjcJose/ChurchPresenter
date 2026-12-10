package org.churchpresenter.core.models.bible

/** Manual control for Bible range auto-scroll. AUTO follows settings delay; PLAY_NOW starts immediately. */
enum class BibleScrollOverride { AUTO, PLAY_NOW, PAUSED, TOP, UP, DOWN }

/** What the range auto-scroll is doing right now, reported by the renderer for the control UI. */
enum class BibleScrollPhase { IDLE, WAITING, SCROLLING, PAUSED, ENDED }
