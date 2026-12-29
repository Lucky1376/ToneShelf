# Android release checklist · Проверка релиза Android

[Release guide](toneshelf-android-release.md) · [Инструкция по выпуску](toneshelf-android-release.ru.md)

## English

1. Confirm that the release name matches desktop and the code exceeds the previous APK. Check the package ID, both ARM variants and signing certificate.
2. Run the updater, migration and notice checks. On a test device, install the signed APK over the previous release. Restart, open an old playlist, seek, resume from a bookmark and check playback with the screen locked.
3. Review [privacy](../PRIVACY.md), [dependency notices](DEPENDENCY_LICENSES.md) and English and Russian notes. Check that the combined branch contains the intended Android code and both desktop targets.
4. Publish from the combined tag through GitHub Actions. Verify both APK links and SHA256SUMS in the release. Retain the R8 mapping for the exact run. Use the Android SDK's `retrace` tool with that mapping and the stack trace to investigate a crash.

## Русский

1. Сверьте номер версии с ПК и убедитесь, что код выше, чем у предыдущего APK. Проверьте идентификатор пакета, обе архитектуры ARM и сертификат подписи.
2. Проверьте обновлятор, миграцию и уведомления о лицензиях. На тестовом устройстве установите подписанный APK поверх прошлого релиза. Перезапустите плеер, откройте старый плейлист, перемотайте трек, вернитесь к закладке и проверьте воспроизведение при заблокированном экране.
3. Сверьте [конфиденциальность](../PRIVACY.md), [зависимости](DEPENDENCY_LICENSES.md) и описание на двух языках. Убедитесь, что в общей ветке есть актуальный Android и обе версии для ПК.
4. Выпускайте сборки из общего тега через GitHub Actions. Проверьте ссылки на оба APK и SHA256SUMS. Сохраните карту R8 для конкретного запуска. При разборе сбоя передайте её и трассировку стека в `retrace` из Android SDK.

[PixelPlayerOSS checklist archive / Прежняя инструкция PixelPlayerOSS](https://github.com/Lucky1376/ToneShelf/blob/4402928c38e80d3477211f96f91cc6b023b350c4/docs/RELEASE.md)
