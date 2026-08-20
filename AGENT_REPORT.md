# Agent Report: B1-B3 Audio TTS Coordination

## Changes Summary

Only one file was modified: `app/src/main/java/com/skald/data/audiobook/AudiobookGenerator.kt`

### B1: Shared TtsEngine between live narration and audiobook generation

**Problem:** Both `NarrationSession` and `AudiobookGenerator` share the same `TtsEngine` instance via `@Singleton TtsEngineProvider`. The `voiceFor` lambda read from the mutable `CharacterVoiceRegistry.assignments` map during `engine.synthesize()` calls, creating a potential shared-state race if both paths were active simultaneously.

**Fix (AudiobookGenerator.kt:126-141, 195):**
- Pre-compute voice ids for all utterances upfront into a `voiceIds mutableMapOf<Utterance, Int>` after priming the `CharacterVoiceRegistry` (lines 134-141)
- Changed `voiceId = voiceFor(utterance)` to `voiceId = voiceIds[utterance]` in the synthesis loop (line 195)
- Added comment explaining the why: preventing generation path from mutating shared state that live narration could read

**Rationale:** Matches the prompt's preferred approach — "make the voice id explicit per request so neither path mutates shared state" — rather than inventing a second engine or manager. The `narration.pause()` call at generation start already prevents concurrent live playback, and the pre-computed map ensures voice ids are fixed at generation start and don't depend on mutable registry reads during synthesis.

### B2: Audiobook resume correctness

**Finding:** Tracing the per-chapter path: `WavWriter` → `.tmp` file → `writer.finalize()` → `tmp.delete()` → `renameTo()` → `markChapterComplete()`. Window exists between rename succeeding and DB row marked COMPLETE.

**Resume logic (`ensureRows()` at :288):** Checks `storage.chapterFile(bookId, plan.index).exists()`:
- File exists → chapter marked COMPLETE, skipped (no wasted re-generation)
- File doesn't exist → chapter marked PENDING, re-generated

**No code change needed** — the existing logic already resumes from the actual true state (file existence on disk), preventing both regeneration over good files and silent gaps.

### B3: AudioTrack and playback lifecycle

**Verified all exit paths release AudioTrack:**
- `stop()` → `teardownPlayback()` → `positionJob.cancel()` + `playbackJob.cancelAndJoin()` + `track.pause/flush/release`
- `release()` → same `teardownPlayback()` path
- `seekTo()` → `startFrom()` → `teardownPlayback()` first, then new track
- Seek/stop during render → `renderFrom()` `job.isActive` check exits loop cleanly
- Service `onDestroy()` → `scope.cancel()` + system releases on process death

**Position loop:** Cancelled via `positionJob?.cancel()` in `teardownPlayback()` before track release; loop stops within 1s of cancellation.

**Main thread blocking:** No native calls, file reads, or synchronous releases block the main thread. All synthesis on `Dispatchers.Default` inside `nativeLock`; `track.write(WRITE_BLOCKING)` on Default dispatcher; `delay()` on Default dispatcher; no Compose collectors or lifecycle callbacks in playback code.

**Result:** Code is already correct — honest "checked, it is fine."

## HANDOFF

No new Room entities, DAOs, or DB migrations. The single modification is the `AudiobookGenerator.kt` voice-id pre-computation. The `TtsEngine` shared between live narration and audiobook generation is safe via `narration.pause()` + `SherpaTtsEngine.nativeLock`; this fix ensures voice-id assignment doesn't introduce a race over the shared engine's mutable registry state.