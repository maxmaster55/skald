# Skald — current checkpoint (2026-08-31)

## Focused navigation and companion assistant

- Replaced Chat and the temporary Settings tab with a useful Audiobooks home.
  The durable compact shell is now Listen, Library, Browse, Audiobooks; Settings
  remains available from the gear action.
- Audiobooks is backed by a single reactive Room join (no per-book query loop)
  and shows real generating, paused, complete, failed, and playback states.
- The mascot now opens book-aware chat by default on tab and pushed screens.
  Screen-specific mascot actions still take priority when they are more useful.
- Long operations now use playful task-specific language and a Material 3
  Expressive wavy progress indicator. Analysis, audiobook generation, and model
  downloads expose their real percentage; genuinely indeterminate work gets a
  visible activity meter instead of “This is taking longer than usual.”
- Root Settings no longer shows a misleading back arrow.
- Debug APK builds successfully; 175 app unit tests pass with zero failures.
- On-device install and compact-phone visual/accessibility smoke testing remain
  in the backlog because no ADB device was connected at the end of this pass.
- Android lint reaches the report stage but the repository has no baseline and
  currently reports 879 existing errors (mostly untranslated newer strings;
  the first code finding is notification-permission analysis). Touched Kotlin
  files introduced no lint diagnostics; localization and a clean lint baseline
  remain project-wide backlog work.

## Older session record (2026-08-20)

Work was interrupted mid-task (usage limit) after launching two parallel
implementation agents. This is the honest state of everything as of stopping.

## Done and pushed to `origin/master` (commit `aa942ead`)

From the prior session (already verified, already on GitHub):

- Global haptic feedback toggle
- TTS pitch control (system engine only)
- Wi-Fi-only downloads toggle for model downloads
- Narration model picker moved from Voice tab to AI tab, with a real
  on-device latency measurement replacing a fabricated static number
- `TtsDownloadService` renamed to `ModelDownloadService`

This session's only direct action: pushed the above 15 commits that were
sitting local-only (`7fa44d13..aa942ead`) — that push is done.

## AI pipeline audit — COMPLETE (read-only, findings only)

A full audit of the LLM/embedding/analysis/TTS pipeline found 7 findings,
ranked by severity. Full text is in this session's transcript; summary:

1. **TTS engine switching never releases the previous engine** — memory
   pile-up (2-3 ONNX sessions resident at once) when comparing voices in the
   picker. `TtsEngineProvider.kt`.
2. **`CharacterAnalyzerProvider` blocks its constructing thread** with
   multiple `runBlocking` DataStore reads — cold-start jank/ANR risk on
   whatever screen first resolves this Hilt singleton.
3. **`IsolatedVulkanGenerator.bindAndGetMessenger()` busy-waits** with
   `Thread.sleep(50)` in a loop instead of suspending — thread-pool
   exhaustion risk under concurrent binds; would freeze UI for up to 5s if
   ever called from `Dispatchers.Main`.
4. **Narration start failure is swallowed silently** — `NarrationController
   .listen()` catches and just tears the service down again, no user-facing
   error.
5. **`RelationshipExtractionStage` does one DB query per chunk (N+1)**
   instead of batching — thousands of serial Room queries on long novels.
6. Deep-scan model reload-per-question — **intentional, already documented
   in-code, no action needed.**
7. **Inconsistent `embed()` error handling** across embedding engines —
   `LlamaEmbeddingEngine` self-guards with a zero-vector fallback;
   `NnApiEmbeddingEngine`/`MediaPipeEmbeddingEngine`/`HashingEmbeddingEngine`
   were not yet verified to do the same.

Also confirmed genuinely well-engineered, don't touch: Vulkan isolate
crash/fallback handling, LiteRT-LM Mali GPU wedge handling, NNAPI
fake-acceleration honesty, per-stage analysis resumability, character
verification malformed-output handling, embedding engine fallback chain.

## AI pipeline fixes — PARTIALLY DONE, NOT BUILD-VERIFIED

