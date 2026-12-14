pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipe Extractor (YouTube trailers) is only published on JitPack.
        maven("https://jitpack.io") { content { includeGroupByRegex("com\\.github\\..*") } }
    }
}

rootProject.name = "Viewarr"
include(":app")
// The mpv plugin: mpv's libraries as their own package, for Previewarr (mpvplugin/build.gradle.kts).
include(":mpvplugin")
// The Radio plugin: internet radio as its own package, for Previewarr (radioplugin/build.gradle.kts).
include(":radioplugin")
