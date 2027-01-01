import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.File
import java.lang.module.ModuleFinder
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipFile

plugins {
    kotlin("jvm") version "2.4.10"
    kotlin("plugin.compose") version "2.4.10"
    kotlin("plugin.serialization") version "2.4.10"
    id("org.jetbrains.compose") version "1.12.2"
}

val playerVersion = "1.2.0"
val osName = System.getProperty("os.name")
val isWindows = osName.startsWith("Windows", ignoreCase = true)
val isLinux = osName == "Linux"
val nativeArch = when (val arch = System.getProperty("os.arch")) {
    "amd64", "x86_64" -> "x86_64"
    "aarch64", "arm64" -> "arm64"
    else -> error("Unsupported CPU architecture: $arch")
}
val windowsUpgradeCode = "9DCA7A5D-73E3-4835-8D30-2C2C9DF629C5"
val legacyWindowsUpgradeCode = "BB1DC253-5F63-47D9-90EC-69C94BC486BC"
// Reissues need a distinct MSI product code and must accept the same display version.
val replacementProductCode = when (playerVersion) {
    "0.1.0" -> "15661779-EAD9-423E-A6C9-8F1050B493C3"
    "1.1.0" -> "01A2C140-E59D-7ECD-A9DE-C7730CEAA60F"
    else -> null
}
val previousPreviewProductCodes = listOf(
    "C3B85B81-CBEF-351E-8F39-14FB17C6636F",
    "3ECCAD52-1087-4B84-9D48-918128D15B9C",
    "2ACCCF9A-3126-4832-B43A-3A33AC54809B",
    "8F6B379D-F35B-4B4F-AA38-996A7C45D82D",
    "75B2693A-266B-42C7-B7F4-48A5EB44533E",
    "15661779-EAD9-423E-A6C9-8F1050B493C3",
)
// Public client ID assigned to ToneShelf in the VK ID developer console.
val vkIdAppId = providers.gradleProperty("vkIdAppId").map(String::trim).orElse("")
val versionResources = layout.buildDirectory.dir("generated/desktopVersion")
val writeDesktopVersion = tasks.register("writeDesktopVersion") {
    inputs.property("desktopVersion", playerVersion)
    inputs.property("windowsUpgradeCode", windowsUpgradeCode)
    inputs.property("vkIdAppId", vkIdAppId)
    outputs.dir(versionResources)
    doLast {
        val clientId = vkIdAppId.get()
        require(clientId.isEmpty() || Regex("[1-9][0-9]{0,15}").matches(clientId)) {
            "vkIdAppId must be the numeric client ID assigned to ToneShelf."
        }
        versionResources.get().file("version.txt").asFile.apply {
            parentFile.mkdirs()
            writeText(playerVersion)
        }
        versionResources.get().file("windows-upgrade-code.txt").asFile.writeText(windowsUpgradeCode)
        versionResources.get().file("vk-app-id.txt").asFile.writeText(clientId)
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation("org.bouncycastle:bcpkix-jdk18on:1.79")
    implementation("com.google.zxing:core:3.5.4")
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.12.0-alpha03")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("net.jthink:jaudiotagger:3.0.1")
    implementation("org.yaml:snakeyaml:2.4")
    implementation("net.java.dev.jna:jna:5.18.1")
    implementation("org.xerial:sqlite-jdbc:3.54.1.0")
    implementation("me.friwi:jcefmaven:135.0.20")
    implementation("org.commonmark:commonmark:0.30.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.30.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.30.0")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14")
    implementation("com.github.hypfvieh:dbus-java-core:5.2.2")
    if (isWindows) {
        require(nativeArch == "x86_64") { "Unsupported Windows architecture: $nativeArch" }
        runtimeOnly("org.bytedeco:ffmpeg:8.1.2-1.5.14:windows-x86_64")
        runtimeOnly("org.bytedeco:javacpp:1.5.14:windows-x86_64")
    }
    if (isLinux) {
        runtimeOnly("org.bytedeco:ffmpeg:8.1.2-1.5.14:linux-$nativeArch")
        runtimeOnly("org.bytedeco:javacpp:1.5.14:linux-$nativeArch")
        runtimeOnly("com.github.hypfvieh:dbus-java-transport-native-unixsocket:5.2.2")
    }
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// JBR's built-in jcef shadows jcefmaven's CefApp and cannot read its build_meta.json.
val browserJvmArgs = if (isWindows && ModuleFinder.ofSystem().find("jcef").isPresent) {
    val modules = ModuleFinder.ofSystem().findAll().map { it.descriptor().name() }
        .filter { it.startsWith("java.") || it.startsWith("jdk.") }.sorted()
    listOf("--limit-modules=" + modules.joinToString(","))
} else emptyList()

tasks.test {
    useJUnitPlatform()
    jvmArgs(browserJvmArgs)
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
        jvmArgs(*browserJvmArgs.toTypedArray())
        if (isWindows) {
            // Linux port: these heap and Skiko cache settings were measured on Windows.
            // Keep the adaptive maximum heap. Release idle space after scans and cap reusable GPU surfaces.
            jvmArgs(
                "-Xms32m", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=22",
                "-XX:G1PeriodicGCInterval=12000", "-XX:+UseStringDeduplication",
                "-XX:ParallelGCThreads=4", "-XX:CICompilerCount=4", "-Dskiko.gpu.resourceCacheLimit=64M",
            )
        }
        nativeDistributions {
            packageName = "ToneShelf"
            packageVersion = playerVersion
            description = if (isWindows) "ToneShelf" else "Music player for your local collection and music servers"
            vendor = "ToneShelf contributors"
            licenseFile.set(rootProject.file("../LICENSE"))
            includeAllModules = true
            linux {
                iconFile.set(project.file("assets/toneshelf.png"))
            }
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

if (isLinux) {
    tasks.withType<AbstractJPackageTask>().matching { it.name == "createDistributable" }.configureEach {
        doLast {
            // A manifest keeps the expanded classpath within the Linux launcher’s argument buffer.
            val app = layout.buildDirectory.dir("compose/binaries/main/app/ToneShelf/lib/app").get().asFile
            val configuration = app.resolve("ToneShelf.cfg")
            val entries = configuration.readLines()
            val prefix = "app.classpath=\$APPDIR/"
            val jars = entries.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
            check(jars.isNotEmpty()) { "The Linux launcher has no bundled classpath" }
            val manifest = Manifest().apply {
                mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
                mainAttributes[Attributes.Name.CLASS_PATH] = jars.joinToString(" ")
            }
            val classpathJar = "ToneShelf-classpath.jar"
            JarOutputStream(app.resolve(classpathJar).outputStream(), manifest).use { }
            val classpath = entries.indexOfFirst { it.startsWith(prefix) }
            configuration.writeText(entries.mapIndexedNotNull { index, entry ->
                when {
                    index == classpath -> prefix + classpathJar
                    entry.startsWith(prefix) -> null
                    else -> entry
                }
            }.joinToString("\n", postfix = "\n"))
        }
    }
}

if (isWindows) {
    val launcher = layout.projectDirectory.file("installer/uninstall-launcher.properties")
    tasks.withType<AbstractJPackageTask>().configureEach {
        if (name == "createDistributable") {
            inputs.file(launcher)
            freeArgs.addAll("--add-launcher", "\"Uninstall ToneShelf=${launcher.asFile.invariantSeparatorsPath}\"")
            // Compose puts this directory on PATH even for app images, which need no WiX.
            if (!wixToolsetDir.isPresent) {
                wixToolsetDir.set(providers.gradleProperty("wixToolsetDir").orNull?.let(::file) ?: launcher.asFile.parentFile)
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
        inputs.property("previousPreviewProductCodes", previousPreviewProductCodes)
        inputs.property("replacementProductCode", replacementProductCode.orEmpty())
        outputs.dir(resources)
        doLast {
            val template = ZipFile(installerJmod.get().asFile).use { zip ->
                val entry = zip.getEntry("classes/jdk/jpackage/internal/resources/main.wxs")
                    ?: error("The JDK must supply the WiX 3 jpackage template")
                zip.getInputStream(entry).bufferedReader().use { it.readText() }.replace("\r\n", "\n")
            }
            val upgradeEnd = "    </Upgrade>"
            val uninstallSequence = """      <RemoveExistingProducts Before="CostInitialize"/>"""
            val media = """    <Media Id="1""""
            val files = """      <ComponentGroupRef Id="Files"/>"""
            check(listOf(upgradeEnd, uninstallSequence, media, files).all { template.countOccurrences(it) == 1 }) {
                "The JDK installer template changed. Review the ToneShelf Windows packaging rules."
            }
            var merged = template.replace(upgradeEnd, """
    </Upgrade>

    <Upgrade Id="$legacyWindowsUpgradeCode">
      <UpgradeVersion Property="TS_LEGACY_PREVIEW" Minimum="0.1.0" Maximum="0.4.3"
                      IncludeMinimum="yes" IncludeMaximum="yes" OnlyDetect="no" />
    </Upgrade>""".trimStart('\n')).replace(uninstallSequence,
                """      <RemoveExistingProducts After="InstallInitialize"/>""")
            val previousPaths = previousPreviewProductCodes.mapIndexed { index, code ->
                """
      <RegistrySearch Id="PreviousPreviewInstallLocation$index" Root="HKLM"
                      Key="SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{$code}"
                      Name="InstallLocation" Type="raw" Win64="yes"/>
                """.trimEnd()
            }.joinToString("")
            merged = merged.replace(media, """
    <Property Id="INSTALLDIR" Secure="yes">
      <RegistrySearch Id="ToneShelfInstallLocation" Root="HKLM" Key="SOFTWARE\ToneShelf"
                      Name="InstallLocation" Type="raw" Win64="yes"/>$previousPaths
    </Property>
    <DirectoryRef Id="TARGETDIR">
      <Component Id="ToneShelfInstallLocation" Guid="49CF9D2F-7B7D-4C5F-8D39-EB2631B56BED" Win64="yes">
        <RegistryValue Root="HKLM" Key="SOFTWARE\ToneShelf" Name="InstallLocation"
                       Type="string" Value="[INSTALLDIR]" KeyPath="yes"/>
      </Component>
    </DirectoryRef>

$media""".trimStart('\n')).replace(files, """
$files
      <ComponentRef Id="ToneShelfInstallLocation"/>""".trimStart('\n'))
            if (replacementProductCode != null) {
                val productId = "Id=\"\$(var.JpProductCode)\""
                val includeEqualUpgrade = "IncludeMaximum=\"\$(var.JpUpgradeVersionOnlyDetectUpgrade)\""
                val includeEqualDowngrade = "IncludeMinimum=\"\$(var.JpUpgradeVersionOnlyDetectDowngrade)\""
                check(listOf(productId, includeEqualUpgrade, includeEqualDowngrade).all { merged.countOccurrences(it) == 1 }) {
                    "The JDK installer template changed. Review the same-version upgrade rules."
                }
                merged = merged.replace(productId, "Id=\"$replacementProductCode\"")
                    .replace(includeEqualUpgrade, "IncludeMaximum=\"yes\"")
                    .replace(includeEqualDowngrade, "IncludeMinimum=\"no\"")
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
                    "--description", "ToneShelf music player",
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
    val suffix = if (isLinux) "linux-${if (nativeArch == "arm64") "arm64" else "amd64"}" else "windows-x64"
    archiveFileName.set("ToneShelf-$playerVersion-$suffix.zip")
    destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main/portable"))
    into("ToneShelf") {
        from(layout.buildDirectory.dir("compose/binaries/main/app/ToneShelf")) {
            exclude("Uninstall ToneShelf.exe", "app/Uninstall ToneShelf.cfg")
            filesMatching(if (isLinux) "lib/app/ToneShelf.cfg" else "app/ToneShelf.cfg") {
                filter { line: String ->
                    if (line == "[JavaOptions]") "$line\njava-options=-Dtoneshelf.package=zip" else line
                }
            }
            if (isLinux) {
                filesMatching(listOf("bin/**", "lib/runtime/lib/jexec", "lib/runtime/lib/jspawnhelper")) {
                    permissions { unix("rwxr-xr-x") }
                }
            }
        }
        from("../LICENSE", "THIRD_PARTY_NOTICES.md")
    }
}
