import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension

plugins {
    alias(libs.plugins.ghostlink.android.app)
    alias(libs.plugins.ghostlink.android.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.kover)
}

// Конфиг Firebase лежит в apps/android/src/dev|prod/google-services.json и в git не попадает (в CI — из секретов).
// Если его нет, сборка всё равно проходит, а приложение работает в демо-режиме (см. README).
googleServices {
    missingGoogleServicesStrategy = com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy.IGNORE
}

android {
    namespace = "io.github.valerait.ghostlink"

    defaultConfig {
        applicationId = "io.github.valerait.ghostlink"
        versionCode = 1
        versionName = "0.7.2" // x-release-please-version
    }

    flavorDimensions += "env"
    productFlavors {
        // Бэкенд в памяти с ботом: без Firebase и без секретов.
        create("demo") {
            dimension = "env"
            applicationIdSuffix = ".demo"
            resValue("string", "app_name", "Ghostlink Demo")
            // Firebase в demo нет: падения никуда не уходят, и mapping-файл выгружать некуда.
            configure<CrashlyticsExtension> { mappingFileUploadEnabled = false }
        }
        // Проект ghostlink-dev: ставится рядом с prod, для разработки и проверки PR.
        create("dev") {
            dimension = "env"
            applicationIdSuffix = ".dev"
            resValue("string", "app_name", "Ghostlink Dev")
        }
        create("prod") {
            dimension = "env"
            resValue("string", "app_name", "Ghostlink")
        }
    }

    buildTypes.configureEach {
        // ./gradlew installDebug -Pghostlink.emulatorHost=10.0.2.2 — работать с локальным Firebase Emulator
        // (см. README). В обычной сборке пусто.
        val emulatorHost = if (name == "debug") providers.gradleProperty("ghostlink.emulatorHost").orNull else null
        buildConfigField("String", "FIREBASE_EMULATOR_HOST", emulatorHost?.let { "\"$it\"" } ?: "null")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        buildConfig = true
        resValues = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// Покрытие считаем на demo-варианте: на нём идут unit-тесты в CI.
kover {
    merge {
        projects(
            ":core:model",
            ":core:domain",
            ":core:crypto",
            ":core:firebase",
            ":core:data",
            ":core:testing",
            ":core:demo",
            ":core:designsystem",
            ":core:ui",
            ":core:platform",
            ":feature:onboarding",
            ":feature:chats",
            ":feature:chat",
            ":feature:friends",
            ":feature:devices",
            ":feature:link",
            ":feature:recovery",
            ":feature:settings",
        )
    }
    currentProject {
        createVariant("ci") {
            add("demoDebug")
        }
    }
    reports {
        filters {
            excludes {
                classes(
                    "*.BuildConfig",
                    "*.ComposableSingletons*",
                )
                annotatedBy("androidx.compose.runtime.Composable", "androidx.compose.ui.tooling.preview.Preview")
            }
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:domain"))
    implementation(project(":core:crypto"))
    implementation(project(":core:data"))
    implementation(project(":core:demo"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":core:platform"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:chats"))
    implementation(project(":feature:chat"))
    implementation(project(":feature:friends"))
    implementation(project(":feature:devices"))
    implementation(project(":feature:link"))
    implementation(project(":feature:recovery"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    // Firebase приходит из core:data через GitLive; BOM держит версии Android SDK актуальными.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    // Падения из dev и prod; стартует вместе с FirebaseApp, поэтому в demo молчит.
    implementation(libs.firebase.crashlytics)
    // Push о новых сообщениях (этап 6): токен устройства и data-сообщения от Worker.
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(project(":core:testing"))
    testImplementation(libs.junit)
    testImplementation(libs.gitlive.firebase.firestore)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.koin.test)
    testImplementation(libs.koin.test.junit4)
}
