import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    // kotlinx-serialization was on the classpath as a *library* with no compiler
    // plugin, so @Serializable generated nothing and every encode/decode failed
    // at runtime with "Serializer for class X is not found".
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("kotlin-parcelize")
    id("com.mikepenz.aboutlibraries.plugin")
    id("androidx.room")
}

android {
    namespace = "com.skald"
    testOptions {
        // Robolectric needs merged resources and the manifest on the classpath.
        unitTests.isIncludeAndroidResources = true
    }
    compileSdk = 36

    // Default configuration
    defaultConfig {
        applicationId = "com.skald"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "1.8.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }

        // sherpa-onnx ships native libs for these ABIs. Dropping x86 keeps the
        // APK from carrying an emulator-only 40 MB.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Build types configuration
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }

        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = false

            proguardFiles("proguard-rules.pro")
        }

        create("release-debug") {
            initWith(getByName("release"))
            applicationIdSuffix = ".release.debug"
            signingConfig = signingConfigs.getByName("debug")
            // Library modules (material-mascot) only publish debug/release,
            // so resolve this custom type against those.
            matchingFallbacks.addAll(listOf("release", "debug"))
        }
    }

    // Kotlin configuration
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // Room configuration
    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
    room {
        schemaDirectory("$projectDir/schemas")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/gradle/incremental.annotation.processors"
        }
    }
}

// About Libraries configuration
aboutLibraries {
    registerAndroidTasks = false
    prettyPrint = true

    filterVariants = arrayOf("debug", "release", "release-debug")
    excludeFields = arrayOf("generated", "funding", "description")
}

// The sherpa-onnx Android runtime is published as a prebuilt AAR on GitHub
// releases, not to Maven Central, so it is fetched on demand rather than
// committed — it is 47 MB of native libraries.
val sherpaOnnxVersion = "1.13.5"
val sherpaOnnxAar = layout.projectDirectory.file("libs/sherpa-onnx-$sherpaOnnxVersion.aar")

val downloadSherpaOnnx by tasks.registering {
    val target = sherpaOnnxAar.asFile
    // Only plain values may cross into the execution phase; capturing `logger`
    // or `uri()` here would break Gradle's configuration cache.
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
        "v$sherpaOnnxVersion/sherpa-onnx-$sherpaOnnxVersion.aar"
    outputs.file(target)
    onlyIf { !target.exists() }
    doLast {
        target.parentFile.mkdirs()
        println("Downloading sherpa-onnx from $url")
        URI(url).toURL().openStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }
}

tasks.named("preBuild") { dependsOn(downloadSherpaOnnx) }

// Bundled wasm plugins, compiled to JVM bytecode at build time with Chicory's
// build-time compiler (D8 then dexes it): the interpreter runs them 10x+
// slower. Downloaded plugins still use the interpreter. See docs/plugins.md.
val chicoryAot: Configuration by configurations.creating
val chicoryAotDir = layout.buildDirectory.dir("generated/chicory-aot")
val compileBundledPlugins by tasks.registering(Exec::class) {
    // Locals only: the configuration cache cannot serialize build-script references.
    val plugins = layout.projectDirectory.dir("src/main/assets/plugins").asFile
    val script = rootProject.layout.projectDirectory.file("scripts/ChicoryAot.java").asFile
    val out = chicoryAotDir.get().asFile
    val compilerClasspath: FileCollection = chicoryAot
    inputs.files(fileTree(plugins) { include("*/plugin.wasm") })
    inputs.file(script)
    inputs.files(compilerClasspath)
    outputs.dir(out)
    executable = File(System.getProperty("java.home"), "bin/java").path
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("-cp", compilerClasspath.asPath, script.path, plugins.path, File(out, "classes").path, File(out, "sources").path)
    })
    doFirst { out.deleteRecursively() }
}
val bundledPluginsJar by tasks.registering(Jar::class) {
    dependsOn(compileBundledPlugins)
    from(chicoryAotDir.map { it.dir("classes") })
    archiveFileName.set("bundled-plugins-aot.jar")
    destinationDirectory.set(layout.buildDirectory.dir("generated/chicory-aot-jar"))
}
android.sourceSets["main"].java.srcDir(chicoryAotDir.map { it.dir("sources") })
tasks.named("preBuild") { dependsOn(compileBundledPlugins) }

