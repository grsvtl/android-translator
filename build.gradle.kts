// build.gradle.kts (корневой) — объявляем плагины, которые использует модуль app.
// "apply false" значит: только подключить версию, а применить в модуле.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
