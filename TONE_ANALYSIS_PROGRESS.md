# Tone-aware narration: continuation log

## Status — 2026-08-30

The user asked for a future narration feature that determines the emotional
tone of a scene (for example ominous in a scary scene, cheerful in a happy
scene), then directs TTS expression accordingly. They explicitly requested
that implementation **not start** until the outstanding product choices below
are answered.

### Implemented foundation

- `NarrationTone` provides a conservative, fixed vocabulary and maps every
  tone to bounded per-sentence pace/pitch adjustments.
- `ToneAnalysisScope` supports `CURRENT_CHAPTER`, `CHAPTER_BUFFER` (current
  plus two upcoming chapters), and `WHOLE_BOOK`.
- `NarrationSession` now prepares the selected scope before creating its player;
  it never blocks later chapters in chapter-buffer mode.
- `NarrationPlayer` passes the derived pace/pitch per request, which affects
  Android/OEM TTS directly and pacing on neural engines. Unknown lines remain
  neutral.
- Initial classification is an on-device conservative heuristic. A later pass
  will replace/augment it with the downloaded LLM and add progress/cancellation.
- Player now exposes a Tone sheet with enable/disable, current chapter,
  configurable chapter buffer, and whole-book scope. The buffer count is also
  stored as a preference and defaults to two upcoming chapters.
- Neural Sherpa/ONNX load failures now use the installed-engine fallback path,
  preventing an incompatible device backend from making narration unusable.

## Existing relevant architecture

- `NarrationSession` turns `ReaderText` into sentence-level `Utterance`s and
  owns one `NarrationPlayer`.
- `NarrationPlayer` currently sends a `TtsRequest` with text, voice ID, speed,
  and pitch. Pitch is only honoured by Android system TTS; neural voices have
  fixed timbre.
- Character/cast analysis is controlled by `TtsPreferences.characterVoices`
  and `deepCharacterScan`; `CharacterAnalyzerProvider` supplies the optional
  on-device analysis model.
- The session already supports foreground scanning (`primeCast`) and optional
  background refinement (`startDeepScan`). This is the natural integration
  point for tone labels, but it must not block the first sentence.

## Product decisions required from the user

1. **Analysis scope UX:** Should the reader choose one of `current chapter`,
   `next N chapters`, and `whole book`; and what should the default `N` be?
2. **When it runs:** Analyse only after an explicit prefetch tap, automatically
   while listening ahead, or both? Whole-book analysis can be slow/battery
   intensive on a phone.
3. **Tone vocabulary:** Start with a small fixed set (for example neutral,
   warm, cheerful, tense, ominous, sad, angry, tender), or allow model-written
   free-form tone labels? A fixed set is more reliable and testable.
4. **Voice behavior:** Tone must be realised differently per engine. Is it
   acceptable for system TTS to adjust rate/pitch/emphasis while neural models
   may only use available speaker styles (or remain neutral where unsupported)?
5. **Control and privacy:** Should this be opt-in per book and stored only on
   device? Recommended: opt-in, on-device, with a clear `neutral narration`
   fallback.

## Implementation safety requirements

- Cache results by book ID, chapter/content hash, model ID, and tone schema
  version; never redo a full-book scan unnecessarily.
- Give chapter-buffer analysis a cancellable queue and progress: `analysed /
  queued chapters`; playback must always win CPU/model access.
- Keep a neutral fallback for unavailable/failed analysis and do not change a
  sentence already buffered in audio.
- Expose an explicit progress/cancel UI rather than silently heating the phone
  in the background.

## Recent completed work

- Commit `030c7714`: online loading mascot space, live in-player engine switch
  that resumes at the reader position, safe native TTS teardown, and a
  swipe-to-collapse active side mascot status pill.
- Debug APK was installed and clean-launched on phone `VWS0220421002172`.
- `:app:assembleDebug :app:testDebugUnitTest` passed (175 tests).
- A release build was started with `:app:assembleRelease`; it is doing slow
  R8 optimization of bundled TTS/AI dependencies. Check completion before
  starting any other Gradle build. The normal `release` type has no signing
  config in `app/build.gradle.kts`; for direct friend sharing, use the signed
  `release-debug` build type or configure a real release keystore.
