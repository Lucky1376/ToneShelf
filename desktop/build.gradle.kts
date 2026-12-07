import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.File
import java.util.zip.ZipFile

plugins {
    kotlin("jvm") version "2.4.10"
    kotlin("plugin.compose") version "2.4.10"
    kotlin("plugin.serialization") version "2.4.10"
    id("org.jetbrains.compose") version "1.12.2"
}

val playerVersion = "0.1.0"
val windowsUpgradeCode = "9DCA7A5D-73E3-4835-8D30-2C2C9DF629C5"
val legacyWindowsUpgradeCode = "BB1DC253-5F63-47D9-90EC-69C94BC486BC"
// Each 0.1.0 preview needs its own product code to replace an earlier preview.
val publishedProductCode = "C3B85B81-CBEF-351E-8F39-14FB17C6636F"
val previousLocalProductCode = "3ECCAD52-1087-4B84-9D48-918128D15B9C"
val localProductCode = "2ACCCF9A-3126-4832-B43A-3A33AC54809B"
val replacePublishedPreview = playerVersion == "0.1.0"
val versionResources = layout.buildDirectory.dir("generated/desktopVersion")
val writeDesktopVersion = tasks.register("writeDesktopVersion") {
    inputs.property("desktopVersion", playerVersion)
    inputs.property("windowsUpgradeCode", windowsUpgradeCode)
    outputs.dir(versionResources)
    doLast {
        versionResources.get().file("version.txt").asFile.apply {
            parentFile.mkdirs()
            writeText(playerVersion)
        }
        versionResources.get().file("windows-upgrade-code.txt").asFile.writeText(windowsUpgradeCode)
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.12.0-alpha03")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("net.jthink:jaudiotagger:3.0.1")
    implementation("net.java.dev.jna:jna:5.18.1")
    implementation("org.xerial:sqlite-jdbc:3.54.1.0")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14")
    runtimeOnly("org.bytedeco:ffmpeg:8.1.2-1.5.14:windows-x86_64")
    runtimeOnly("org.bytedeco:javacpp:1.5.14:windows-x86_64")
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    dependsOn(writeDesktopVersion)
    from(versionResources) { into("branding") }
    from("assets/toneshelf.png") { into("branding"); rename { "icon.png" } }
    from("assets/toneshelf-splash.xml") { into("branding"); rename { "splash_icon.xml" } }
    from(listOf("../LICENSE", "THIRD_PARTY_NOTICES.md")) { into("META-INF/pixelplayer-desktop") }
}

compose.desktop {
    application {
        mainClass = "pixelplayer.desktop.MainKt"
        nativeDistributions {
            packageName = "ToneShelf"
            packageVersion = playerVersion
            description = "Material 3 offline music player for Windows"
            vendor = "ToneShelf contributors"
            licenseFile.set(rootProject.file("../LICENSE"))
            includeAllModules = true
            windows {
                iconFile.set(project.file("assets/toneshelf.ico"))
                upgradeUuid = windowsUpgradeCode
                menuGroup = "ToneShelf"
                shortcut = true
                menu = true
                dirChooser = true
            }
        }
    }
}

if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
    val launcher = layout.projectDirectory.file("installer/uninstall-launcher.properties")
    tasks.withType<AbstractJPackageTask>().configureEach {
        if (name == "createDistributable") {
            inputs.file(launcher)
            freeArgs.addAll("--add-launcher", "\"Uninstall ToneShelf=${launcher.asFile.invariantSeparatorsPath}\"")
            // Compose puts this directory on PATH even for app images, which need no WiX.
            if (!wixToolsetDir.isPresent) {
                wixToolsetDir.set(providers.gradleProperty("wixToolsetDir").orNull?.let(::file) ?: projectDir)
            }
        }
    }

    val packagingJdk = javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    }.map { it.metadata.installationPath }
    val installerJmod = packagingJdk.map { it.file("jmods/jdk.jpackage.jmod") }
    val resources = layout.buildDirectory.dir("installer/resources")
    val writeInstallerTemplate = tasks.register("writeInstallerTemplate") {
        inputs.file(installerJmod)
        inputs.property("legacyWindowsUpgradeCode", legacyWindowsUpgradeCode)
        inputs.property("publishedProductCode", publishedProductCode)
        inputs.property("previousLocalProductCode", previousLocalProductCode)
        inputs.property("localProductCode", localProductCode)
        inputs.property("replacePublishedPreview", replacePublishedPreview)
        outputs.dir(resources)
        doLast {
            val template = ZipFile(installerJmod.get().asFile).use { zip ->
                val entry = zip.getEntry("classes/jdk/jpackage/internal/resources/main.wxs")
                    ?: error("The JDK must supply the WiX 3 jpackage template")
                zip.getInputStream(entry).bufferedReader().use { it.readText() }.replace("\r\n", "\n")
            }
            val upgradeEnd = "    </Upgrade>"
            val uninstallSequence = """      <RemoveExistingProducts Before="CostInitialize"/>"""
            check(template.countOccurrences(upgradeEnd) == 1 && template.countOccurrences(uninstallSequence) == 1) {
                "The JDK installer template changed. Review the ToneShelf Windows packaging rules."
            }
            var merged = template.replace(upgradeEnd, """
    </Upgrade>

    <Upgrade Id="$legacyWindowsUpgradeCode">
      <UpgradeVersion Property="TS_LEGACY_PREVIEW" Minimum="0.1.0" Maximum="0.4.3"
                      IncludeMinimum="yes" IncludeMaximum="yes" OnlyDetect="no" />
    </Upgrade>""".trimStart('\n')).replace(uninstallSequence,
                """      <RemoveExistingProducts After="InstallInitialize"/>""")
            if (replacePublishedPreview) {
                val productId = "Id=\"\$(var.JpProductCode)\""
                val includeEqualUpgrade = "IncludeMaximum=\"\$(var.JpUpgradeVersionOnlyDetectUpgrade)\""
                val includeEqualDowngrade = "IncludeMinimum=\"\$(var.JpUpgradeVersionOnlyDetectDowngrade)\""
                val media = "    <Media Id=\"1\""
                check(listOf(productId, includeEqualUpgrade, includeEqualDowngrade, media).all { merged.countOccurrences(it) == 1 }) {
                    "The JDK installer template changed. Review the same-version upgrade rules."
                }
                merged = merged.replace(productId, "Id=\"$localProductCode\"")
                    .replace(includeEqualUpgrade, "IncludeMaximum=\"yes\"")
                    .replace(includeEqualDowngrade, "IncludeMinimum=\"no\"")
                    .replace(media, """
    <Property Id="INSTALLDIR" Secure="yes">
      <RegistrySearch Id="PublishedInstallLocation" Root="HKLM"
                      Key="SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{$publishedProductCode}"
                      Name="InstallLocation" Type="raw" Win64="yes"/>
      <RegistrySearch Id="PreviousLocalInstallLocation" Root="HKLM"
                      Key="SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{$previousLocalProductCode}"
                      Name="InstallLocation" Type="raw" Win64="yes"/>
    </Property>

$media""".trimStart('\n'))
            }
            val output = resources.get().file("main.wxs").asFile
            output.parentFile.mkdirs()
            output.writeText(merged)
        }
    }

    val appImage = layout.buildDirectory.dir("compose/binaries/main/app/ToneShelf")
    for (format in listOf("msi", "exe")) {
        val destination = layout.buildDirectory.dir("compose/binaries/main/$format")
        val license = layout.projectDirectory.file("../LICENSE")
        tasks.register<Exec>("package" + format.replaceFirstChar(Char::uppercaseChar)) {
            group = "distribution"
            dependsOn("createDistributable", writeInstallerTemplate)
            inputs.dir(appImage)
            inputs.dir(resources)
            inputs.file(license)
            inputs.property("releaseVersion", playerVersion)
            inputs.property("windowsUpgradeCode", windowsUpgradeCode)
            outputs.file(destination.map { it.file("ToneShelf-$playerVersion.$format") })
            doFirst {
                providers.gradleProperty("wixToolsetDir").orNull?.let {
                    environment("PATH", file(it).absolutePath + File.pathSeparator + System.getenv("PATH"))
                }
                commandLine(
                    packagingJdk.get().file("bin/jpackage.exe").asFile.absolutePath,
                    "--type", format, "--name", "ToneShelf", "--app-version", playerVersion,
                    "--app-image", appImage.get().asFile.absolutePath,
                    "--dest", destination.get().asFile.absolutePath,
                    "--resource-dir", resources.get().asFile.absolutePath,
                    "--description", "Material 3 offline music player for Windows",
                    "--vendor", "ToneShelf contributors", "--license-file", license.asFile.absolutePath,
                    "--win-upgrade-uuid", windowsUpgradeCode, "--win-menu-group", "ToneShelf",
                    "--win-dir-chooser", "--win-shortcut", "--win-menu",
                )
            }
        }
    }
}

fun String.countOccurrences(needle: String): Int = windowed(needle.length).count { it == needle }

tasks.register<Zip>("packagePortableZip") {
    dependsOn("createDistributable")
    archiveFileName.set("ToneShelf-$playerVersion-windows-x64.zip")
    destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main/portable"))
    into("ToneShelf") {
        from(layout.buildDirectory.dir("compose/binaries/main/app/ToneShelf")) {
            exclude("Uninstall ToneShelf.exe", "app/Uninstall ToneShelf.cfg")
        }
        from("../LICENSE", "THIRD_PARTY_NOTICES.md")
    }
}
