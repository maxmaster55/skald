// LazyColumnScrollbar (MIT, github.com/nanihadesuka/LazyColumnScrollbar) is
// published only on JitPack. F-Droid builds from Maven Central / Google Maven
// plus source, so the pinned tag (git submodule third_party/LazyColumnScrollbar)
// is compiled here instead of being downloaded as a JitPack artifact.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val upstream = rootProject.file("third_party/LazyColumnScrollbar/lib/src/main")

android {
    namespace = "my.nanihadesuka.lazycolumnscrollbar"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].apply {
        manifest.srcFile(upstream.resolve("AndroidManifest.xml"))
        java.srcDirs(upstream.resolve("java"))
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("androidx.compose.material:material:1.9.3")
    implementation("androidx.compose.ui:ui:1.9.3")
    implementation("androidx.compose.ui:ui-tooling-preview:1.9.3")
}
