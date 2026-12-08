<div align="center">

# Skald

**An audiobook-first eBook reader with on-device neural TTS — and a living companion bot that reads along with you.**

[![License: GPL-3.0-only](https://img.shields.io/badge/License-GPL--3.0--only-blue.svg)](LICENSE)
[![Platform: Android](https://img.shields.io/badge/platform-Android-3DDC84.svg)](https://github.com/maxmaster55/skald)
[![Language: Kotlin](https://img.shields.io/badge/language-Kotlin-7F52FF.svg)](https://github.com/maxmaster55/skald)

</div>

---

<!--
Maintainers: drop screenshots named exactly as below into `docs/screens/`
(landscape-free, phone-shaped PNGs look best at ~1080×2280).
Until then this table renders as broken-image placeholders on purpose.
-->

| Library | Reader |
| :---: | :---: |
| ![](docs/screens/library.png) | ![](docs/screens/reader.png) |
| **Player** | **Ask** |
| ![](docs/screens/player.png) | ![](docs/screens/ask.png) |

## Features

### Reading

- **Import anything you already have** — EPUB, FB2, PDF, TXT, HTML and Markdown files via the Storage Access Framework, with chapter detection per format.
- **Organized library** — custom categories, reading progress, search and sorting across your collection.
- **A reader you can make yours** — Material You theming, fonts, padding, per-book customization and text selection with highlights and saved quotes.

### Online

- **Online sources and web-novel import** — browse, search and import web novels from Project Gutenberg, WuxiaWorld, WTR-LAB, Genesis, Foxteller, FictionZone, Novelight, StorySeedling, Mvlempyr, Mynovels and the HTML sites in `SiteTables.kt`; chapters download to the phone.
- **Model downloads** — TTS voices and AI models are fetched on demand from Hugging Face and GitHub.
- **Online metadata search** — covers, descriptions and character pictures are looked up on Open Library, AniList, RanobeDB, WebNovelDB and Wikipedia.

### Network use

Skald uses the network only for the three features above. It sends search terms, book titles and character names to those services, and downloads pages, files and images from them. Parsing, narration, audiobook generation, analysis, embeddings and Q&A run on the phone and need no network; book files and the text you read are not uploaded.

### Listening

- **On-device neural TTS narration** — streaming synthesis generates audio sentence by sentence, so playback starts within seconds instead of after a full-book conversion. Synthesis runs on the phone; book text is not sent to any server.
- **Pluggable engines** — Matcha, Piper, Kitten and Kokoro models downloaded on demand, with measured real-time trade-offs shown in plain language.
- **Audiobook generation** — let analysis run ahead and keep chapters ready before you reach them.

### Ask & Analysis

- **Grounded Q&A about your book** — hybrid keyword + embedding search feeds retrieved passages only, and the model is told to admit when the answer is not there.
- **Local embeddings & RAG** — semantic search runs fully offline; an optional small encoder model upgrades quality without breaking anything.
- **Novel analysis service** — resumable staged pipeline (extraction, chapters, characters, relationships, indexing) on a foreground service.

### Companion Bot

- **A living mascot, not a spinner** — the companion mirrors what the app is doing: thinking dots while analyzing, a reading face during narration, dizzy when you shake it.
- **Everywhere at once** — refreshes, empty states, the player and onboarding all share one bot through a stage system, so it never appears twice.
- **Home-screen widget** — the bot loops seamlessly and morphs between expressions right on your launcher.

## Architecture notes

- **Two modules** — `:app` plus [`:material-mascot`](https://github.com/ravenos-dev/material-mascot), a reusable Compose mascot engine kept separate from app code.
- **Pure time-function animation** — the bot's motion is a pure `sample(t)` function of time: deterministic, testable, and free of hidden state.
- **Hilt DI** and **DataStore** preferences throughout; Room persists the library, progress and analysis results.

## Building

The toolchain is pinned by a Nix flake (`flake.nix` + `flake.lock`): JDK 17,
the Android SDK (platform 36, build-tools 35.0.0, platform-tools, NDK
27.2.12479018), Rust with the Android targets, and cargo-ndk. The dev shell
exports `JAVA_HOME`, `ANDROID_HOME`/`ANDROID_SDK_ROOT` and `ANDROID_NDK_HOME`,
so no `local.properties` is needed.

```bash
git clone --recurse-submodules https://github.com/maxmaster55/skald.git
cd skald
nix develop
./gradlew :app:assembleDebug
```

`:material-mascot` is the git submodule `third_party/material-mascot`
(already cloned a repo without `--recurse-submodules`? run
`git submodule update --init`). Its Rust core is built by cargo with
`--locked` against its committed `Cargo.lock`.

Updating the pins:

```bash
# move the mascot to a newer commit, then commit the submodule pointer
git -C third_party/material-mascot fetch && git -C third_party/material-mascot checkout <commit>
git add third_party/material-mascot

# refresh nixpkgs / rust-overlay, then commit flake.lock
nix flake update

# after changing any Gradle dependency or plugin version, rewrite and commit
# the lockfiles in gradle/dependency-locks/ (one worker: two variants' KSP
# runs in parallel crash the KSP2 analysis API)
./gradlew :app:assembleDebug :app:assembleShrunk --write-locks --max-workers=1
```

`:app:assembleShrunk` builds the debug app (same id and signing, so it
installs over it) with R8 and resource shrinking. Its keep rules are in
`app/proguard-rules.pro`; R8 breakage only shows at run time, so try it on a
device before relying on it.

Without Nix: JDK 17, the Android SDK above (point `sdk.dir` in
`local.properties` at it), Rust with the `aarch64-linux-android`,
`armv7-linux-androideabi` and `x86_64-linux-android` targets, `cargo-ndk`,
and `ANDROID_NDK_HOME` set to NDK 27.2.12479018.

The APK ships `arm64-v8a` native libraries only (`abiFilters` in
`app/build.gradle.kts`). The mascot's cargo build still compiles all three
targets above, so they stay required; packaging drops the other two.

The sherpa-onnx runtime (~47 MB of native libraries) is not committed; the
`downloadSherpaOnnx` Gradle task fetches it on first build and fails unless its
SHA-256 matches `sherpaOnnxSha256` in `app/build.gradle.kts`.

## Credits and thanks

Skald stands on two projects worth starring:

- **[Book's Story](https://github.com/Acclorite/book-story)** by Acclorite — the fork base. The reader, parsers and Material You interface Skald is built on come from it.
- **[bloub](https://github.com/jeremy-prt/bloub)** by jeremy-prt (MIT) — the mascot's measured reference implementation; Skald's `material-mascot` module is a Kotlin port of its ideas.

The companion bot takes inspiration from the x.ai Grok avatar; Skald is not affiliated with x.ai.

Speech synthesis runs on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0).

## License

Licensed under the **GNU General Public License v3.0-only**, inherited from
Book's Story. See [LICENSE](LICENSE).
