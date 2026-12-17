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
        maven("https://jitpack.io")
        maven("https://gitlab.com/api/v4/projects/81628475/packages/maven")
    }
}

rootProject.name = "vlm-voice-changer"
include(":app")
include(":virtumic-core")
include(":privilege-hub")
include(":signal")
