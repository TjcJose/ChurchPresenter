import org.churchpresenter.buildlogic.appVersion
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

// Builds the Windows MSI with a desktop shortcut, from the committed WiX source in
// desktop/windows/ChurchPresenter.wxs, instead of jpackage's MSI. jpackage has no option for a
// desktop shortcut (Start Menu only), and its generated .wxs is never exposed, so this rebuilds the
// MSI from the same app image the Compose plugin already produces: every file the app ships,
// harvested with `heat`, plus the Start Menu entry jpackage used to create and a `Desktop shortcut`
// feature that is installed by default and the user may uncheck during setup.
//
// It supersedes the plugin's `packageMsi` for releases: signWindowsMsi (what CI runs) depends on
// this task, so the installer that ships is the one with the shortcut. The plugin's `packageMsi`
// still builds jpackage's stock MSI for anyone who asks for it explicitly.

val appDirName = "ChurchPresenter" // packageName in composeApp/build.gradle.kts, and its app-image name
val msiVersion = appVersion()

// Windows-only, like the plugin's own Windows tasks: a macOS or Linux build has no WiX and no
// Windows app image, so the task stays a no-op there instead of failing the whole build.
val isWindowsBuild = System.getProperty("os.name", "").contains("Windows", ignoreCase = true)

// The Compose plugin's WIX_PATH, checked the way its own wixToolset does: set it to a directory
// holding heat/candle/light, or leave it unset and the plugin's own WiX 3.11 download is used.
val wixPathFromEnv: String? = System.getenv("WIX_PATH")

// A WiX preprocessor value with spaces must be quoted; a checkout under "C:\Users\John Doe" needs
// it, though the usual build directories do not.
fun define(name: String, value: String): String {
    val v = if (value.contains(" ")) "\"$value\"" else value
    return "-d$name=$v"
}

