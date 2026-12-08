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
    lint {
        // Community translations lag behind English; a missing string falls back to it.
        warning += "MissingTranslation"
        // Pre-existing MissingPermission findings (notification posting); fix, then shrink.
        baseline = file("lint-baseline.xml")
    }
    namespace = "com.skald"
    compileSdk = 36

    testOptions {
        unitTests {
            // Screenshot tests need real fonts and resources in Robolectric.
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.systemProperty("skald.shots.dir", layout.buildDirectory.dir("outputs/roborazzi").get().asFile.path)
            }
        }
    }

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

        // llama.cpp (+ JNI wrapper) is compiled from the third_party/llama.cpp
        // submodule. arm64 only: the CPU kernels target armv8.2-a+dotprod, and
        // LlamaJni degrades to "unavailable" where the library is missing.
        externalNativeBuild {
            cmake {
                abiFilters += "arm64-v8a"
                // Debug-built ggml is too slow to use, and the debug APK is
                // what gets tested on devices.
                // ggml-vulkan calls Vulkan 1.1 entry points that the NDK's
                // libvulkan.so stub only exports from API 28. On 26-27 the
                // library fails to load and LlamaJni reports unavailable.
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_STL=c++_static",
                    "-DANDROID_PLATFORM=android-28"
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../scripts/llama/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    ndkVersion = "27.2.12479018"

    // "full" carries the prebuilt ML runtimes (sherpa-onnx neural TTS, TFLite,
    // MediaPipe, LiteRT-LM). "fdroid" is built only from source plus Maven
    // Central / Google Maven: system TextToSpeech, llama.cpp from source and
    // the built-in embedder. See docs/fdroid.md.
    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
            buildConfigField("boolean", "NEURAL_TTS", "true")
            buildConfigField("boolean", "PREBUILT_ML", "true")
        }
        create("fdroid") {
            dimension = "distribution"
            buildConfigField("boolean", "NEURAL_TTS", "false")
            buildConfigField("boolean", "PREBUILT_ML", "false")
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
            // Library modules (:material-mascot) only publish debug/release,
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

// Only the full flavor links sherpa-onnx; an fdroid build never downloads it.
tasks.matching { it.name.startsWith("preFull") && it.name.endsWith("Build") }
    .configureEach { dependsOn(downloadSherpaOnnx) }

dependencies {
    // Core
    implementation("androidx.core:core-ktx:1.17.0")
    implementation(project(":material-mascot"))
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
    implementation(project(":lazycolumnscrollbar"))

    // Markdown
    implementation("org.commonmark:commonmark:0.26.0")

    // Json
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // On-device neural TTS runtime (Kokoro / Piper / Matcha / VITS).
    // Distributed as a prebuilt AAR from GitHub releases, not Maven Central.
    "fullImplementation"(files(sherpaOnnxAar))

    // tar.bz2 extraction for downloaded voice models
    implementation("org.apache.commons:commons-compress:1.28.0")

    // MediaSession + MediaStyle notification for background playback and
    // lock-screen / headset controls
    implementation("androidx.media:media:1.7.0")

    // On-device sentence embeddings for semantic search over a novel. Model is
    // downloaded separately.
    "fullImplementation"("com.google.mediapipe:tasks-text:0.10.35")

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
    "fullImplementation"("org.tensorflow:tensorflow-lite:2.16.1")
    // Mali-G76 has no usable llama.cpp path (Vulkan 1.2 gate, OpenCL vendor
    // allowlist that exit(1)s). TFLite's own delegate is the one GPU backend
    // this device can actually reach.
    "fullImplementation"("org.tensorflow:tensorflow-lite-gpu:2.16.1")
    // GpuDelegate.Options moved its setters up into GpuDelegateFactory.Options,
    // which ships in this artifact — without it the options builder is on the
    // runtime classpath but not the compile one.
    "fullImplementation"("org.tensorflow:tensorflow-lite-gpu-api:2.16.1")

    // Generation on the GPU. llama.cpp cannot do it on this class of phone —
    // its Vulkan backend demands 1.2 against a Mali that reports 1.1, and its
    // OpenCL backend allowlists Adreno and exit(1)s on everything else.
    // LiteRT-LM reaches the same GPU through plain OpenCL with no vendor gate.
    // arm64 only, which is why the engine has to degrade rather than assume.
    "fullImplementation"("com.google.ai.edge.litertlm:litertlm-android:0.16.1")

    // Fast JVM unit tests (narration logic has no Android dependencies)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    // Fake HTTP server for source request tests (method, path, body)
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // android.jar ships org.json as throwing stubs; tests need the real one
    testImplementation("org.json:json:20240303")
    // In-memory Room for DAO/stage tests on the JVM
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    // Screenshot tests: Compose rendered by Robolectric's native graphics, no device
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.46.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.46.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.9.3")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.9.3")

    // On-device instrumentation (TTS has to be measured on real hardware)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}