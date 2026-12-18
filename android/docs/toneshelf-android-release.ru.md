**Русский** · [English](toneshelf-android-release.md)

# Сборка Android-релиза ToneShelf

Для `toneshelf` workflow находится в корневом `.github/workflows/android-build.yml`, а проект в `android/`. На Android-ветке с проектом в корне workflow находится по тому же пути. Сборка использует JDK 21 и SDK 37.0. Версия и код берутся из `gradle.properties` Android-проекта. Перед выпуском проверьте, что код выше кода предыдущего установленного APK.

## APK для обновления

1. В настройках Actions добавьте секреты `TONESHELF_ANDROID_KEYSTORE_B64` и `TONESHELF_ANDROID_KEYSTORE_PASSWORD`. Первый содержит PKCS#12 исходного ключа ToneShelf в Base64. Второй содержит пароль хранилища и ключа.
2. Запустите **Build ToneShelf Android** на нужной ветке с опцией **Sign with the ToneShelf update key**. Workflow сверит сертификат с ранее выпущенными APK ToneShelf.
3. Скачайте артефакт с APK `arm64-v8a` и `armeabi-v7a`, картой соответствия R8 и `SHA256SUMS`. Проверьте обновление поверх предыдущей версии и приложите APK и контрольные суммы к релизу.

GitHub показывает ручной запуск, когда workflow доступен в ветке по умолчанию. На ветках `android-*` сборку запускает сам push. Пока workflow находится в отдельной ветке, её APK можно скачать из артефактов и подписать локально обычным ключом ToneShelf.

Сборки без опции подписания сохраняют APK с суффиксом `-unsigned.apk`. Они подходят для проверки компиляции. Публикация выполняется отдельно, после проверки.

[Синтаксис GitHub Actions](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax) · [Пакеты Android SDK](https://developer.android.com/tools/sdkmanager)
