// Dependency locking: every resolved configuration, including plugin classpaths,
// is pinned by the lockfiles in gradle/dependency-locks/. They live here rather
// than next to each project so regenerating them never dirties the
// third_party/material-mascot submodule. Regenerate with:
//   ./gradlew :app:assembleDebug --write-locks
val lockDir = layout.projectDirectory.dir("gradle/dependency-locks")

buildscript {
    configurations.classpath { resolutionStrategy.activateDependencyLocking() }
    dependencyLocking { lockFile.set(file("gradle/dependency-locks/root-buildscript.lockfile")) }
}

plugins {
    id("com.android.application") version "8.11.1" apply false
    id("org.jetbrains.kotlin.android") version "2.2.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.0" apply false
    id("com.google.devtools.ksp") version "2.2.0-2.0.2" apply false
    id("com.google.dagger.hilt.android") version "2.57.2" apply false
    id("com.mikepenz.aboutlibraries.plugin") version "11.1.3" apply false
    id("androidx.room") version "2.6.1" apply false
}

subprojects {
    val name = project.name
    buildscript.configurations.named("classpath") { resolutionStrategy.activateDependencyLocking() }
    buildscript.dependencyLocking { lockFile.set(lockDir.file("$name-buildscript.lockfile")) }
}

allprojects {
    val name = project.name
    dependencyLocking {
        lockAllConfigurations()
        lockFile.set(lockDir.file("$name.lockfile"))
    }
}
