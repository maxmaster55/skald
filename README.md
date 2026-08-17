<div align="center">
  <h1>Skald</h1>
  <h3>Turn any book into an audiobook, on your phone, offline</h3>
  <p>Named for the Norse poets who recited the sagas aloud from memory.</p>
</div>

---

Skald reads your books to you using neural text-to-speech that runs entirely on
your device. Nothing is uploaded, nothing is transcribed in the cloud, and no
account is required. Point it at an EPUB, PDF, TXT, FB2, HTML or Markdown file
and press play.

It is built around **streaming synthesis**: a book is never converted up front.
Skald generates a sentence at a time and starts playing within a second, staying
just far enough ahead of the playhead to keep going. You do not wait for a
ten-hour book to render before you can hear the first line.

## Status

Early. The reader and the synthesis engines work and are tested on hardware; the
audio playback service is still being built. See [Roadmap](#roadmap).

## Narration models

Skald ships three engines and lets you choose. They are downloaded on demand —
none is bundled in the APK — and the numbers below were **measured on a Huawei
P40 (Kirin 990)**, not taken from vendor claims.

| Model | Real-time factor | Voices | First audio | Download | License |
|---|---|---|---|---|---|
| **Matcha LJSpeech** | **0.14x** | 1 | 1.0 s | 80 MB | Apache-2.0 |
| **Piper LibriTTS-R** *(default)* | **0.32x** | 904 | 2.0 s | 23 MB | MIT / CC-BY-4.0 |
| **Kitten Nano** | **0.43x** | 8 | 3.3 s | 31 MB | Apache-2.0 |
| **Kokoro 82M** | 1.59–1.90x | 103 | 8.7 s | 147 MB | Apache-2.0 |

Kitten is the smallest and lightest on memory; Matcha the fastest; Piper the
most versatile. All four but Kokoro keep ahead of playback on a 2019 phone.

Real-time factor is seconds of compute per second of audio. **Below 1.0 means
generation outruns playback**, which is what makes listening while a book
converts possible.

Kokoro sounds the best and is the slowest by an order of magnitude. On a Kirin
990 it cannot keep up with playback at all, which is why Piper — not Kokoro — is
the default. This is the single most useful thing measuring on real hardware
told us, and it is the reason the model picker shows the trade-off in plain
language instead of just a name.

## Building

```bash
./gradlew assembleDebug
```

The sherpa-onnx runtime (47 MB of native libraries) is not committed. Gradle
fetches it automatically on first build.

Requires JDK 17+ and Android SDK 36. `minSdk` is 26.

## Roadmap

- [x] Fork, rebrand, EPUB/PDF/TXT/FB2/HTML/MD parsing with chapter detection
- [x] Pluggable `TtsEngine` abstraction with four on-device backends
- [x] On-demand model downloads with a foreground service and progress notification
- [x] Model / voice / speed settings
- [ ] Media3 playback service — background playback, notification controls
- [ ] Sleep timer (settings exist; not yet wired to playback)
- [ ] Sentence-level highlight sync in the reader
- [ ] Character detection — per-speaker voices for dialogue
- [ ] Chapter pre-conversion for the Kokoro tier

## Privacy

Skald requests `INTERNET` for one purpose: downloading voice models you
explicitly ask for. Parsing, synthesis and playback are entirely on-device.

## Credits and licence

Skald is a fork of **[Book's Story](https://github.com/Acclorite/book-story)** by
Acclorite, whose reader, parsers and Material You interface Skald is built on.
Please star the original project.

Speech synthesis runs on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)
(Apache-2.0) by the Next-gen Kaldi team.

Licensed under the **GNU General Public License v3.0**, inherited from Book's
Story. See [LICENSE](LICENSE).
