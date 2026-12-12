package org.churchpresenter.liveoutput

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import org.churchpresenter.core.models.bible.SelectedVerse
import org.churchpresenter.core.models.songs.LyricSection
import org.churchpresenter.core.models.songs.SongBackground
import org.churchpresenter.core.models.songs.SongBackgroundType
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.BackgroundConfig
import org.churchpresenter.settings.BackgroundSettings
import org.churchpresenter.settings.BibleSettings
import org.churchpresenter.settings.OutputProfile
import org.churchpresenter.settings.ScreenAssignment
import org.churchpresenter.settings.SongSettings
import org.churchpresenter.settings.utils.Constants
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.media.viewmodel.MediaViewModel
import org.churchpresenter.stt.STTManager
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The background layer under Bible and songs, drawn through a real off-screen output: it stays up
 * while a slide fades out and in, follows the slide's fade only while the display is cleared, and
 * crossfades to a new background when the content's background changes.
 *
 * Read from the top-left corner, which no text reaches, and compared within a tolerance -- the
 * colour is what is asserted, not how a platform rounds it.
 */
@OptIn(ExperimentalTestApi::class)
class PersistentBackgroundTest {

    private val bibleBlue = Color(0xFF336699)

    private val blue = BackgroundConfig(backgroundType = Constants.BACKGROUND_COLOR, backgroundColor = "#336699")

    private fun settings(): AppSettings {
        val base = AppSettings(
            bibleSettings = BibleSettings(transitionDuration = 0f),
            songSettings = SongSettings(transitionDuration = 0f),
            backgroundSettings = BackgroundSettings(
                bibleBackground = blue,
                songBackground = blue,
                // The Default card is left black, as an operator sees it: if the configured background
                // ever stops being drawn under a transparent picture, its transparent areas fall
                // through to this black card, so the test telling blue (configured) from black
                // (default card) proves the fix.
            ),
        )
        return base.copy(
            projectionSettings = base.projectionSettings.copy(
                outputProfiles = listOf(
                    OutputProfile(id = "p", bibleSettings = base.bibleSettings, songSettings = base.songSettings),
                ),
            ),
        )
    }

    private fun output(
        mode: Presenting,
        seed: PresenterManager.() -> Unit,
        body: ComposeUiTest.(PresenterManager) -> Unit,
    ) = runComposeUiTest {
            val manager = PresenterManager(showPresenterWindowInitially = false).apply {
                setPresentingMode(mode)
                seed()
            }
            setContent {
                Box(Modifier.size(160.dp, 90.dp).testTag(OUTPUT)) {
                    OffscreenOutputContent(
                        OffscreenOutputContext(
                            presenterManager = manager,
                            appSettingsState = mutableStateOf(settings()),
                            screenAssignmentState = mutableStateOf(ScreenAssignment(activeProfileId = "p")),
                            effectiveModeState = mutableStateOf(mode),
                            outputIndex = 0,
                            kind = OffscreenOutputKind.NDI,
                        ),
                        transparentBlanking = false,
                    )
                }
            }
            waitForIdle()
            body(manager)
        }

    private fun ComposeUiTest.corner(): Color {
        waitForIdle()
        return onNodeWithTag(OUTPUT).captureToImage().toPixelMap()[1, 1]
    }

    private fun assertColour(expected: Color, actual: Color, what: String) {
        val close = abs(expected.red - actual.red) < TOLERANCE &&
            abs(expected.green - actual.green) < TOLERANCE &&
            abs(expected.blue - actual.blue) < TOLERANCE
        assertTrue(close, "$what: expected $expected, drew $actual")
    }

    private val verse = SelectedVerse(bookName = "John", chapter = 3, verseNumber = 16, verseText = "For God so loved")

    @Test
    fun `the background stays up while a verse fades out for the next`() =
        output(Presenting.BIBLE, { setDisplayedVerses(listOf(verse)) }) { manager ->
            assertColour(bibleBlue, corner(), "with the verse up")
            manager.setBibleTransitionAlpha(0f)
            assertColour(bibleBlue, corner(), "between verses")
        }

    @Test
    fun `clearing the display fades the background with the verse`() =
        output(Presenting.BIBLE, { setDisplayedVerses(listOf(verse)) }) { manager ->
            manager.requestClearDisplay()
            manager.setBibleTransitionAlpha(0f)
            assertColour(Color.Black, corner(), "with the display cleared")
        }

