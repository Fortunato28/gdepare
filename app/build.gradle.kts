plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

fun property(name: String): String? = providers.gradleProperty(name).orNull

/**
 * Release-style signing with your own key, if it is set up in ~/.gradle/gradle.properties:
 * FINANCE_KEYSTORE (path, default ~/keys/finance.jks), FINANCE_KEYSTORE_PASSWORD, FINANCE_KEY_ALIAS,
 * FINANCE_KEY_PASSWORD. Without them the build is signed with the standard Android debug key,
 * so anyone can build and run the app. Keep using one key for one installation: Android refuses
 * to update an app signed with a different key.
 */
val signingKey: File? = property("FINANCE_KEYSTORE_PASSWORD")?.let {
    file(property("FINANCE_KEYSTORE") ?: "${System.getProperty("user.home")}/keys/finance.jks").takeIf { it.exists() }
}

android {
    namespace = "dev.anton.finance"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Never change after first install (a new id is a new app with an empty database).
        applicationId = "dev.anton.finance"
        minSdk = 33
        // Native libraries (Tesseract) only for 64-bit phones and the emulator. Override with
        // GDEPARE_ABIS=arm64-v8a in ~/.gradle/gradle.properties for a smaller phone-only APK.
        ndk { abiFilters += (property("GDEPARE_ABIS") ?: "arm64-v8a,x86_64").split(",").map { it.trim() } }
        targetSdk = 37
        versionCode = 5
        versionName = "1.0"
    }

    signingConfigs {
        if (signingKey != null) {
            create("own") {
                storeFile = signingKey
                storePassword = property("FINANCE_KEYSTORE_PASSWORD")
                keyAlias = property("FINANCE_KEY_ALIAS")
                keyPassword = property("FINANCE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (signingKey != null) signingConfig = signingConfigs.getByName("own")
            isDebuggable = true
        }
        // The APK published on GitHub Releases: not debuggable (other apps and adb can't read its
        // data), same applicationId and key, so it installs over a debug build of the same key.
        getByName("release") {
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs.getByName("debug")
            isDebuggable = false
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // Migration tests run on the PC under Robolectric, never on the phone.
        unitTests.isIncludeAndroidResources = true
        // Times are shown in the phone's time zone; tests expect Belgrade's, on any machine.
        unitTests.all { it.systemProperty("user.timezone", "Europe/Belgrade") }
    }

    sourceSets {
        // Robolectric only sees the app's merged assets, so the exported schemas
        // ship as (tiny) debug assets for MigrationTestHelper.
        getByName("debug").assets.directories.add("$projectDir/schemas")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

room {
    // Exported schemas are committed; needed for migrations and MigrationTestHelper.
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.mlkit.vision)
    // Bundled model: works offline, no Play Services download.
    implementation(libs.mlkit.barcode.scanning)
    // Bundled Latin text recognition: a third OCR pass, much better than Tesseract on Latin text and digits.
    implementation(libs.mlkit.text.recognition)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.tesseract4android)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}
