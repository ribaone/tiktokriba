pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "tikriba"

// The code that runs inside TikTok: hooks, settings, features, UI.
include(":mod")
// The desktop tool that puts :mod into an official TikTok apk.
include(":patcher")
