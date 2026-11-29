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

// material-mascot (github.com/ravenos-dev/material-mascot) is a sibling checkout
// pulled in as a composite build: its Gradle build compiles the Rust core
// (cargo-ndk) relative to its OWN root, so it can't be a remapped subproject of
// this build. Override the location per checkout with `materialMascot.dir=...`
// in local.properties.
val materialMascotDir: String = java.util.Properties().run {
    val local = file("local.properties")
    if (local.isFile) local.inputStream().use { load(it) }
    getProperty("materialMascot.dir") ?: "../material-mascot"
}
includeBuild(materialMascotDir) {
    dependencySubstitution {
        substitute(module("com.maxmaster.materialmascot:mascot")).using(project(":mascot"))
    }
}
 