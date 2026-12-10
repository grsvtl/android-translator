# Переводчик: офлайн-перевод голоса на Android

Приложение слушает речь и в реальном времени показывает распознанный текст и его перевод.
Работает **без интернета** и на **бесплатных** технологиях.

## Возможности
- Распознавание речи на устройстве: встроенный `SpeechRecognizer` Android (`createOnDeviceSpeechRecognizer`).
- Перевод на устройстве: [Google ML Kit Translation](https://developers.google.com/ml-kit/language/translation).
- Языки: русский, английский, румынский, немецкий.
- Живой блок: оригинал и перевод показываются, пока вы говорите. После «Стоп» весь текст сохраняется одной записью.
- История: хранится на телефоне, у записей есть дата, кнопки «Копировать» и «Удалить», можно удалить записи старше 7, 30 или 90 дней.
- Настройки: без звука начала и конца записи, скачать все модели, сохранять историю.

## Требования
- Android 13+ (minSdk 33). Офлайн-распознавание речи гарантированно есть начиная с этой версии.
- Один раз нужен интернет: скачать модели перевода (~30 МБ на язык) и офлайн-пакеты распознавания речи.

## Стек
Kotlin, Jetpack Compose (Material 3), Gradle Kotlin DSL, AGP 9.5, compileSdk/targetSdk 37.

## Сборка
Нужен Android Studio (в нём есть JDK) или JDK 17+ и Android SDK.

```bash
# путь к SDK в local.properties (файл не хранится в git)
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties

./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease   # подписанный release (нужен keystore, см. ниже)
```

## Подпись release
Ключа подписи **нет в репозитории**, он хранится отдельно. Чтобы собрать release, положите
в корень проекта файл `keystore.properties`:

```properties
storeFile=keystore/translator-release.jks
storePassword=ВАШ_ПАРОЛЬ
keyAlias=translator
keyPassword=ВАШ_ПАРОЛЬ
```

Без этого файла release соберётся неподписанным.

## Структура кода
`app/src/main/java/com/petproject/voicetranslator/`:
- `MainActivity.kt`: главный экран.
- `SettingsScreen.kt`: экран настроек.
- `SpeechRecognitionManager.kt`: распознавание речи.
- `TranslationManager.kt`: перевод ML Kit и история.
- `HistoryStore.kt`: сохранение истории в файл.
- `AppSettings.kt`: настройки.
- `SpeechLanguage.kt`: список языков.
