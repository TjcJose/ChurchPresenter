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
import org.churchpresenter.server.HymnGotoRequest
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

    // The hymn tab only scans the library once it is composed, so a client driving the desk from
    // the phone would find an empty hymnbook whenever the operator had not opened the tab and every
    // play/goto was silently dropped. Configure the scan here too: it is a no-op when the settings
    // are unchanged (the tab already ran it), and it publishes the catalog for the client feed.
    LaunchedEffect(appSettings.hymnSettings) {
        hymnViewModel.configure(appSettings.hymnSettings)
    }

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
    LaunchedEffect(playback.gotoFlow) {
        playback.gotoFlow?.collect { req -> goToSlide(req, scope) }
    }
    LaunchedEffect(playback.stopFlow) {
        playback.stopFlow?.collect {
            hymnViewModel.stopAudio()
            presenterManager.clearFromOperator()
            publishPlaybackState()
        }
    }

    // The live hymn page and the track's state, so every client sees the desk's own view.
    LaunchedEffect(playback.publish) {
        snapshotFlow { currentPlaybackState() }.collect { playback.publish(it) }
    }
}

private fun MainDesktopScope.hymnItemByNumber(number: String): HymnItem? =
    hymnViewModel.allHymns().firstOrNull { it.number == number }

/** Jumps the projected hymn to [request.slideIndex] of the hymn it names, in step with the client. */
private fun MainDesktopScope.goToSlide(request: HymnGotoRequest, scope: CoroutineScope) {
    val vm = hymnPresentationViewModel
    hymnItemByNumber(request.number)?.let { hymn ->
        hymnViewModel.select(hymn)
        hymn.imageFolder?.let { vm.loadImageFolder(it) }
        if (vm.slideFiles.isNotEmpty()) {
            val target = request.slideIndex.coerceIn(0, vm.slideFiles.lastIndex)
            vm.selectSlide(target)
            hymnGoLiveAtSlide(
                vm,
                presenterManager.slidesOutput,
                target,
                wentLive = {},
                scope = scope,
            )
        }
        publishPlaybackState()
    }
}

private fun MainDesktopScope.currentPlaybackState() = PlaybackStateDto(
    // Echo the controller the desk last announced, so a reconnecting phone can tell it still holds
    // the claim even before the desk answers its re-claim.
    deviceId = playback.controllerDeviceId(),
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