Worktree: `/home/maxmaster/data/proj/Novel_reader/wt-ai-pipeline-fixes`
(branch `task/ai-pipeline-fixes`, based on `aa942ead`).

- **Committed** (`c6542794`): findings 1 and 2 above, fixed.
  - Finding 1: `TtsEngineProvider` now tracks `loadedId` and calls
    `.release()` on the outgoing engine before loading a new one.
  - Finding 2: `CharacterAnalyzerProvider`'s three `runBlocking` field
    initializers replaced with safe-default seeds corrected asynchronously
    via `init { scope.launch { ... } }` on the IO dispatcher.
  - **⚠️ Neither change has been through `./gradlew assembleDebug` or
    on-device verification yet.** Read the diff before trusting it compiles
    — it looks structurally sound (matches existing patterns in the file)
    but was written by a subagent that got killed before it could build.
- **Not started**: findings 3, 4, 5, 7.

## Settings customization round 2 — NOT STARTED

Worktree: `/home/maxmaster/data/proj/Novel_reader/wt-settings-custom`
(branch `task/settings-customization`, still at `aa942ead`, clean — the
agent was killed before it made any edits, likely still in its
grep/read/investigate phase).

Candidate gaps identified for the next agent to verify and implement (3-5
of these, not all — see original task prompt for full candidate list and
quality bar):
- Reader: line spacing, margins, keep-screen-on, manual accent color
- Library: default sort order persistence, default grid/list view
  persistence
- Audiobook: default playback speed, skip-silence, sleep timer default,
  skip interval seconds
- Notifications: per-type silence (analysis-complete, download-complete)

## Requested but not yet started: AI search page + chat screen UI work

User asked (after the two agents above were launched) for, once the current
round lands:

1. **AI search/discovery page** — make it smarter (recommend models to
   download based on device capability/use case) and improve the UI.
   Relevant area: `app/src/main/java/com/skald/presentation/model_browser/`
   and wherever the model "Hub"/search screen lives — not yet located in
   this session, needs exploration.
2. **Chat screen** — make it feel more integrated into the rest of the app
   (currently likely feels bolted-on), improve UI, add animations for the
   AI "thinking" state. Relevant area: wherever the on-device Q&A / "Ask AI"
   chat UI lives (`CharacterAnalyzerProvider`'s `qaModelId` suggests a QA
   chat feature exists) — not yet located in this session, needs
   exploration.

User also asked that agent work from here on use a smaller model (Haiku)
rather than the default.

## Immediate next steps, in priority order

1. Build-verify and on-device-test the finding 1+2 fixes already committed
   in `wt-ai-pipeline-fixes` (`c6542794`). If broken, fix; if good, continue
   with findings 3, 4, 5, 7.
2. Restart the settings-customization round 2 agent (worktree is clean and
   ready).
3. Locate and scope the model-browser/search screen and the chat/QA screen,
   then plan the UI + "smarter recommendations" + animation work.
4. Once all branches are verified, merge into `master`, build the combined
   app, on-device smoke test, commit, and push (push needs the same
   explicit-confirmation care as last time — ask before pushing, or note
   that standing "commit and push everything" instruction already covers
   it).

## Infra notes for whoever picks this up

- Remote dev host: `maxmaster@10.145.2.230` — repo at
  `/home/maxmaster/data/proj/Novel_reader/skald` (master) plus worktrees
  `wt-ai-pipeline-fixes` and `wt-settings-custom`.
- Physical test device: `VWS0220421002172` (via `adb -s`). Shared across
  concurrent agents — use `flock /tmp/skald_device_lock -c '...'` around any
  install/logcat sequence.
- A second machine, `abdo@10.145.0.237`, was where the *previous* Claude
  Code session (that did the audit + settings round 1) was actually
  running — not the app's dev host, just where that session's terminal
  happened to be. Not needed going forward unless resuming that session's
  transcript is useful context (`/home/abdo/.claude/projects/-home-abdo/
  197a280f-7588-4f57-bfc3-c5a01ba8b0fa.jsonl`).