    @Test
    fun `a song's own background replaces the songs background when it goes up`() {
        val red = SongBackground(type = SongBackgroundType.COLOR, color = "#CC2200")
        output(Presenting.LYRICS, { setDisplayedLyricSection(LyricSection(title = "One")) }) { manager ->
            assertColour(bibleBlue, corner(), "the songs background")
            manager.setDisplayedLyricSection(LyricSection(title = "Two", background = red))
            assertColour(Color(0xFFCC2200), corner(), "the next song's own background")
        }
    }

    // A transparent PNG as a song's own background: every pixel transparent but one opaque red in the
    // centre, so a wait can tell when it has been decoded onto the layer — the top-left corner, which
    // the other tests read, is where its transparency shows against whatever the output holds.
    private val transparentPicture: String by lazy {
        val image = BufferedImage(32, 18, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(16, 9, 0xFFFF0000.toInt())
        val file = File(System.getProperty("java.io.tmpdir"), "cp-persistent-transparent.png")
        ImageIO.write(image, "png", file)
        file.absolutePath
    }

    @Test
    fun `a transparent song picture shows the configured songs background through it`() {
        val picture = SongBackground(type = SongBackgroundType.IMAGE, image = transparentPicture)
        output(Presenting.LYRICS, { setDisplayedLyricSection(LyricSection(title = "One", background = picture)) }) {
            waitUntil(timeoutMillis = PICTURE_TIMEOUT_MS) {
                val pixels = onNodeWithTag(OUTPUT).captureToImage().toPixelMap()
                (0 until pixels.width step 2).any { x ->
                    (0 until pixels.height step 2).any { y ->
                        pixels[x, y].let { it.red - it.blue > 0.5f }
                    }
                }
            }
            // A transparent song picture is an overlay on the configured Songs background (blue), so
            // its transparent areas must show THAT -- not the output's default card (black), which is
            // what a transparent area falls through to when the own background has replaced the
            // configured one instead of sitting over it.
            assertColour(bibleBlue, corner(), "the picture's transparent corner")
        }
    }

    private companion object {
        const val OUTPUT = "output"
        const val TOLERANCE = 0.03f
        const val PICTURE_TIMEOUT_MS = 5000L
    }

    /**
     * The exact background the operator had configured when the projection showed black behind a
     * song: the Songs surface as a near-white colour, the Default card black. Through the real
     * on-screen window path ([PresenterModeContent]), not the off-screen one the other tests use.
     */
    @Test
    fun `the configured songs background shows behind a live song on a window output`() = runComposeUiTest {
        val white = BackgroundConfig(backgroundType = Constants.BACKGROUND_COLOR, backgroundColor = "#FBFBFA")
        val settings = AppSettings(
            backgroundSettings = BackgroundSettings(
                songBackground = white,
                defaultBackgroundType = Constants.BACKGROUND_COLOR,
                defaultBackgroundColor = "#000000",
            ),
        )
        val manager = PresenterManager(showPresenterWindowInitially = false).apply {
            setPresentingMode(Presenting.LYRICS)
            setDisplayedLyricSection(LyricSection(title = "One", lines = listOf("Amazing grace")))
        }
        setContent {
            Box(Modifier.size(160.dp, 90.dp).testTag(OUTPUT)) {
                PresenterModeContent(
                    mode = Presenting.LYRICS,
                    profile = OutputProfile(),
                    presenterManager = manager,
                    appSettings = settings,
                    mediaViewModel = MediaViewModel(),
                    sttManager = STTManager(),
                    serverUrl = "",
                    qaDisplayUrl = "",
                    lottieComposition = null,
                    clearAnnouncementOnFinish = {},
                    outputRole = "",
                    showBg = true,
                    showBackgroundOverride = true,
                )
            }
        }
        waitForIdle()
        assertColour(Color(0xFFFBFBFA), corner(), "the songs background behind the live song")
    }

    /**
     * A transparent PNG on a *window* output, through the real window path ([PresenterModeContent]
     * nested in [PresenterScreen]): the Default card is what shows behind a picture, and the picture
     * must not paint its own black box over it.
     */
    @Test
    fun `a transparent picture shows the default card behind it on a window output`() {
        assertColour(
            Color.Black, windowPictureCorner("#000000"),
            "the black default card behind a transparent picture",
        )
        assertColour(
            Color.White, windowPictureCorner("#FFFFFF"),
            "the white default card behind a transparent picture",
        )
    }

    /**
     * The corner of a window output drawing a transparent PNG picture, with the Default card set to
     * [defaultColor]. The picture must not paint its own opaque black box over the card, or a white
     * card would read as black.
     */
    private fun windowPictureCorner(defaultColor: String): Color {
        val settings = AppSettings(
            backgroundSettings = BackgroundSettings(
                songBackground = BackgroundConfig(
                    backgroundType = Constants.BACKGROUND_COLOR, backgroundColor = "#FBFBFA",
                ),
                defaultBackgroundType = Constants.BACKGROUND_COLOR,
                defaultBackgroundColor = defaultColor,
            ),
        )
        var corner = Color.Unspecified
        runComposeUiTest {
            val manager = PresenterManager(showPresenterWindowInitially = false).apply {
                setPresentingMode(Presenting.PICTURES)
                setDisplayedImagePath(transparentPicture)
            }
            setContent {
                Box(Modifier.size(160.dp, 90.dp).testTag(OUTPUT)) {
                    PresenterScreen(appSettings = settings) {
                        PresenterModeContent(
                            mode = Presenting.PICTURES,
                            profile = OutputProfile(),
                            presenterManager = manager,
                            appSettings = settings,
                            mediaViewModel = MediaViewModel(),
                            sttManager = STTManager(),
                            serverUrl = "",
                            qaDisplayUrl = "",
                            lottieComposition = null,
                            clearAnnouncementOnFinish = {},
                            outputRole = "",
                            showBg = true,
                            showBackgroundOverride = true,
                        )
                    }
                }
            }
            waitForIdle()
            // The picture decodes on Dispatchers.IO, which waiting for idle does not cover.
            waitUntil(timeoutMillis = PICTURE_TIMEOUT_MS) {
                val pixels = onNodeWithTag(OUTPUT).captureToImage().toPixelMap()
                (0 until pixels.width step 2).any { x ->
                    (0 until pixels.height step 2).any { y ->
                        pixels[x, y].let { it.red - it.blue > 0.5f }
                    }
                }
            }
            corner = corner()
        }
        return corner
    }

    /**
     * A transparent *slide* on a window output, through the real window path ([PresenterModeContent]
     * nested in [PresenterScreen]): the Default card is what shows behind a slide deck, and the
     * slide must not paint its own black box over it. This is the presentation/slides path, which
     * used to draw black over the card the same way a picture did.
     */
    @Test
    fun `a transparent slide shows the default card behind it on a window output`() {
        assertColour(
            Color.Black, windowSlideCorner("#000000"),
            "the black default card behind a transparent slide",
        )
        assertColour(
            Color.White, windowSlideCorner("#FFFFFF"),
            "the white default card behind a transparent slide",
        )
    }

    /** The corner of a window output drawing a fully transparent slide, with the Default card set to [defaultColor]. */
    private fun windowSlideCorner(defaultColor: String): Color {
        val settings = AppSettings(
            backgroundSettings = BackgroundSettings(
                songBackground = BackgroundConfig(
                    backgroundType = Constants.BACKGROUND_COLOR, backgroundColor = "#FBFBFA",
                ),
                defaultBackgroundType = Constants.BACKGROUND_COLOR,
                defaultBackgroundColor = defaultColor,
            ),
        )
        var corner = Color.Unspecified
        runComposeUiTest {
            val manager = PresenterManager(showPresenterWindowInitially = false).apply {
                setPresentingMode(Presenting.PRESENTATION)
                setDisplayedSlide(ImageBitmap(64, 36))
            }
            setContent {
                Box(Modifier.size(160.dp, 90.dp).testTag(OUTPUT)) {
                    PresenterScreen(appSettings = settings) {
                        PresenterModeContent(
                            mode = Presenting.PRESENTATION,
                            profile = OutputProfile(),
                            presenterManager = manager,
                            appSettings = settings,
                            mediaViewModel = MediaViewModel(),
                            sttManager = STTManager(),
                            serverUrl = "",
                            qaDisplayUrl = "",
                            lottieComposition = null,
                            clearAnnouncementOnFinish = {},
                            outputRole = "",
                            showBg = true,
                            showBackgroundOverride = true,
                        )
                    }
                }
            }
            waitForIdle()
            corner = corner()
        }
        return corner
    }
}
