import java.util.Properties

// The mpv plugin (2026-12-13): mpv's native libraries (libmpv + its FFmpeg, GPL version 3) as their own small package,
// so Previewarr doesn't carry ~40 MB that most people never use. No code, no icon, nothing to open: Previewarr finds
// it installed (same signing key) and loads mpv from it (app/src/launcherMpv). Got from Settings → System → Plugins.
// Build: android/build.sh :mpvplugin:assembleRelease → mpvplugin/build/outputs/apk/release/mpvplugin-release.apk
plugins {
    alias(libs.plugins.android.application)
}

val keystore = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.petebutty.viewarr.mpv"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.petebutty.viewarr.mpv"
        minSdk = 26
        targetSdk = 34
        // Raise both with every release: Previewarr only offers a release whose versionCode is higher.
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    packaging {
        // Kept as real files on the TV (not inside the APK), so Previewarr can load them from this package's folder.
        jniLibs.useLegacyPackaging = true
    }

    signingConfigs {
        if (keystore.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Must be Previewarr's key: Previewarr won't load mpv from a package signed by anyone else.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation(libs.libmpv) { exclude(group = "org.jetbrains.kotlin") }
}
