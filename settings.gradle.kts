@file:Suppress("UnstableApiUsage")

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
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "Skald"
include(":app")
include(":material-mascot")
// Pinned git submodule; a plain clone needs `git submodule update --init`.
val mascotDir = file("third_party/material-mascot/mascot")
if (!mascotDir.resolve("build.gradle.kts").isFile) {
    throw GradleException(
        "material-mascot submodule missing at $mascotDir: clone with --recurse-submodules " +
            "or run `git submodule update --init`"
    )
}
project(":material-mascot").projectDir = mascotDir
 