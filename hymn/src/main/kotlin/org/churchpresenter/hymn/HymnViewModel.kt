package org.churchpresenter.hymn

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.churchpresenter.settings.HymnSettings
import org.churchpresenter.settings.utils.Constants
import kotlin.random.Random

/** The volume the bar starts at, matching the Media tab. */
private const val DEFAULT_AUDIO_VOLUME = 1f

/**
 * The Hymn tab's auto-advance play modes: off, repeat the one that just played, loop the favorites
 * in list order, or shuffle the favorites. [NONE] plays one track and stops, as it always did.
 */
enum class HymnPlayMode { NONE, REPEAT_ONE, REPEAT_LIST, SHUFFLE }

/** What the search field's Enter did, so the pane can act on it without knowing the slides. */
enum class HymnSearchEnterAction { NONE, SELECT_FIRST, GO_LIVE }

/**
 * The Hymn tab's state: the scanned library, the search over number and title, the selected hymn,
 * the favorites (persisted by the owner through [onFavoritesChange]), and the audio transport the
 * player bar drives.
 *
 * The scan is a function parameter so a test feeds it a fabricated library without touching the
 * disk ([HymnLibrary.scan] is the production one); the audio player is injected the same way.
 */
@Suppress("TooManyFunctions") // The tab's one state holder: library, search, selection, favorites, play modes and audio.
class HymnViewModel(
    private val audio: HymnAudioPlayer = HymnAudioPlayer(),
    private val library: (HymnSettings) -> List<HymnItem> = HymnLibrary::scan,
    private val random: Random = Random.Default,
) {
    private val all = mutableStateListOf<HymnItem>()

    // Compose state, not a plain field: the pane's first branch tests `hasFolder` alone, so a change
    // here has to invalidate the composition even before anything has been scanned into `all`.
    private var settings by mutableStateOf(HymnSettings())

    var searchQuery by mutableStateOf("")

    /** How [searchQuery] is matched against a hymn: one of [Constants]' CONTAINS / STARTS_WITH / EXACT_MATCH. */
    var filterType: String by mutableStateOf(Constants.CONTAINS)

    var selectedNumber: String? by mutableStateOf(null)

    /**
     * The list's scroll position, held here so it survives a switch away from the tab -- the pane
     * leaves composition on a tab switch, so its own `remember`ed state would otherwise reset the
     * list to the first hymn on return.
     */
    val listState = LazyListState()

    /** The hymn number the list is asked to bring into view, consumed by the pane's scroll effect. */
    var listScrollTarget: String? by mutableStateOf(null)

    /** Incremented when the scanned library changes, so observers can push catalog updates. */
    var catalogVersion by mutableStateOf(0)
        private set

    /** The hymn numbers the operator has favorited, by number. */
    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Whether the list shows favorites only; a play mode also filters the list to favorites. */
    var showFavoritesOnly by mutableStateOf(false)

    /** The auto-advance mode; [HymnPlayMode.REPEAT_LIST] loops the list by default. */
    var playMode by mutableStateOf(HymnPlayMode.REPEAT_LIST)

    /** Called whenever [favorites] changes, so the owner can persist the new set. */
    var onFavoritesChange: ((List<String>) -> Unit)? = null

    /**
     * Called when the audio auto-advances from a finished hymn to a different one, so the owner can
     * close the finished hymn's projection — playback moving on must not leave the previous hymn on
     * screen. Receives the finished hymn's number, so the owner can match it against the deck that
     * is on air. A manual selection (clicking a title) never fires it; only the automatic next-track
     * transition does.
     */
    var onTrackAdvanced: ((String) -> Unit)? = null

    /** The folder a Schedule row asked for, kept until the library has scanned it in. */
    private var pendingFolderPath: String? = null

    /** The track loaded on the player, or null — read by the row buttons and the player bar. */
    var audioState by mutableStateOf<HymnAudioPlayer.Current?>(null)
        private set

    /** Whether the loaded track is sounding right now (as opposed to paused). */
    var audioPlaying by mutableStateOf(false)
        private set

    /** Where the loaded track is, in milliseconds. */
    var audioPosition by mutableStateOf(0L)
        private set

    /** How long the loaded track runs, in milliseconds; 0 until the player reports it. */
    var audioDuration by mutableStateOf(0L)
        private set

    var audioVolume by mutableStateOf(DEFAULT_AUDIO_VOLUME)
        private set

    var audioMuted by mutableStateOf(false)
        private set

    /** The output device the player opens audio on; blank is the system default. */
    private var audioDeviceId: String = ""

    init {
        audio.onFinished = { onAudioFinished() }
    }

    /** The hymns matching [searchQuery] under [filterType] — over number and title, case-insensitively.
     *  The favorites-only filter narrows the list first when [showFavoritesOnly] is on. A play mode
     *  plays whatever this list shows, so it never filters on its own. */
    val hymns: List<HymnItem>
        get() {
            val base = if (showFavoritesOnly) all.filter { it.number in favorites } else all
            val query = searchQuery.trim()
            if (query.isEmpty()) return base
            return base.filter { hymn -> hymn.matches(query, filterType) }
        }

    /** The selected hymn, from the full library so searching never hides the selection. */
    val selectedHymn: HymnItem? get() = all.firstOrNull { it.number == selectedNumber }

    /** The hymn whose track is loaded — what the player bar titles itself with. */
    val audioHymn: HymnItem? get() = all.firstOrNull { it.number == audioState?.hymnNumber }

    /** Whether the images folder is set at all — the tab's "set the folders" empty state. */
    val hasFolder: Boolean get() = settings.imagesDirectory.isNotBlank()

    /** Whether every hymn in the current list is already favorited. */
    val allVisibleAreFavorites: Boolean
        get() = hymns.isNotEmpty() && hymns.all { it.number in favorites }

    fun configure(newSettings: HymnSettings) {
        if (newSettings == settings) return
        settings = newSettings
        rescan()
    }

    /** Replaces the favorites set from persisted settings, without persisting back. */
    fun replaceFavorites(newFavorites: Set<String>) {
        favorites = newFavorites
    }

    fun rescan() {
        val keep = selectedNumber
        all.clear()
        all.addAll(library(settings))
        selectedNumber = keep?.takeIf { number -> all.any { it.number == number } }
        resolvePendingSelection()
        catalogVersion++
    }

    /** All hymns in the scanned library, for catalog feeds. */
    fun allHymns(): List<HymnItem> = all.toList()

    fun select(hymn: HymnItem) {
        selectedNumber = hymn.number
    }

    /**
     * The search field's Enter: with no visible hymn selected, select the first match and ask the
     * list to bring it into view; with one already selected, the operator's second Enter puts it on
     * screen. Nothing to pick returns [HymnSearchEnterAction.NONE].
     */
    fun searchEnter(): HymnSearchEnterAction {
        val results = hymns
        if (results.isEmpty()) return HymnSearchEnterAction.NONE
        val selected = selectedHymn
        val selectedIsVisible = selected != null && results.any { it.number == selected.number }
        if (selectedIsVisible) return HymnSearchEnterAction.GO_LIVE
        val first = results.first()
        selectedNumber = first.number
        listScrollTarget = first.number
        return HymnSearchEnterAction.SELECT_FIRST
    }

    /**
     * Brings the selected hymn back into context after it goes on screen: clears the search and the
     * favorites-only filter so the list shows the whole hymnbook, and asks it to scroll to the hymn.
     */
    fun revealSelectedInFullList() {
        searchQuery = ""
        showFavoritesOnly = false
        listScrollTarget = selectedNumber
    }

    /** The hymn number the list is to scroll to, cleared once the pane has scrolled. */
    fun consumeListScrollTarget() {
        listScrollTarget = null
    }

    /** Adds [hymn] to the favorites, or removes it when it is one — the row heart's toggle. */
    fun toggleFavorite(hymn: HymnItem) {
        favorites = if (hymn.number in favorites) favorites - hymn.number else favorites + hymn.number
        persistFavorites()
    }

    /** Favorites every hymn in the current list, or removes them when they all are — 全选收藏's toggle. */
    fun toggleFavoriteAllVisible() {
        val visible = hymns.map { it.number }.toSet()
        favorites = if (visible.isNotEmpty() && visible.all { it in favorites }) {
            favorites - visible
        } else {
            favorites + visible
        }
        persistFavorites()
    }

    private fun persistFavorites() {
        onFavoritesChange?.invoke(favorites.sorted())
    }

    /**
     * Selects the hymn whose image folder is [path] — the Schedule's way in, from a row the Hymn
     * tab put there. Held until the library knows it, so it lands whether or not the scan has run
     * yet.
     */
    fun selectByFolderPath(path: String) {
        pendingFolderPath = path
        resolvePendingSelection()
    }

    private fun resolvePendingSelection() {
        val path = pendingFolderPath ?: return
        val match = all.firstOrNull { it.imageFolder?.absolutePath == path } ?: return
        selectedNumber = match.number
        pendingFolderPath = null
    }

    /** The folder VLC opens output on; the bar's presses reach it on the next start. */
    fun setAudioOutputDevice(id: String) {
        audioDeviceId = id
    }

    /** The Piano button: selects the hymn and plays its piano track, or pauses/resumes it when it is already on. */
    fun playPiano(hymn: HymnItem) = play(HymnAudioKind.PIANO, hymn)

    /** The Vocal button: selects the hymn and plays its vocal track, or pauses/resumes it when it is already on. */
    fun playVocal(hymn: HymnItem) = play(HymnAudioKind.VOCAL, hymn)

    /** Starts [kind]'s track of [hymn], the way a client's play request names it. */
    fun playAudio(hymn: HymnItem, kind: HymnAudioKind) = play(kind, hymn)

    /** Sets the auto-advance [mode]; pressing the mode that is already on turns it off. */
    fun togglePlayMode(mode: HymnPlayMode) {
        playMode = if (playMode == mode) HymnPlayMode.NONE else mode
    }

    /**
     * The player bar's single mode key: one press advances the mode through the sequence
     * 关 → 单曲循环 → 列表循环 → 随机播放 → 关, so the operator picks a mode with repeated presses
     * and the last press, past 随机播放, turns it back off.
     */
    fun cyclePlayMode() {
        playMode = when (playMode) {
            HymnPlayMode.NONE -> HymnPlayMode.REPEAT_ONE
            HymnPlayMode.REPEAT_ONE -> HymnPlayMode.REPEAT_LIST
            HymnPlayMode.REPEAT_LIST -> HymnPlayMode.SHUFFLE
            HymnPlayMode.SHUFFLE -> HymnPlayMode.NONE
        }
    }

    private fun play(kind: HymnAudioKind, hymn: HymnItem) {
        select(hymn)
        val active = audioState
        if (active != null && active.kind == kind && active.hymnNumber == hymn.number) {
            toggleAudioPlayPause()
            return
        }
        val started = audio.start(kind, hymn, audioVolume, audioDeviceId)
        audioState = started
        audioPlaying = started != null
        audioPosition = 0
        audioDuration = 0
    }

    /** Pauses the loaded track, or resumes it — the row buttons' toggle. */
    fun toggleAudioPlayPause() {
        if (audioState == null) return
        if (audioPlaying) pauseAudio() else playAudio()
    }

    fun playAudio() {
        if (audioState == null || audioPlaying) return
        audio.resume()
        audioPlaying = true
    }

    fun pauseAudio() {
        if (!audioPlaying) return
        audio.pause()
        audioPlaying = false
    }

    fun stopAudio() {
        audio.stop()
        audioState = null
        audioPlaying = false
        audioPosition = 0
        audioDuration = 0
        // Stopping ends the auto-advance session too: the next play starts a fresh one.
        // It resets to the default, which loops the list rather than playing one track and stopping.
        playMode = HymnPlayMode.REPEAT_LIST
    }

    fun seekAudioTo(millis: Long) {
        if (audioState == null) return
        val end = audioDuration.takeIf { it > 0 } ?: millis
        val clamped = millis.coerceIn(0L, end)
        audio.seekTo(clamped)
        audioPosition = clamped
    }

    fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        audioVolume = v
        if (v > 0f && audioMuted) audioMuted = false
        audio.setMute(audioMuted)
        audio.setVolume(v)
    }

    fun toggleAudioMute() {
        audioMuted = !audioMuted
        audio.setMute(audioMuted)
    }

    /** One poll, from the tab: keeps the bar's position, length and playing flag in step with the player. */
    fun syncAudio() {
        if (audioState == null) return
        audioPosition = audio.position()
        val length = audio.duration()
        if (length > 0) audioDuration = length
        audioPlaying = audio.isPlaying()
    }

    // VLC raises this on one of its own threads; the state write is posted to the event thread.
    private fun onAudioFinished() {
        javax.swing.SwingUtilities.invokeLater {
            val finished = audioState
            audioState = null
            audioPlaying = false
            audioPosition = 0
            audioDuration = 0
            if (finished != null) advanceAfter(finished)
        }
    }

    /** Picks and starts the next track under the current [playMode], or stops when there is none. */
    private fun advanceAfter(finished: HymnAudioPlayer.Current) {
        when (playMode) {
            HymnPlayMode.NONE -> Unit
            // Loops the one track that just ended, as long as its kind is still available.
            HymnPlayMode.REPEAT_ONE ->
                all.firstOrNull { it.number == finished.hymnNumber && it.audioFileFor(finished.kind) != null }
                    ?.let { play(finished.kind, it) }
            HymnPlayMode.REPEAT_LIST -> {
                val candidates = playableHymns(finished.kind)
                if (candidates.isEmpty()) return
                val currentIndex = candidates.indexOfFirst { it.number == finished.hymnNumber }
                val nextIndex = if (currentIndex < 0) 0 else (currentIndex + 1) % candidates.size
                val next = candidates[nextIndex]
                // Only a move to a different hymn replaces what the operator was presenting; looping
                // the same one keeps the projection as it is.
                if (next.number != finished.hymnNumber) onTrackAdvanced?.invoke(finished.hymnNumber)
                play(finished.kind, next)
            }
            HymnPlayMode.SHUFFLE -> {
                val candidates = playableHymns(finished.kind)
                if (candidates.isEmpty()) return
                // Avoid an immediate repeat when there is more than one candidate to choose from.
                val pool = if (candidates.size > 1) candidates.filter { it.number != finished.hymnNumber } else candidates
                val next = pool[random.nextInt(pool.size)]
                if (next.number != finished.hymnNumber) onTrackAdvanced?.invoke(finished.hymnNumber)
                play(finished.kind, next)
            }
        }
    }

    /** The hymns the player advances through — the visible list, narrowed to those that can play [kind]. */
    private fun playableHymns(kind: HymnAudioKind): List<HymnItem> =
        hymns.filter { it.audioFileFor(kind) != null }

    fun dispose() {
        audio.onFinished = null
        audio.dispose()
    }
}

/** Whether [query] matches this hymn under [filterType], over its number and title. */
private fun HymnItem.matches(query: String, filterType: String): Boolean {
    val fields = listOf(number, title)
    return when (filterType) {
        Constants.STARTS_WITH -> fields.any { it.startsWith(query, ignoreCase = true) }
        Constants.EXACT_MATCH -> fields.any { it.equals(query, ignoreCase = true) }
        else -> fields.any { it.contains(query, ignoreCase = true) }
    }
}
