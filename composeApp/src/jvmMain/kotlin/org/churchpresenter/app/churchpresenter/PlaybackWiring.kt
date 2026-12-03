package org.churchpresenter.app.churchpresenter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import org.churchpresenter.liveoutput.clearFromOperator
import org.churchpresenter.hymn.HymnAudioKind
import org.churchpresenter.hymn.HymnItem
import org.churchpresenter.hymn.hymnGoLiveAtSlide
import org.churchpresenter.server.HymnDto
import org.churchpresenter.server.PlaybackStateDto

/*
 * Client playback mode, phase 1: a trusted device drives the Hymn module.
 *
 * The desktop stays the source of truth: these effects do what the tab's own buttons do, and the
 * state they produce is published back to the clients, so a second phone and the operator's screen
 * agree on which hymn, page and track are live.
 */

@Composable
internal fun MainDesktopScope.PlaybackWiring() {
    val scope = rememberCoroutineScope()

    // The hymnbook a client browses: the tab's own scan, republished whenever it changes.
    LaunchedEffect(hymnViewModel.catalogVersion) {
        playback.updateHymns(hymnViewModel.allHymns().map(::hymnDto))
    }

    LaunchedEffect(playback.selectFlow) {
        playback.selectFlow?.collect { req ->
            hymnItemByNumber(req.number)?.let { hymn ->
                hymnViewModel.select(hymn)
                hymn.imageFolder?.let { hymnPresentationViewModel.loadImageFolder(it) }
            }
        }
    }
    LaunchedEffect(playback.playFlow) {
        playback.playFlow?.collect { req ->
            hymnItemByNumber(req.number)?.let { hymn ->
                hymnViewModel.select(hymn)
                hymn.imageFolder?.let { hymnPresentationViewModel.loadImageFolder(it) }
                if (hymnPresentationViewModel.slideFiles.isNotEmpty()) {
                    hymnGoLiveAtSlide(
                        hymnPresentationViewModel,
                        presenterManager.slidesOutput,
                        0,
                        wentLive = {},
                        scope = scope,
                    )
                }
                audioKind(req.audio)?.let { kind -> hymnViewModel.playAudio(hymn, kind) }
                publishPlaybackState()
            }
        }
    }
    LaunchedEffect(playback.audioFlow) {
        playback.audioFlow?.collect { req ->
            when (req.command) {
                "play" -> hymnViewModel.playAudio()
                "pause" -> hymnViewModel.pauseAudio()
                "stop" -> hymnViewModel.stopAudio()
                "seek" -> req.positionMs?.let { hymnViewModel.seekAudioTo(it) }
            }
            publishPlaybackState()
        }
    }
    LaunchedEffect(playback.stopFlow) {
        playback.stopFlow?.collect {
            hymnViewModel.stopAudio()
            presenterManager.clearFromOperator()
            publishPlaybackState()
        }
    }
    LaunchedEffect(playback.nextSlideFlow) {
        playback.nextSlideFlow?.collect { pageHymn(forward = true, scope) }
    }
    LaunchedEffect(playback.previousSlideFlow) {
        playback.previousSlideFlow?.collect { pageHymn(forward = false, scope) }
    }

    // The live hymn page and the track's state, so every client sees the desk's own view.
    LaunchedEffect(playback.publish) {
        snapshotFlow { currentPlaybackState() }.collect { playback.publish(it) }
    }
}

private fun MainDesktopScope.hymnItemByNumber(number: String): HymnItem? =
    hymnViewModel.allHymns().firstOrNull { it.number == number }

/** Pages the projected hymn one slide, as if the operator pressed Previous/Next on the Hymn tab. */
private fun MainDesktopScope.pageHymn(forward: Boolean, scope: CoroutineScope) {
    val vm = hymnPresentationViewModel
    if (vm.slideFiles.isEmpty()) return
    // A hymn's slides are images, so the deck is null and the build-step path does not apply --
    // the same branch the Hymn tab's own Next/Previous takes for an image folder.
    if (forward) vm.nextSlide() else vm.previousSlide()
    val index = vm.selectedSlideIndex
    if (index !in vm.slideFiles.indices) return
    hymnGoLiveAtSlide(
        vm,
        presenterManager.slidesOutput,
        index,
        wentLive = {},
        scope = scope,
    )
    publishPlaybackState()
}

private fun MainDesktopScope.currentPlaybackState() = PlaybackStateDto(
    module = "hymn",
    hymnNumber = hymnViewModel.selectedNumber,
    slideIndex = hymnPresentationViewModel.selectedSlideIndex,
    slideTotal = hymnPresentationViewModel.slideFiles.size,
    audio = audioLabel(hymnViewModel.audioState?.kind),
    audioState = if (hymnViewModel.audioState == null) "idle" else if (hymnViewModel.audioPlaying) "playing" else "paused",
)

private fun MainDesktopScope.publishPlaybackState() {
    playback.publish(currentPlaybackState())
}

private fun audioKind(audio: String): HymnAudioKind? = when (audio.lowercase()) {
    "piano" -> HymnAudioKind.PIANO
    "vocal" -> HymnAudioKind.VOCAL
    else -> null
}

private fun audioLabel(kind: HymnAudioKind?): String = when (kind) {
    HymnAudioKind.PIANO -> "piano"
    HymnAudioKind.VOCAL -> "vocal"
    else -> "none"
}

private fun hymnDto(hymn: HymnItem) = HymnDto(
    number = hymn.number,
    title = hymn.title,
    slideCount = hymn.slideCount(),
    hasPiano = hymn.hasPiano,
    hasVocal = hymn.hasVocal,
)

private fun HymnItem.slideCount(): Int = imageFolder?.listFiles { it.isFile }?.size ?: 0