tasks.register("packageMsiWix") {
    group = "compose desktop"
    description = "Package the Windows MSI with a desktop shortcut (supersedes jpackage's packageMsi)"
    onlyIf {
        if (!isWindowsBuild) logger.info("packageMsiWix skipped: not running on Windows")
        isWindowsBuild
    }

    // The app image the MSI harvests. Not packageMsi: that would also build jpackage's MSI and leave
    // a second, shortcut-less installer in the output directory.
    dependsOn("createDistributable")
    // With no WIX_PATH, the Compose plugin downloads and unzips WiX 3.11 to <root>/build/wix311, so a
    // CI runner needs nothing installed. `unzipWix` exists only on that path.
    if (rootProject.tasks.findByName("unzipWix") != null) {
        dependsOn(rootProject.tasks.named("unzipWix"))
    }

    doLast {
        val wixDir = wixPathFromEnv?.let(::File)
            ?: rootProject.layout.buildDirectory.dir("wix311").get().asFile
        val heat = wixDir.resolve("heat.exe")
        val candle = wixDir.resolve("candle.exe")
        val light = wixDir.resolve("light.exe")
        check(listOf(heat, candle, light).all { it.isFile }) {
            "packageMsiWix: WiX not found under $wixDir (install WiX 3.x and set WIX_PATH, or let " +
                "the Compose plugin download it)"
        }

        // WiX resolves its extensions (WixUIExtension) off PATH, exactly as the Compose plugin does.
        val wixOnPath = mapOf("PATH" to "${wixDir.absolutePath};${System.getenv("PATH").orEmpty()}")

        val appImage = layout.buildDirectory.dir("compose/binaries/main/app/$appDirName").get().asFile
        check(appImage.isDirectory) {
            "packageMsiWix: app image missing at $appImage -- run createDistributable first"
        }
        val wxsSource = rootProject.file("desktop/windows/ChurchPresenter.wxs")
        val iconFile = layout.projectDirectory.file("src/jvmMain/appResources/windows/icon.ico").asFile
        check(wxsSource.isFile && iconFile.isFile) {
            "packageMsiWix: expected $wxsSource and $iconFile"
        }

        // This task owns the MSI output directory, so exactly one installer is ever signed and
        // uploaded from it -- and it is this one, shortcut included.
        val msiDir = layout.buildDirectory.dir("compose/binaries/main/msi").get().asFile
        msiDir.deleteRecursively()
        msiDir.mkdirs()

        val staging = layout.buildDirectory.dir("compose/tmp/msi-wix").get().asFile
        staging.deleteRecursively()
        staging.mkdirs()

        // Generous, but a hang must not eat the build: the harvest-and-light of this app image takes a few
        // minutes on a loaded machine, so anything past this is stuck, and the tool is killed.
        val toolTimeoutMinutes = 30L
        val toolLog = File(staging, "wix.log")

        fun run(tool: File, vararg args: String) {
            val command = listOf(tool.absolutePath, *args)
            logger.lifecycle("${tool.name} ${command.joinToString(" ").takeLast(180)}")
            // Output goes to a file rather than a pipe Gradle holds open: a writer that fills a
            // pipe nobody drains stops, and this build must not be able to do that.
            toolLog.writeText("")
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(toolLog))
                .apply { environment().putAll(wixOnPath) }
                .start()
            val finished = process.waitFor(toolTimeoutMinutes, TimeUnit.MINUTES)
            if (!finished) {
                process.destroyForcibly()
                error("${tool.name} did not finish within $toolTimeoutMinutes minutes " +
                    "(${command.joinToString(" ")})")
            }
            check(process.exitValue() == 0) {
                "${tool.name} failed with ${process.exitValue()} " +
                    "(${command.joinToString(" ")}):\n${toolLog.readText().takeLast(4000)}"
            }
        }

        val harvested = File(staging, "files.wxs")
        run(heat, "dir", appImage.absolutePath,
            "-nologo", "-srd", "-gg", "-cg", "AppFiles",
            "-dr", "WIXUI_INSTALLDIR", "-var", "SourceDir",
            "-out", harvested.absolutePath)

        // heat writes `$(SourceDir)` without a prefix, which is not a valid preprocessor expression,
        // and harvests every component as 32-bit, which WiX's ICE80 rejects inside the 64-bit
        // Program Files folder the app installs to. Both are patched here rather than in the source.
        var files = harvested.readText()
            .replace("\$(SourceDir)", "\$(var.SourceDir)")
            .replace("<Component ", "<Component Win64=\"yes\" ")
        harvested.writeText(files)

        // The main executable's File id, needed for the shortcuts' target. heat derives it from the
        // file path, so it changes with the harvest directory and cannot be written into the source.
        val exeLine = files.lineSequence()
            .firstOrNull { it.contains("$appDirName.exe") && it.contains("KeyPath") }
            ?: error("packageMsiWix: no main-executable component found in $harvested")
        val exeFileId = Regex("<File Id=\"([^\"]+)\"").find(exeLine)?.groupValues?.get(1)
            ?: error("packageMsiWix: could not read the main-executable File id from:\n$exeLine")

        // A fresh ProductCode per build: MSI treats a new ProductCode under the same UpgradeCode as
        // an upgrade, so an install over a previous release replaces it instead of stacking files.
        val productCode = "{" + UUID.randomUUID().toString().uppercase() + "}"
        val defines = arrayOf(
            define("SourceDir", appImage.absolutePath),
            define("ProductCode", productCode),
            define("Version", msiVersion),
            define("MainExeFileId", exeFileId),
            define("IconFile", iconFile.absolutePath),
        )

        val filesObj = File(staging, "files.wixobj")
        val productObj = File(staging, "ChurchPresenter.wixobj")
        run(candle, "-nologo", "-ext", "WixUIExtension", *defines,
            "-out", filesObj.absolutePath, harvested.absolutePath)
        run(candle, "-nologo", "-ext", "WixUIExtension", *defines,
            "-out", productObj.absolutePath, wxsSource.absolutePath)

        val msi = File(msiDir, "$appDirName-$msiVersion.msi")
        run(light, "-nologo", "-ext", "WixUIExtension",
            "-out", msi.absolutePath, filesObj.absolutePath, productObj.absolutePath)

        // light writes a .wixpdb (its debug symbol file) beside the MSI; it is build noise, not
        // part of the installer, and must not ride along into the signed, uploaded artifact.
        msiDir.listFiles { f -> f.extension.equals("wixpdb", ignoreCase = true) }
            ?.forEach { it.delete() }

        logger.lifecycle("Windows MSI with desktop shortcut: ${msi.absolutePath}")
    }
}
