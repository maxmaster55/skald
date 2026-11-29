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

### Listening

- **On-device neural TTS narration** — streaming synthesis generates audio sentence by sentence, so playback starts within seconds instead of after a full-book conversion. Nothing leaves your phone.
- **Pluggable engines** — Matcha, Piper, Kitten and Kokoro models downloaded on demand, with measured real-time trade-offs shown in plain language.
- **Audiobook generation** — let analysis run ahead and keep chapters ready before you reach them.

### Ask & Analysis

- **Grounded Q&A about your book** — hybrid keyword + embedding search feeds retrieved passages only, and the model is told to admit when the answer is not there.
- **Local embeddings & RAG** — semantic search runs fully offline; an optional small encoder model upgrades quality without breaking anything.
- **Novel analysis service** — resumable staged pipeline (extraction, chapters, characters, relationships, indexing) on a foreground service.
- **"Previously on…" recaps** — come back to a book after a couple of days and get a short summary of what you last read, the closing lines you saw, and who you have met so far. Only text before your position is read, so it cannot spoil anything; without a model it shows where you left off. Also one tap away from the reader's companion.
- **System One decisions** — fixed-shape judgements (book genre, whether a name is a character, a character's gender) are read from option probabilities in a single forward pass instead of parsing generated text, so they are faster and cannot come back garbled. Needs a `scripts/build-llama.sh` rebuild for the native `nativeDecide`; an older library falls back to normal generation. Ask still uses the full model.

### Companion Bot

- **A living mascot, not a spinner** — the companion mirrors what the app is doing: thinking dots while analyzing, a reading face during narration, dizzy when you shake it.
- **Everywhere at once** — refreshes, empty states, the player and onboarding all share one bot through a stage system, so it never appears twice.
- **Home-screen widget** — the bot loops seamlessly and morphs between expressions right on your launcher.

## Architecture notes

- **Separate mascot library** — `:app` plus [material-mascot](https://github.com/ravenos-dev/material-mascot), a reusable Compose wrapper around a dependency-free Rust renderer, included as a Gradle composite build.
- **Pure time-function animation** — every mascot frame is a pure function of time rendered by the Rust core: deterministic, testable, and free of hidden state.
- **Hilt DI** and **DataStore** preferences throughout; Room persists the library, progress and analysis results.

## Building

```bash
git clone https://github.com/ravenos-dev/material-mascot.git ../material-mascot
cargo install cargo-ndk
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
./gradlew :app:assembleDebug
```

Requires JDK 17+, the Android SDK and NDK (compile/target SDK 36, minSdk 26),
and Rust: material-mascot is built from a sibling checkout (`../material-mascot`,
override with `materialMascot.dir=<path>` in `local.properties`), and its build
compiles the mascot's Rust core with `cargo ndk`. The sherpa-onnx runtime
(~47 MB of native libraries) is not committed; the `downloadSherpaOnnx` Gradle
task fetches it automatically on first build.

## Credits and thanks

Skald stands on two projects worth starring:

- **[Book's Story](https://github.com/Acclorite/book-story)** by Acclorite — the fork base. The reader, parsers and Material You interface Skald is built on come from it.
- **[bloub](https://github.com/jeremy-prt/bloub)** by jeremy-prt (MIT) — the mascot's measured reference implementation; Skald's `material-mascot` module is a Kotlin port of its ideas.

The companion bot takes inspiration from the x.ai Grok avatar; Skald is not affiliated with x.ai.

The System One decision mode is inspired by TypeSafe AI's Jev, and follows the option-letter logit readout of the open re-implementation [JevK5](https://github.com/allebee/jevk5) (Apache-2.0).

Speech synthesis runs on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0).

## License

Licensed under the **GNU General Public License v3.0-only**, inherited from
Book's Story. See [LICENSE](LICENSE).
