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
    }
}

rootProject.name = "Skald"
include(":app")
include(":material-mascot")
project(":material-mascot").projectDir = file("libs/material-mascot/mascot")
include(":lazycolumnscrollbar")
project(":lazycolumnscrollbar").projectDir = file("libs/lazycolumnscrollbar")
