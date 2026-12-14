import java.util.Properties

// The Radio plugin: internet radio for Previewarr, as its own small package (no screens, no icon). It answers
// Previewarr's plugin questions (listed at the top of RadioProvider: its page, a search, what plays) from the Radio Browser
// community directory, and keeps the stations you favourite. Got from Settings → System → Plugins.
// Build: android/build.sh :radioplugin:assembleRelease → radioplugin/build/outputs/apk/release/radioplugin-release.apk
plugins {
    alias(libs.plugins.android.application)
}

val keystore = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.petebutty.viewarr.radio"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.petebutty.viewarr.radio"
        minSdk = 26
        targetSdk = 34
        // Raise both with every release: Previewarr only offers a release whose version is higher.
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
            // Must be Previewarr's key: the plugin only answers apps signed with its own key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
}
