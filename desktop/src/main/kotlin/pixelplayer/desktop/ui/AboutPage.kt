package pixelplayer.desktop.ui

import com.sun.jna.Platform

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.imageio.ImageIO
import pixelplayer.desktop.BuildInfo
import pixelplayer.desktop.i18n.currentLocale
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.update.LinuxUpdateFormat
import pixelplayer.desktop.update.UpdateController
import pixelplayer.desktop.update.UpdateError
import pixelplayer.desktop.update.UpdateRelease
import pixelplayer.desktop.update.UpdateState
import pixelplayer.desktop.update.packageInstallCommand

@Composable
internal fun AboutPage(
    updates: UpdateController,
    notifyAtStartup: Boolean,
    onNotifyChanged: (Boolean) -> Unit,
    onInstallerStarted: (ProcessBuilder?) -> Unit,
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 1000.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AboutHero()
            if (Platform.isWindows() || updates.linuxFormat != null) {
                UpdateCard(updates, onInstallerStarted)
                StartupUpdateToggle(notifyAtStartup, onNotifyChanged)
            } else {
                val uriHandler = LocalUriHandler.current
                AboutAction(tr("Релиз на GitHub"), Glyph.Forward) { uriHandler.openUri("${BuildInfo.REPOSITORY}/releases") }
            }
            DeveloperCredits()
            ProjectLinks()
        }
    }
}

