package org.churchpresenter.audiorecorder

import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.AudioRecordingSettings
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The recording tab's state holder: renaming the last recording to match the edited speaker/title
 * and the best-effort upload of a finished recording into the shared folder.
 *
 * The rename and upload are synchronous file operations, so these tests drive the ViewModel
 * directly with real files in a temp folder — no ffmpeg or microphone is involved. [sharedFolder]
 * and [lastSavedFile] are seeded through their `internal` setters, which the same module's tests
 * may use.
 */
class AudioRecorderViewModelTest {

    private lateinit var home: File
    private var realHome: String? = null

    @BeforeTest
    fun setUp() {
        realHome = System.getProperty("user.home")
        home = Files.createTempDirectory("cp-recorder").toFile()
        System.setProperty("user.home", home.absolutePath)
    }

    @AfterTest
    fun tearDown() {
        realHome?.let { System.setProperty("user.home", it) }
        home.deleteRecursively()
    }

    private fun viewModel() = AudioRecorderViewModel()

    // --- renamePending -------------------------------------------------------------

    @Test
    fun `renamePending is false when there is no last recording`() {
        val vm = viewModel()
        assertFalse(vm.renamePending)
    }

    @Test
    fun `renamePending is false when the last file already matches speaker and title`() {
        val vm = viewModel()
        vm.lastSavedFile = File(home, "2026.12.14.周一上午.张三.讲道.mp3").absolutePath
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        assertFalse(vm.renamePending)
    }

    @Test
    fun `renamePending is true when the speaker or title differs from the last file`() {
        val vm = viewModel()
        vm.lastSavedFile = File(home, "2026.12.14.周一上午.张三.旧题目.mp3").absolutePath
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        assertTrue(vm.renamePending)
    }

    @Test
    fun `renamePending falls back to today's date for a file the operator renamed by hand`() {
        val vm = viewModel()
        vm.lastSavedFile = File(home, "随手改的名字.mp3").absolutePath
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        // No leading date/weekday/period segment -> today's segment is used; the name differs.
        assertTrue(vm.renamePending)
    }

    // --- renameToCurrentNames ------------------------------------------------------

    @Test
    fun `renameToCurrentNames keeps the recorded date prefix and returns the new path`() {
        val vm = viewModel()
        val old = File(home, "2026.12.14.周一上午.张三.旧题目.mp3").also { it.writeText("data") }
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        val renamed = vm.renameToCurrentNames(old.absolutePath)
        assertEquals(File(home, "2026.12.14.周一上午.张三.讲道.mp3").absolutePath, renamed)
        assertFalse(old.exists())
        assertTrue(File(renamed!!).exists())
    }

    @Test
    fun `renameToCurrentNames returns null when the file is missing`() {
        val vm = viewModel()
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        assertNull(vm.renameToCurrentNames(File(home, "不存在.mp3").absolutePath))
    }

    @Test
    fun `renameToCurrentNames returns null when the name is unchanged`() {
        val vm = viewModel()
        val old = File(home, "2026.12.14.周一上午.张三.讲道.mp3").also { it.writeText("data") }
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        assertNull(vm.renameToCurrentNames(old.absolutePath))
    }

    @Test
    fun `renameToCurrentNames avoids an existing target with a collision number`() {
        val vm = viewModel()
        val old = File(home, "2026.12.14.周一上午.张三.旧题目.mp3").also { it.writeText("data") }
        File(home, "2026.12.14.周一上午.张三.讲道.mp3").writeText("occupied")
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        val renamed = vm.renameToCurrentNames(old.absolutePath)
        assertEquals(File(home, "2026.12.14.周一上午.张三.讲道2.mp3").absolutePath, renamed)
    }

    @Test
    fun `renameLastRecording updates the lastSavedFile`() {
        val vm = viewModel()
        val old = File(home, "2026.12.14.周一上午.张三.旧题目.mp3").also { it.writeText("data") }
        vm.lastSavedFile = old.absolutePath
        vm.updateSpeaker("张三")
        vm.updateTitle("讲道")
        val renamed = vm.renameLastRecording()
        assertEquals(File(home, "2026.12.14.周一上午.张三.讲道.mp3").absolutePath, renamed)
        assertEquals(renamed, vm.lastSavedFile)
        assertFalse(vm.renamePending)
    }

