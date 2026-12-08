# F-Droid readiness

Status: **buildable from source.** The `fdroid` product flavor
(`./gradlew assembleFdroidRelease`) needs only Maven Central, Google Maven and
the git submodules. The prebuilt ML runtimes (sherpa-onnx, TensorFlow Lite,
MediaPipe, LiteRT-LM) are linked only by the `full` flavor. The fdroid flavor
narrates with the system `TextToSpeech` engine and runs llama.cpp built from
source. There are no Play services, Firebase, Crashlytics or closed AARs in
either flavor.

| | `full` | `fdroid` |
|---|---|---|
| Narration | sherpa-onnx neural voices + system TTS | system `TextToSpeech` |
| LLM | llama.cpp (GGUF) + LiteRT-LM (`.task`/`.litertlm`) | llama.cpp (GGUF) |
| Embeddings | built-in, GGUF (BGE, default), TFLite, MediaPipe | built-in, GGUF (BGE, default) |

- applicationId: `com.skald` (`app/build.gradle.kts`)
- License: GPL-3.0-only (fork of [Book's Story](https://github.com/Acclorite/book-story), see `NOTICE`)
- Metadata: `fastlane/metadata/android/en-US/` (title, short and full description, changelog for versionCode 14).
  It has no screenshots yet. Book's Story's screenshots and badges were removed because they show a different app.

## Native and prebuilt dependencies

| Dependency | What it does | Chosen replacement | Status |
|---|---|---|---|
| `third_party/opencl/.../libOpenCL.so` | ggml OpenCL link stub (vendor Mali blob) | dropped. ggml uses Vulkan, otherwise the CPU | **done** |
| `libskald_llama.so` (llama.cpp + JNI) | GGUF LLM / BGE embeddings | Gradle `externalNativeBuild` → `scripts/llama/CMakeLists.txt`; llama.cpp is the submodule `third_party/llama.cpp` at tag `b10472`. Vulkan headers come from the `third_party/Vulkan-Headers` and `third_party/SPIRV-Headers` submodules (v1.3.275, matching NDK 27); `glslc` comes from the NDK's `shader-tools`. arm64-v8a only, linked at API 28 (Vulkan 1.1). On API 26-27 it does not load and `LlamaJni` reports unavailable. `scripts/build-llama.sh` is no longer needed. | **done** (both flavors) |
| sherpa-onnx 1.13.5 AAR (+ onnxruntime) | neural TTS (Kokoro, Piper, Matcha, Kitten) | `full` only (`fullImplementation`; the download task runs only for `full`). `fdroid` uses system `TextToSpeech`. A later option is a source build via sherpa-onnx's CMake/NDK scripts as an F-Droid `srclib`. | **done** (flavor split) |
| `org.tensorflow:tensorflow-lite{,-gpu,-gpu-api}:2.16.1` | MiniLM embeddings via NNAPI / GPU | `full` only. In `fdroid`, TFLite models are hidden from the picker and BGE GGUF via llama.cpp is the default. | **done** (flavor split) |
| `com.google.mediapipe:tasks-text:0.10.35` | text embedder | `full` only, hidden in `fdroid` | **done** (flavor split) |
| `com.google.ai.edge.litertlm:litertlm-android:0.16.1` | GPU LLM generation | `full` only. In `fdroid`, `.task`/`.litertlm` bundles report unsupported and llama.cpp generates. | **done** (flavor split) |
| `com.github.nanihadesuka:LazyColumnScrollbar:2.2.0` (JitPack) | Compose scrollbars | built from source: submodule `third_party/LazyColumnScrollbar` (tag 2.2.0, MIT) compiled by `libs/lazycolumnscrollbar`. JitPack removed from `settings.gradle.kts`. | **done** |
| `material-mascot` | companion bot | submodule `libs/material-mascot` at `5d6e0e0` (pure Kotlin, MIT) | **done** |
| `gradle/wrapper/gradle-wrapper.jar` | Gradle wrapper | standard; F-Droid verifies it | ok |

Models (voices, embedders, LLMs) are not shipped. The user picks them in-app and
they are downloaded from GitHub (k2-fsa/sherpa-onnx releases), Hugging Face, and
`storage.googleapis.com/mediapipe-models`. These are data, not code, but they are
fetched from third parties, so the listing should mention it (no anti-feature
needed while every download is opt-in).

## Other source changes made for F-Droid

- NovelCool and Rulate client keys were removed from the code. The user enters
  them under Settings > Browse > Sources, and each source stays disabled until
  its key is set (`data/source/SourceKeys.kt`).

## Draft metadata (`metadata/com.skald.yml`)

```yaml
Categories:
  - Reading
License: GPL-3.0-only
AuthorName: Youssef Elkashef
SourceCode: https://github.com/maxmaster55/skald
IssueTracker: https://github.com/maxmaster55/skald/issues
Changelog: https://github.com/maxmaster55/skald/releases

AutoName: Skald

RepoType: git
Repo: https://github.com/maxmaster55/skald.git

Builds:
  - versionName: 1.8.0
    versionCode: 14
    commit: v1.8.0
    subdir: app
    submodules: true
    gradle:
      - fdroid
    ndk: 27.2.12479018
    sudo:
      - apt-get update
      - apt-get install -y build-essential  # host compiler for ggml's vulkan-shaders-gen

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 1.8.0
CurrentVersionCode: 14
```

## Open items

1. Reproducibility: not yet checked with `apksigcopier` against an F-Droid
   build server build. There is no upstream release signing config yet.
2. Screenshots: none of Skald exist yet. Add them to
   `fastlane/metadata/android/en-US/images/phoneScreenshots/`.
3. Optional: build sherpa-onnx (+ onnxruntime) from source so neural voices
   can ship in the F-Droid build too.
4. The fdroid APK carries llama.cpp for arm64-v8a only. armeabi-v7a devices
   get system TTS and the built-in embedder.