@Composable
private fun AboutHero() {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = LargeCorner, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth().background(
            Brush.horizontalGradient(listOf(colors.primaryContainer, colors.surfaceContainerHigh)),
        )) {
            val wide = maxWidth >= 500.dp
            val illustrationWidth = if (wide) 248.dp else 118.dp
            if (maxWidth >= 320.dp) {
                RecordIllustration(
                    Modifier.align(Alignment.CenterEnd).size(illustrationWidth, if (wide) 166.dp else 130.dp),
                )
            }
            Column(
                Modifier.fillMaxWidth().heightIn(min = if (wide) 166.dp else 144.dp)
                    .padding(start = if (wide) 30.dp else 20.dp, end = if (maxWidth >= 320.dp) illustrationWidth else 20.dp)
                    .padding(vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
            ) {
                Text(BuildInfo.NAME, style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium)
                Text(tr("Музыкальный плеер для локальной медиатеки"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(if (Platform.isLinux()) "Версия {0} для Linux" else "Версия {0} для Windows", BuildInfo.version),
                    modifier = Modifier.clip(CircleShape).background(colors.onPrimaryContainer.copy(alpha = .10f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun RecordIllustration(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val icon = remember {
        BuildInfo::class.java.getResourceAsStream("/branding/icon.png")?.use { ImageIO.read(it)?.toComposeImageBitmap() }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 200.dp
        val line = colors.onPrimaryContainer
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width * .55f, size.height * .5f)
            val radius = size.minDimension * if (wide) .49f else .51f
            val thickness = 1.dp.toPx()
            drawCircle(colors.primary.copy(alpha = .12f), radius, center)
            for (scale in listOf(.7f, .84f, 1f, 1.16f)) {
                drawCircle(line.copy(alpha = if (scale == 1f) .32f else .17f), radius * scale, center, style = Stroke(thickness))
            }
            val wave = Path().apply {
                moveTo(-size.width * .18f, size.height * .68f)
                cubicTo(size.width * .18f, size.height * .87f, size.width * .36f, size.height * .06f, size.width * 1.10f, size.height * .40f)
            }
            drawPath(wave, colors.tertiary.copy(alpha = .52f), style = Stroke(1.5.dp.toPx()))
            drawCircle(colors.primary, if (wide) 4.dp.toPx() else 2.dp.toPx(), Offset(size.width * .22f, size.height * .31f))
            drawCircle(colors.tertiary, if (wide) 6.dp.toPx() else 3.dp.toPx(), Offset(size.width * .82f, size.height * .72f))
        }
        if (icon != null) {
            Image(icon, null, Modifier.size(if (wide) 103.dp else 72.dp))
        } else {
            PixelIcon(Glyph.Music, null, Modifier.size(if (wide) 52.dp else 36.dp), colors.onPrimaryContainer)
        }
    }
}

private data class StatusCopy(val title: String, val detail: String, val icon: Glyph)

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun UpdateCard(
    updates: UpdateController,
    onInstallerStarted: (ProcessBuilder?) -> Unit,
) {
    val update = updates.state.collectAsState().value
    val format = updates.linuxFormat
    val windowsInstaller = updates.usesWindowsInstaller
    val onCheck: () -> Unit = { updates.check() }
    val onInstall: () -> Unit = { updates.install(onInstallerStarted) }
    val linuxAction = when (format) {
        LinuxUpdateFormat.APP_IMAGE -> tr("Запустить новую версию")
        LinuxUpdateFormat.DEB, LinuxUpdateFormat.RPM -> tr("Открыть в установщике пакетов")
        else -> null
    }
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val status = when (update) {
        UpdateState.Idle -> StatusCopy(tr("Проверка ещё не выполнялась"), tr("Обновления публикуются в GitHub Releases."), Glyph.Download)
        UpdateState.Checking -> StatusCopy(tr("Проверяем обновления…"), "", Glyph.Search)
        UpdateState.Current -> StatusCopy(
            tr(if (windowsInstaller) "Установлена актуальная версия" else "Совместимых обновлений нет"), "", Glyph.Check,
        )
        is UpdateState.Available -> StatusCopy(
            tr("Доступна версия {0}", update.release.version),
            when {
                update.release.demo -> tr("Демонстрационное обновление")
                update.release.asset == null -> tr("Файлы релиза доступны на GitHub.")
                else -> tr(if (windowsInstaller) "Размер установщика · {0} МиБ" else "Размер загрузки · {0} МиБ",
                    displayMebibytes(update.release.asset.size))
            },
            Glyph.Download,
        )
        is UpdateState.Downloading -> StatusCopy(tr("Скачиваем версию {0}", update.release.version), "", Glyph.Download)
        is UpdateState.Ready -> if (windowsInstaller) {
            StatusCopy(tr("Версия {0} готова к установке", update.release.version),
                tr("Установщик проверен. При запуске установки ToneShelf закроется."), Glyph.Check)
        } else {
            val detail = when {
                format == LinuxUpdateFormat.APP_IMAGE -> tr("Для своего ярлыка используй путь к новому файлу.")
                updates.portableArchive -> tr("Распакуй архив в выбранную папку и запусти ToneShelf.")
                else -> tr("Подтверди установку в системном установщике или используй команду ниже.")
            }
            StatusCopy(tr("Версия {0} скачана и проверена", update.release.version), detail, Glyph.Check)
        }
        is UpdateState.Installing -> StatusCopy(
            tr(if (format == LinuxUpdateFormat.APP_IMAGE) "Готовим запуск AppImage…" else "Запускаем установщик…"),
            "", Glyph.Download,
        )
        is UpdateState.Failed -> when (update.error) {
            UpdateError.CHECK -> StatusCopy(tr("Не удалось проверить обновления"), tr("Проверь подключение к интернету и попробуй снова."), Glyph.Close)
            UpdateError.DOWNLOAD -> if (windowsInstaller) {
                StatusCopy(tr("Не удалось скачать установщик"), tr("Попробуй скачать установщик ещё раз."), Glyph.Close)
            } else StatusCopy(tr("Не удалось скачать обновление"), "", Glyph.Close)
            UpdateError.VERIFY -> if (windowsInstaller) {
                StatusCopy(tr("Не удалось проверить установщик"), tr("Скачай новую копию установщика."), Glyph.Close)
            } else StatusCopy(tr("Не удалось проверить целостность обновления"), "", Glyph.Close)
            UpdateError.INSTALL -> when (format) {
                LinuxUpdateFormat.APP_IMAGE -> StatusCopy(tr("Не удалось запустить новый AppImage."),
                    tr("Если запуск из этой папки запрещён, перенеси файл в папку, где запуск разрешён."), Glyph.Close)
                LinuxUpdateFormat.DEB, LinuxUpdateFormat.RPM -> StatusCopy(tr("Не удалось открыть системный установщик"),
                    tr("Установи проверенный пакет командой в терминале."), Glyph.Close)
                else -> StatusCopy(tr("Не удалось запустить установщик"), tr("Открой папку обновления и запусти установщик вручную."), Glyph.Close)
            }
            UpdateError.OPEN_FOLDER -> StatusCopy(tr("Не удалось открыть папку обновления"),
                tr("Открой папку вручную по пути ниже."), Glyph.Close)
        }
    }
    val file = when (update) {
        is UpdateState.Ready -> update.file
        is UpdateState.Failed -> update.file
        else -> null
    }
    val release = when (update) {
        is UpdateState.Available -> update.release
        is UpdateState.Downloading -> update.release
        is UpdateState.Ready -> update.release
        is UpdateState.Installing -> update.release
        is UpdateState.Failed -> update.release
        else -> null
    }
    val showFile = !windowsInstaller || update is UpdateState.Failed
    val container = when (update) {
        is UpdateState.Failed -> colors.errorContainer
        is UpdateState.Available, is UpdateState.Ready -> colors.primaryContainer
        else -> colors.secondaryContainer
    }
    val iconColor = when (update) {
        is UpdateState.Failed -> colors.onErrorContainer
        is UpdateState.Available, is UpdateState.Ready -> colors.onPrimaryContainer
        else -> colors.onSecondaryContainer
    }
    Surface(Modifier.fillMaxWidth(), shape = LargeCorner, color = colors.surfaceContainerLow) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text(tr("Обновления"), style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(container),
                    contentAlignment = Alignment.Center,
                ) {
                    if (update == UpdateState.Checking || update is UpdateState.Installing) {
                        CircularProgressIndicator(Modifier.size(21.dp), color = iconColor, strokeWidth = 2.dp)
                    } else {
                        PixelIcon(status.icon, null, Modifier.size(22.dp), tint = iconColor)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(status.title, style = MaterialTheme.typography.titleMedium)
                    if (status.detail.isNotEmpty()) {
                        Text(status.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (update is UpdateState.Downloading) {
                DownloadProgress(update.received, update.total)
            }
            if (showFile && file != null) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(file.toString(), style = MaterialTheme.typography.bodyMedium)
                        if (format == LinuxUpdateFormat.ZIP) {
                            Text(tr("Папка текущего профиля · {0}", checkNotNull(updates.profile)),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        if (format == LinuxUpdateFormat.DEB || format == LinuxUpdateFormat.RPM) {
                            Text(packageInstallCommand(format, file), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                when (update) {
                    UpdateState.Idle, UpdateState.Current ->
                        AboutAction(tr("Проверить обновления"), Glyph.Search, onCheck)
                    is UpdateState.Available -> {
                        if (update.release.asset != null) {
                            AboutAction(tr("Скачать обновление"), Glyph.Download, updates::download)
                        } else if (!update.release.demo) {
                            AboutAction(tr("Открыть релиз"), Glyph.Forward) { uriHandler.openUri(update.release.page.toString()) }
                        }
                        TextButton(onClick = onCheck) { Text(tr("Проверить обновления")) }
                    }
                    is UpdateState.Downloading -> TextButton(onClick = updates::cancelDownload) { Text(tr("Отмена")) }
                    is UpdateState.Ready -> if (windowsInstaller) {
                        AboutAction(tr("Установить обновление"), Glyph.Forward, onInstall)
                    } else if (linuxAction != null) AboutAction(linuxAction, Glyph.Forward, onInstall)
                    is UpdateState.Failed -> when (update.error) {
                        UpdateError.CHECK -> AboutAction(tr("Повторить проверку"), Glyph.Search, onCheck)
                        UpdateError.INSTALL, UpdateError.OPEN_FOLDER -> {
                            if (windowsInstaller) AboutAction(tr("Запустить установщик"), Glyph.Forward, onInstall)
                            else if (linuxAction != null) AboutAction(linuxAction, Glyph.Forward, onInstall)
                        }
                        UpdateError.DOWNLOAD, UpdateError.VERIFY -> if (release?.asset != null) {
                            AboutAction(tr("Скачать ещё раз"), Glyph.Download, updates::download)
                            TextButton(onClick = onCheck) { Text(tr("Проверить обновления")) }
                        } else {
                            AboutAction(tr("Повторить проверку"), Glyph.Search, onCheck)
                        }
                    }
                    UpdateState.Checking, is UpdateState.Installing -> Unit
                }
                if (showFile && file != null) {
                    if (updates.portableArchive) AboutAction(tr("Открыть папку"), Glyph.Forward, updates::openFolder)
                    else TextButton(onClick = updates::openFolder) { Text(tr("Открыть папку")) }
                    TextButton(onClick = onCheck) { Text(tr("Проверить обновления")) }
                }
            }
            if (release != null) {
                ReleaseDetails(release)
            }
        }
    }
}

@Composable
private fun DownloadProgress(received: Long, total: Long) {
    val colors = MaterialTheme.colorScheme
    val progress = if (total > 0) (received.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val modifier = Modifier.fillMaxWidth().height(8.dp)
        if (progress != null) {
            LinearProgressIndicator(progress = { progress }, modifier, color = colors.primary, trackColor = colors.surfaceContainerHighest)
        } else {
            LinearProgressIndicator(modifier, color = colors.primary, trackColor = colors.surfaceContainerHighest)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val size = if (total > 0) tr("{0} из {1} МиБ", displayMebibytes(received), displayMebibytes(total))
            else tr("Загружено · {0} МиБ", displayMebibytes(received))
            Text(size, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            if (progress != null) {
                val locale = currentLocale
                val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
                Text(percent.format(progress), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
        }
    }
}

@Composable
private fun displayMebibytes(bytes: Long): String {
    val locale = currentLocale
    val format = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    return format.format(bytes / 1048576.0)
}

@Composable
private fun AboutAction(label: String, icon: Glyph, click: () -> Unit) {
    Button(onClick = click) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(icon, null, Modifier.size(17.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ReleaseDetails(release: UpdateRelease) {
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val locale = currentLocale
    val publishedDate = remember(release.publishedAt, locale) {
        runCatching {
            LocalDate.parse(release.publishedAt?.take(10)).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        }.getOrNull()
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer)
            .padding(start = 13.dp, end = 13.dp, top = 11.dp, bottom = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val metadata = listOfNotNull(
            release.title.takeUnless { it.isBlank() || it == release.version },
            if (release.prerelease) tr("Предварительная версия") else null,
            publishedDate,
        )
        if (metadata.isNotEmpty()) {
            Text(metadata.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        ReleaseNotes(release.notes, release.page)
        if (release.asset != null) {
            TextButton(onClick = { uriHandler.openUri(release.page.toString()) }) { Text(tr("Релиз на GitHub")) }
        }
    }
}

@Composable
private fun DeveloperCredits() {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(tr("Разработчики"), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 520.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DeveloperCard("rizza", "Lucky1376", "Windows · Android", Modifier.weight(1f))
                    DeveloperCard("Velarance", "Velarance", "Linux", Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DeveloperCard("rizza", "Lucky1376", "Windows · Android", Modifier.fillMaxWidth())
                    DeveloperCard("Velarance", "Velarance", "Linux", Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun DeveloperCard(name: String, handle: String, platforms: String, modifier: Modifier) {
    val uriHandler = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val photo = remember(handle) {
        BuildInfo::class.java.getResourceAsStream("/branding/developers/${handle.lowercase()}.jpg")?.use {
            ImageIO.read(it)?.toComposeImageBitmap()
        }
    }
    Surface(
        onClick = { uriHandler.openUri("https://github.com/$handle") },
        modifier = modifier,
        shape = SoftCorner,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (photo != null) Image(photo, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                else Text(name.take(2).uppercase(), color = colors.onSurface, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(platforms, style = MaterialTheme.typography.bodySmall)
            }
            PixelIcon(Glyph.Forward, "GitHub", Modifier.size(18.dp))
        }
    }
}

@Composable
private fun StartupUpdateToggle(checked: Boolean, change: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = SoftCorner, color = colors.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(17.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Сообщать о новой версии при запуске"), style = MaterialTheme.typography.titleMedium)
                Text(tr("ToneShelf проверит GitHub при запуске."), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            SettingsThumb(checked)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ProjectLinks() {
    val uriHandler = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        TextButton(onClick = { uriHandler.openUri(BuildInfo.REPOSITORY) }) {
            PixelIcon(Glyph.Forward, null, Modifier.size(16.dp))
            Text(tr("Открыть {0} на GitHub", BuildInfo.NAME), Modifier.padding(start = 6.dp))
        }
        TextButton(onClick = { uriHandler.openUri("${BuildInfo.REPOSITORY}/blob/windows/LICENSE") }) {
            Text(tr("GPL-3.0 или более поздняя версия"), color = colors.onSurfaceVariant)
        }
    }
}
