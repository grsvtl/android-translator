// app/build.gradle.kts — настройки сборки самого приложения.
import java.util.Properties

plugins {
    alias(libs.plugins.android.application) // это Android-приложение (Kotlin в AGP 9 встроен)
    alias(libs.plugins.kotlin.compose)      // компилятор для Jetpack Compose (UI-код)
}

android {
    namespace = "com.petproject.voicetranslator"
    compileSdk = 37 // с какой версией Android SDK компилируем (установлена 37)

    defaultConfig {
        applicationId = "com.petproject.voicetranslator" // уникальное имя приложения на телефоне
        minSdk = 33     // минимум Android 13 — там есть офлайн-распознавание речи
        targetSdk = 37  // под какую версию Android приложение "заточено"
        versionCode = 6        // номер сборки (целое, растёт с каждым релизом)
        versionName = "1.1"    // версия, которую видит пользователь
    }

    // Ключ подписи release берём из keystore.properties (файл не попадает в git).
    val keystoreFile = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreFile.exists()) {
            val props = Properties().apply { keystoreFile.inputStream().use { load(it) } }
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8: убирает неиспользуемый код и ресурсы — APK становится меньше.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            // Только 64-битные ARM-процессоры (почти все современные телефоны, в т.ч. ваш и брата).
            // Без остальных архитектур APK в несколько раз меньше.
            ndk { abiFilters += "arm64-v8a" }
        }
        // "qa" — то же, что release (сжатый код), но подписан отладочным ключом.
        // Нужен, чтобы проверить сжатую версию на телефоне поверх debug, не удаляя её.
        create("qa") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true // включаем Jetpack Compose
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)       // запуск Compose-экрана из Activity
    implementation(platform(libs.androidx.compose.bom))  // согласованные версии Compose
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)      // готовые красивые элементы (Material 3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.mlkit.translate)                 // офлайн-перевод (Google ML Kit)
    implementation(libs.kotlinx.coroutines.play.services)
    debugImplementation(libs.androidx.compose.ui.tooling) // предпросмотр в Android Studio
}