    // --- uploadToSharedFolder ------------------------------------------------------

    @Test
    fun `upload skips when the shared folder is blank`() {
        val vm = viewModel()
        val recording = File(home, "2026.12.14.周一上午.张三.讲道.mp3").also { it.writeText("data") }
        assertIs<SharedUpload.NotConfigured>(vm.uploadToSharedFolder(recording.absolutePath))
    }

    @Test
    fun `upload copies the recording into the shared folder`() {
        val vm = viewModel()
        val shared = File(home, "shared").also { it.mkdirs() }
        vm.updateSharedFolder(shared.absolutePath)
        val recording = File(home, "2026.12.14.周一上午.张三.讲道.mp3").also { it.writeText("data") }
        val result = vm.uploadToSharedFolder(recording.absolutePath)
        val uploaded = assertIs<SharedUpload.Uploaded>(result)
        assertEquals(File(shared, "2026.12.14.周一上午.张三.讲道.mp3").absolutePath, uploaded.path)
        assertEquals("data", File(uploaded.path).readText())
    }

    @Test
    fun `upload creates the shared folder if it is missing`() {
        val vm = viewModel()
        val shared = File(home, "missing-shared")
        vm.updateSharedFolder(shared.absolutePath)
        val recording = File(home, "2026.12.14.周一上午.张三.讲道.mp3").also { it.writeText("data") }
        val result = vm.uploadToSharedFolder(recording.absolutePath)
        val uploaded = assertIs<SharedUpload.Uploaded>(result)
        assertTrue(File(uploaded.path).exists())
    }

    @Test
    fun `upload overwrites a same-named file already in the shared folder`() {
        val vm = viewModel()
        val shared = File(home, "shared").also { it.mkdirs() }
        vm.updateSharedFolder(shared.absolutePath)
        File(shared, "2026.12.14.周一上午.张三.讲道.mp3").writeText("stale")
        val recording = File(home, "2026.12.14.周一上午.张三.讲道.mp3").also { it.writeText("fresh") }
        val result = vm.uploadToSharedFolder(recording.absolutePath)
        val uploaded = assertIs<SharedUpload.Uploaded>(result)
        assertEquals("fresh", File(uploaded.path).readText())
    }

    @Test
    fun `upload reports Failed when the shared folder cannot be created`() {
        val vm = viewModel()
        // A path under a file cannot be a directory.
        val blocker = File(home, "blocker").also { it.writeText("not a dir") }
        vm.updateSharedFolder(File(blocker, "sub").absolutePath)
        val recording = File(home, "2026.12.14.周一上午.张三.讲道.mp3").also { it.writeText("data") }
        assertIs<SharedUpload.Failed>(vm.uploadToSharedFolder(recording.absolutePath))
    }

    // --- settings round-trip -------------------------------------------------------

    @Test
    fun `bind loads the shared folder and updateSharedFolder persists it`() {
        var appSettings = AppSettings(
            audioRecordingSettings = AudioRecordingSettings(sharedFolder = "C:\\shared"),
        )
        val vm = viewModel()
        vm.bind(
            settingsProvider = { appSettings },
            saver = { transform -> appSettings = transform(appSettings) },
        )
        assertEquals("C:\\shared", vm.sharedFolder)

        vm.updateSharedFolder("D:\\new-shared")
        assertEquals("D:\\new-shared", vm.sharedFolder)
        assertEquals("D:\\new-shared", appSettings.audioRecordingSettings.sharedFolder)
    }

    @Test
    fun `bind loads speaker and title and edits persist them`() {
        var appSettings = AppSettings(
            audioRecordingSettings = AudioRecordingSettings(speaker = "张三", title = "讲道"),
        )
        val vm = viewModel()
        vm.bind(
            settingsProvider = { appSettings },
            saver = { transform -> appSettings = transform(appSettings) },
        )
        assertEquals("张三", vm.speaker)
        assertEquals("讲道", vm.title)

        vm.updateSpeaker("李四")
        vm.updateTitle("祷告会")
        assertEquals("李四", appSettings.audioRecordingSettings.speaker)
        assertEquals("祷告会", appSettings.audioRecordingSettings.title)
    }
}
