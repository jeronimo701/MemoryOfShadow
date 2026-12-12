# Сборка «Памяти Евы» 1.13

- JDK 17, Android SDK Platform 36 и Gradle 8.11.1. Укажите Android SDK через `ANDROID_HOME` или локальный `sdk.dir`, не добавляя локальные настройки в Git.
- Команда: `./gradlew :app:assembleRelease :app:lintVitalRelease`. На Windows используйте `gradle.bat` из Gradle 8.11.1, если нет скрипта wrapper для Windows. После первичного скачивания зависимостей добавьте `--offline`.
- Выход: `app/build/outputs/apk/release/app-release-unsigned.apk`. Пакет `ru.nanospora.evashadow.notebook`, versionName `1.13`, versionCode `319`; ABI arm64-v8a и x86_64.
- Для обновления опубликованного приложения APK должен быть подписан тем же издателем. Сначала выполните zipalign, затем apksigner. Проверяйте подпись и контрольную сумму итогового APK. Закрытые ключи не входят в исходники.

Блокнотик может распознавать речь своей локальной моделью без приложений-спутников. Для общей модели из Мешочка или отдельного сервиса Тени подписи должны быть совместимы.
