import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.alen.musicapp"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.alen.musicapp"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Only the phone's architecture: yt-dlp ships a Python runtime per ABI, so this keeps the APK small.
        ndk { abiFilters += "arm64-v8a" }
    }

    // youtubedl-android runs native binaries that must be extracted to disk.
    packaging { jniLibs { useLegacyPackaging = true } }

    // The release APK for friends is signed with the key in ../SKRATCH_chiavi, outside the repository so it never
    // reaches GitHub; without that folder the release is built unsigned.
    val keyFile = rootProject.file("../SKRATCH_chiavi/keystore.properties")
    signingConfigs {
        if (keyFile.exists()) create("release") {
            val key = Properties().apply { keyFile.inputStream().use { load(it) } }
            storeFile = file(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            // Off: the release is the same code as the tested debug build (it can't be tried on the phone
            // without uninstalling the debug app and losing its data, since the signatures differ).
            optimization { enable = false }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.youtubedl.android)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.coil.compose)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}