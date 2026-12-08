# F-Droid readiness

Status: **not ready yet.** The tip has no vendor blobs and no proprietary
SDKs (no Play services, Firebase, Crashlytics or closed AARs). Three native
dependencies still come in prebuilt (sherpa-onnx, TensorFlow Lite, MediaPipe /
LiteRT-LM). F-Droid builds native code from source, so those three are the
open blockers.

- applicationId: `com.skald` (`app/build.gradle.kts`)
- License: GPL-3.0-only (fork of [Book's Story](https://github.com/Acclorite/book-story), see `NOTICE`)
- Metadata: `fastlane/metadata/android/en-US/` (title, short and full description, changelog for versionCode 14).
  It has no screenshots yet. Book's Story's screenshots and badges were removed because they show a different app.

## Native and prebuilt dependencies

| Dependency | What it does | How it gets in | Replacement / plan | Status |
|---|---|---|---|---|
| `third_party/opencl/lib/arm64-v8a/libOpenCL.so` | link stub for ggml's OpenCL backend | **vendor Mali blob pulled from a device** | **Dropped.** ggml's OpenCL backend is off (`GGML_OPENCL OFF`); llama.cpp uses Vulkan, otherwise the CPU. The Khronos headers went with it. | **done** |
| `libskald_llama.so` (llama.cpp + JNI) | GGUF LLM / BGE embeddings | built from source by `scripts/build-llama.sh` (NDK + CMake; llama.cpp is fetched by tag). Not in git, and **not part of the Gradle build**: without it `LlamaJni` fails to load and the app falls back to LiteRT-LM / MediaPipe / hashing embeddings. | Wire into Gradle `externalNativeBuild` (or an F-Droid `build:` step that runs the script). Needs `glslc` + SPIRV-Headers for Vulkan. Both are free and in the NDK / Debian. | not done |
| sherpa-onnx 1.13.5 AAR (+ onnxruntime) | neural TTS (Kokoro, Piper, Matcha, Kitten) | **prebuilt AAR** downloaded by the `downloadSherpaOnnx` task from GitHub releases (Apache-2.0) | Build from source with sherpa-onnx's `build-android-arm64-v8a.sh` (CMake/NDK; it builds onnxruntime too, or uses a static onnxruntime built from source). The system `TextToSpeech` engine already works as the fallback narrator, so a "lite" flavour without sherpa is the other option. | not done |
| `org.tensorflow:tensorflow-lite{,-gpu,-gpu-api}:2.16.1` | MiniLM embeddings via NNAPI / GPU delegate | Maven Central, contains prebuilt `.so` | Build TFLite from source (Bazel/CMake, Apache-2.0), or drop it: the same model also runs through llama.cpp (BGE GGUF) on CPU/Vulkan. | not done |
| `com.google.mediapipe:tasks-text:0.10.35` | text embedder | Maven, prebuilt `.so` | Drop. It duplicates the TFLite / llama.cpp embedding paths, and `HashingEmbeddingEngine` is the CPU fallback with no model. | not done |
| `com.google.ai.edge.litertlm:litertlm-android:0.16.1` | GPU LLM generation | Maven, prebuilt `.so` | Build from source ([LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), Apache-2.0, Bazel) or drop and use llama.cpp CPU/Vulkan. | not done |
| `material-mascot` | companion bot | git submodule `libs/material-mascot`, pinned to `5d6e0e0` (pure Kotlin, MIT) | Built from source by Gradle. Later mascot versions render in Rust (cargo), which F-Droid can also build. | **done** |
| `gradle/wrapper/gradle-wrapper.jar` | Gradle wrapper | standard | F-Droid verifies or replaces it | ok |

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
    sudo:
      - apt-get update
      - apt-get install -y glslc spirv-headers
    gradle:
      - yes
    ndk: 27.2.12479018
    prebuild:
      # replace the AAR download with a source build (blocker 2)
      - sed -i -e '/dependsOn(downloadSherpaOnnx)/d' build.gradle.kts
    build:
      - ../scripts/build-llama.sh
    scanignore:
      - app/libs

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 1.8.0
CurrentVersionCode: 14
```

## Open blockers

1. sherpa-onnx comes in as a prebuilt AAR. Build it (and onnxruntime) from
   source in a `srclibs` entry, or ship an F-Droid flavour that narrates with
   system TTS only.
2. TensorFlow Lite, MediaPipe tasks-text and LiteRT-LM are Maven artifacts with
   prebuilt native code. Build them from source, or drop them in an F-Droid
   flavour (llama.cpp + the hashing embedder cover the features, and fall back
   to the CPU).
3. `libskald_llama.so` is not built by Gradle. Hook `scripts/build-llama.sh`
   into the build (and pin llama.cpp by commit hash for reproducibility).
4. Reproducible release: no release signing config or `v*` tag exists yet.
   Add a tagged release, `dependenciesInfo { includeInApk = false }`, and check
   with `apksigcopier` against an F-Droid build.
5. Screenshots: none of Skald exist yet. Add them to
   `fastlane/metadata/android/en-US/images/phoneScreenshots/`.
