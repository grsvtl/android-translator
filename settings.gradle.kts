// settings.gradle.kts — общие настройки проекта:
// откуда скачивать библиотеки и из каких модулей состоит проект.
pluginManagement {
    repositories {
        google()            // библиотеки Google/Android
        mavenCentral()      // общий репозиторий Java/Kotlin-библиотек
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "VoiceTranslator"
include(":app") // единственный модуль — само приложение (папка app/)