dependencies {
    // Core
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("com.maxmaster.materialmascot:mascot:1.0.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.activity:activity-compose:1.11.0")

    // Compose BOM libraries
    // Compose BOM was eliminated - it is recognized as Closed Source in AboutLibraries..
    // although it is not.
    implementation("androidx.compose.foundation:foundation:1.9.3")
    implementation("androidx.compose.animation:animation:1.9.3")
    implementation("androidx.compose.animation:animation-android:1.9.3")
    implementation("androidx.compose.foundation:foundation-layout:1.9.3")
    implementation("androidx.compose.ui:ui:1.9.3")
    implementation("androidx.compose.ui:ui-graphics:1.9.3")
    implementation("androidx.compose.ui:ui-android:1.9.3")
    implementation("androidx.compose.material3:material3:1.5.0-alpha06")
    implementation("androidx.compose.material3:material3-window-size-class:1.4.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.material:material:1.9.3")

    // All dependencies
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("com.google.accompanist:accompanist-swiperefresh:0.36.0")

    // Dagger - Hilt
    implementation("com.google.dagger:hilt-android:2.57.2")
    ksp("com.google.dagger:hilt-android-compiler:2.57.2")
    implementation("com.google.dagger:hilt-compiler:2.57.2")
    ksp("androidx.hilt:hilt-compiler:1.2.0")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")

    // Room
    implementation("androidx.room:room-runtime:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    // Kotlin Extensions and Coroutines support for Room
    implementation("androidx.room:room-ktx:2.7.2")

    // Datastore (Settings)
    implementation("androidx.datastore:datastore-preferences:1.1.7")

    // Splash Screen API
    implementation("androidx.core:core-splashscreen:1.0.1")

    // Living launcher icon: hourly wink/open toggle
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // SAF
    implementation("com.anggrayudi:storage:2.2.0")

    // PDF parser
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // EPUB parser
    implementation("org.jsoup:jsoup:1.21.2")

    // Language Switcher
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.appcompat:appcompat-resources:1.7.1")

    // Coil for loading images
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Open source libraries
    implementation("com.mikepenz:aboutlibraries-core:11.4.0")
    implementation("com.mikepenz:aboutlibraries-compose-m3:11.4.0")

    // Drag & Drop
    implementation("sh.calvin.reorderable:reorderable:2.4.3")

    // Scrollbar
    implementation("com.github.nanihadesuka:LazyColumnScrollbar:2.2.0")

    // Markdown
    implementation("org.commonmark:commonmark:0.26.0")

    // Json
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // On-device neural TTS runtime (Kokoro / Piper / Matcha / VITS).
    // Distributed as a prebuilt AAR from GitHub releases, not Maven Central.
    implementation(files(sherpaOnnxAar))

    // tar.bz2 extraction for downloaded voice models
    implementation("org.apache.commons:commons-compress:1.28.0")

    // MediaSession + MediaStyle notification for background playback and
    // lock-screen / headset controls
    implementation("androidx.media:media:1.7.0")

    // On-device sentence embeddings for semantic search over a novel. Model is
    // downloaded separately.
    implementation("com.google.mediapipe:tasks-text:0.10.35")

    // TensorFlow Lite runtime (includes NNAPI delegate) for NPU-accelerated
    // embeddings.
    //
    // 2.16.1 rather than 2.9.0 because 2.9 is from 2022 and cannot parse the
    // quantized exports that are the only ones an NPU will take: loading a
    // current fp16 or int8 MiniLM failed outright with "Didn't find op for
    // builtin opcode 'GATHER_ND' version '5'". It also gains setForceBackend,
    // which is how the GPU delegate is pinned to OpenCL instead of falling back
    // to GL compute shaders.
    //
    // tensorflow-lite-support is deliberately gone rather than upgraded. Its
    // TensorBuffer only ever implemented FLOAT32 and UINT8, so asking it for the
    // INT32 tensors a BERT encoder takes threw on every call — silently, once
    // per embedding — and nothing here uses it any more.
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    // Mali-G76 has no usable llama.cpp path (Vulkan 1.2 gate, OpenCL vendor
    // allowlist that exit(1)s). TFLite's own delegate is the one GPU backend
    // this device can actually reach.
    implementation("org.tensorflow:tensorflow-lite-gpu:2.16.1")
    // GpuDelegate.Options moved its setters up into GpuDelegateFactory.Options,
    // which ships in this artifact — without it the options builder is on the
    // runtime classpath but not the compile one.
    implementation("org.tensorflow:tensorflow-lite-gpu-api:2.16.1")

    // Generation on the GPU. llama.cpp cannot do it on this class of phone —
    // its Vulkan backend demands 1.2 against a Mali that reports 1.1, and its
    // OpenCL backend allowlists Adreno and exit(1)s on everything else.
    // LiteRT-LM reaches the same GPU through plain OpenCL with no vendor gate.
    // arm64 only, which is why the engine has to degrade rather than assume.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")

    // WASM plugin runtime: Chicory is a pure-JVM interpreter (no NDK, no JIT),
    // so plugins run sandboxed on every ABI. See docs/plugins.md.
    implementation("com.dylibso.chicory:runtime:1.7.5")
    chicoryAot("com.dylibso.chicory:build-time-compiler:1.7.5")
    implementation(files(bundledPluginsJar))
    // http_get for source plugins. Already on the classpath through Coil;
    // declared because the plugin host uses it directly.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Fast JVM unit tests (narration logic has no Android dependencies)
    testImplementation("junit:junit:4.13.2")
    // Runs the analysis stages against a real in-memory Room database on the
    // JVM, so pipeline behaviour can be tested without a device.
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.6.1")
    // wat2wasm on the JVM, so plugin tests carry their modules as WAT text.
    testImplementation("com.dylibso.chicory:wabt:1.7.5")
    // Runtime (JVM-only) compiler, to test compiled-machine handling without bundled plugins.
    testImplementation("com.dylibso.chicory:compiler:1.7.5")

    // On-device instrumentation (TTS has to be measured on real hardware)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}