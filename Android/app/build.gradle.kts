plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val builtAt = System.currentTimeMillis()
file("built-at.txt").writeText(builtAt.toString())

android {
    namespace = "com.dragoon.trimplaylist"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dragoon.trimplaylist"
        minSdk = 26
        targetSdk = 35
        versionCode = 37
        versionName = "0.1.30"
        // Same release name can still install over an older 0.1.20 because this code is higher.
        // BUILT_AT lets the update check notice a newer file when the version text did not change.
        buildConfigField("long", "BUILT_AT", "${builtAt}L")
        ndk {
            // Phone ARM plus x86_64 so the same APK can run in Windows Subsystem for Android.
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    val ytdlpAndroid = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$ytdlpAndroid")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$ytdlpAndroid")
}
