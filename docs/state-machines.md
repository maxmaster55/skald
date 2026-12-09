# State machines — core flow

Every core-flow screen is an explicit state machine:

- a sealed **phase/UiState** with finite, named states;
- a sealed **Event**;
- one pure `reduce(state, event): Transition(state, effects)` (`presentation/core/Transition.kt`);
- the ViewModel holds a `StateFlow`, feeds events in, and runs the effects (I/O, navigation);
- Compose renders with an exhaustive `when` over the state.

Reducers never do I/O, so they are unit-tested directly (`app/src/test/.../*MachineTest.kt`).
The screens' data (books, chapters, text) stays in their state classes; the machines own
*lifecycle* — loading, empty, error, busy — which used to be spread across boolean flags.

Naming: `/opt/data/demos/skald-redesign/states.md` (the Direction A designer's list) did not exist when
this was written, so names follow the existing code. Rename when that file lands.

## Before → after

| Screen | Flags removed | Replaced by |
|---|---|---|
| Library | `isLoading`, `isRefreshing` | `LibraryPhase` |
| Reader | `isLoading`, `errorMessage` | `ReaderPhase` |
| Chapters (novel page) | `loading`, `searching`, `progress` + `progressLoaded` | `ChaptersPhase`, `AnalysisStatus` |
| Book info (novel page) | `file` + `loadingFile`; `coverCandidates`/`searchingCovers`/`coverSearchFailed`; `metadataCandidates`/`searchingMetadata`/`metadataSearchFailed` | `BookInfoLoad` (`BookInfoPhase` × `FileStatus`), two `CandidateSearch` machines |
| Player | `NarrationState` exposed raw, intents called the controller directly | `PlayerUiState` + `PlayerEvent`/`PlayerEffect` |

## Library — `LibraryMachine`

States: `Loading` (first scan, nothing shown) · `Refreshing` (re-scan behind a visible list) · `Content` ·
`Empty` · `Error(message)`.

| From | Event | To | Effects |
|---|---|---|---|
| any | `Refresh(initial = true)` | Loading | Scan |
| Loading | `Refresh(initial = false)` | Loading | Scan |
| other | `Refresh(initial = false)` | Refreshing | Scan |
| Loading/Refreshing | `Loaded(n > 0)` | Content | — |
| Loading/Refreshing | `Loaded(0)` | Empty | — |
| Loading/Refreshing | `Failed(hasBooks = true)` | Content | — |
| Loading/Refreshing | `Failed(hasBooks = false)` | Error | — |
| Content/Empty/Error | `Loaded`/`Failed` | unchanged (stale) | — |

Connectivity is a second axis: the reducer state is `LibraryHome(phase, network: NetworkStatus)`, with
`NetworkStatus.Online | Offline` fed from `NetworkMonitor` (a `ConnectivityManager` default-network
`callbackFlow`) as `Network(status)` events.

| From | Event | To | Effects |
|---|---|---|---|
| network = s | `Network(s)` | unchanged | — |
| any | `Network(Offline)` | network = Offline, phase unchanged | — |
| Offline, phase settled | `Network(Online)` | network = Online | Scan (background refresh) |
| Offline, Loading/Refreshing | `Network(Online)` | network = Online | — (scan already running) |

`showsOfflineHome` = Offline ∧ phase ∈ {Content, Refreshing}: cached list + offline notice, no suggestions rail.

Invariants: only `Refresh` and a reconnect emit effects; the network never changes the phase;
`Loading ⇒ isRefreshing`; settled phases are neither loading
nor refreshing. Superseded scans are still cancelled by `refreshJob.cancelAndJoin()` under `refreshMutex`.
Render: `Error` → `EmptyPlaceholder` with the message; the rest keep the existing pager/placeholder.

## Reader — `ReaderMachine`

States: `Loading` · `Reading` · `Empty` (parsed, no text) · `Error(UIText)`.

| From | Event | To | Effects |
|---|---|---|---|
| any | `Open` | Loading | — |
| Loading/Reading | `Positioned` | Reading | — |
| Empty/Error | `Positioned` | unchanged | — |
| Loading | `Finished(receivedAny = false)` | Empty | ShowSystemBars |
| any | `Finished(receivedAny = true)` | unchanged | — |
| Loading/Reading | `Failed(msg)` | Error | ShowSystemBars |
| Empty/Error | `Failed` | unchanged (first error wins) | — |

Invariants: progress is read/written only in `Reading` (`isReading` guards `updateProgress`,
`commitProgress`, `calculateProgress`); a dead book cannot be revived by a late `Positioned`.
Render: `Empty`/`Error` → `ReaderErrorPlaceholder`; `Loading`/`Reading` → `ReaderScaffold`.
Behaviour change: a parser exception now lands in `Error` instead of leaving the spinner forever.

Online novels add the end-of-saved-text states (`ReaderState.online` set; others never see them):
`EndOfAvailable` · `FetchingChapter(position)` · `ChapterError(position, UIText)`.

| From | Event | To | Effects |
|---|---|---|---|
| Reading | `ReachedEnd` (last item visible) | EndOfAvailable | — |
| EndOfAvailable/ChapterError | `LeftEnd` | Reading | — |
| EndOfAvailable/ChapterError | `FetchChapter(p)` | FetchingChapter(p) | DownloadChapter(p) |
| FetchingChapter(p) | `ChapterFetched` | Loading | ReopenAt(p) |
| FetchingChapter(p) | `ChapterFailed(p, msg)` | ChapterError(p, msg) | — |
| FetchingChapter(p) | `ChapterFailed(q ≠ p)` | unchanged (stale) | — |
| ChapterError | `BackToSaved` | Reading | — |
| EndOfAvailable | `Failed(msg)` | Error | ShowSystemBars |

Invariants: one fetch at a time; `EndOfAvailable` keeps saving progress, `FetchingChapter`/`ChapterError`
do not; every phase but `Empty`/`Error` shows the text (`showsText`). Render: `ReaderEndCard` is the
list's last item — caught up, "N more chapters online" with Read ch. N, a fetching row, or the chapter
error with Try again / Back to ch. N and the raw cause behind Details.

Progress save effect (`CoalescingWriter`): `Idle` · `Pending(book, timer)`. Scroll stops, slider frames and
chapter jumps `submit` → Pending (timer restarts); the timer (1 s quiet) or `flush` → one write of the newest
book → Idle. `OnSaveProgress` (screen `ON_STOP`), `OnLeave` and opening another book flush. A write marks the
Library/History `DirtyFlag`; those screens refresh once when next shown instead of after every save.

## Novel page — chapters: `ChaptersMachine`

States: `Loading` · `Searching` · `Content` · `Empty`. Side machine `AnalysisStatus`: `NotLoaded` → `Loaded(progress?)`.

| From | Event | To | Effects |
|---|---|---|---|
| any | `ChaptersArrived(n, blank query)` | Content / Empty (n = 0) | — |
| any | `ChaptersArrived(n, query)` | Searching | RunSearch(query) |
| any | `QueryChanged(non-blank)` | Searching | — (debounced stream runs it) |
| any | `QueryChanged(blank)` | unchanged | — |
| Loading | `SearchFinished(0)` | Loading | — |
| Loading | `SearchFinished(n > 0)` | Content | — |
| other | `SearchFinished(n)` | Content / Empty | — |

Invariants: only chapters arriving under a query emit effects; an empty answer before the list arrives
never claims "no chapters". Render: `Loading` → skeleton rows, `Searching` → progress bar over the old list,
`Empty` → empty message, `Content` → list. The analysis card shows only once `AnalysisStatus.Loaded`.

## Novel page — source link: `CatalogMachine`

States: `Idle` · `Refreshing(source)` · `Failed(source, UIText)` · `SourceDisabled(source)`. Replaces the
`refreshing` flag on `OnlineChaptersState`.

| From | Event | To | Effects |
|---|---|---|---|
| Refreshing | `Refresh` | unchanged | — |
| other | `Refresh(enabled = false)` | SourceDisabled | — |
| other | `Refresh(enabled = true)` | Refreshing | AskSource |
| Refreshing | `Refreshed` / `RefreshFailed(msg)` | Idle / Failed | — |
| Failed/SourceDisabled | `Dismiss` | Idle | — |

Invariants: a switched-off source is never asked; late answers outside `Refreshing` change nothing; saved
chapters open in every phase. Render: `SourceNotice` above the chapter list — switched off → Open Sources
(Settings › Browse) / Not now; failed → Try again / Not now with the raw cause behind Details.

## Novel page — book info: `BookInfoMachine` + `CandidateSearchMachine`

`BookInfoLoad(phase, file)`: phase `Loading` · `Content`; file `Resolving` · `Resolved(file?)`.

| From | Event | To | Effects |
|---|---|---|---|
| any | `BookLoaded(found = true)` | Content, Resolving | ResolveFile |
| any | `BookLoaded(found = false)` | unchanged | NavigateBack |
| Content | `PathChanged` | Content, Resolving | ResolveFile |
| Content | `FileResolved(f)` | Content, Resolved(f) | — |
| Loading | `PathChanged`/`FileResolved` | unchanged | — |

`CandidateSearch` (cover search and metadata search): `Idle` · `Searching` · `Found(c)` · `NotFound` ·
`Applying(c)` · `ApplyFailed(c)`. `Start` → Searching; `Results` only from Searching (late results after
`Dismiss` are dropped); `Apply` only from Found/ApplyFailed; `ApplySucceeded`/`Dismiss` → Idle.
Invariants: `isBusy` = Searching/Applying; `hasFailed` = NotFound/ApplyFailed; Idle is neither.
Render: `Loading` → `BookInfoLoadingPlaceholder`; `Content` → `BookInfoContent` (a state belonging to
another book id is treated as Loading, since the view model is shared).

## Player — `PlayerMachine`

States mirror the shared `NarrationController` (the mini player and notification read it too):
`Idle` · `Preparing` · `Playing` · `Paused` · `Ended` · `Error`, each carrying the `NarrationState` snapshot.

| From | Event | To | Effects |
|---|---|---|---|
| any | `NarrationChanged(n)` | state for `n.status` | — |
| book loaded | TogglePlayPause / Next / Previous / SeekToChapter / SeekTo | unchanged | matching controller call |
| book loaded | `Skip(fwd, ms)` | unchanged | SeekTo(clamped to 0..duration) |
| no book | any intent but Stop | unchanged | — |
| any | `Stop` | unchanged | Stop |

Invariants: intents never change the screen state (only the controller does); skip is clamped.
Render: `Idle` with no book → `PlayerNothingPlaying`; everything else → `PlayerContent` (Error shows its banner).

## Ask — `AskMachine` (`presentation/chat`)

`Idle → Thinking(question) → Idle | Failed(question, message)`; `Retry` from `Failed` re-asks the
kept question, `Abandon` (book switch, thread cleared) ends any turn. `Send` while `Thinking` is a
no-op, so a double tap never asks twice. The answer model is its own sealed
`AnswerModel { Checking, Installed, Missing }`. `askScreen(turn, messages)` derives the designed
Empty / Content / Thinking / Error state.

## Character — `ImageSearchMachine` (`presentation/character`)

Page: `CharacterPhase { Loading, Content, Missing }`. Image lookup:
`Idle → Searching → Found(candidates) | NothingFound`, `Close` withdraws it; late results after
`Close` are dropped.

## Model browser — `ModelBrowserMachine`

Hub search `Idle → Searching → Results | Empty | Failed(message)`; repo files
`Closed → Loading(repo) → Listed(repo, files) | Failed(repo, message)`. Answers for a superseded
search or repo are dropped.

## Hardware ranking — `RankingMachine`

`Idle → Running → Idle | Failed(message)`; `Start` while `Running` emits nothing, so the
multi-minute sweep never runs twice. `rankingScreen(sweep, hasRows)` keeps measured rows on
screen while a re-run is in progress.

A source guard freezes Boolean UI flags (`mutableStateOf(true|false)`, `val x: Boolean = …`) per
file in `ui/` and `presentation/` (`app/src/test/resources/guard/boolean-flags.txt`); counts may
only go down.

## Not yet machines

The novel page's online catalog tab (`OnlineChaptersModel`: `refreshing`/`busy`/`missing`) and the
library's online search still use flags; they are next.

## Mapping to the Direction A `states.md`

The redesign contract (`demos/skald-redesign/states.md`) uses different names. No rename yet; this is the map
for when the Direction A screens land.

| states.md | Current code |
|---|---|
| Up Next `Loading` / `Empty` / `Content` / `Error` | `LibraryPhase.Loading` / `Empty` / `Content` / `Error` (`Refreshing` has no counterpart) |
| Up Next `Offline` | `LibraryHome.showsOfflineHome` (`NetworkStatus.Offline` over `Content`/`Refreshing`) |
| Novel `Loading` / `Content` / `Error` | `BookInfoLoad.Loading` / `Content`; source errors live in `CandidateSearch` |
| Novel `SourceDisabled` / source `Error` | `CatalogPhase.SourceDisabled` / `Failed` |
| Novel `Downloading` | none yet (download progress still `busy`/`downloading` flags) |
| Reader `Loading` / `Reading` | `ReaderPhase.Loading` / `Reading` |
| Reader `ChapterError` | `ReaderPhase.ChapterError` (book-level failure stays `Error`) |
| Reader `EndOfChapters` | `ReaderPhase.EndOfAvailable` (+ `FetchingChapter`) |
| Player `PreparingVoice` / `Playing` / `Paused` | `PlayerUiState.Preparing` / `Playing` / `Paused` |
| Player `BufferingNext` / `VoiceError` | `Preparing` between chapters / `PlayerUiState.Error` |

## TTS engine ownership (`domain/tts/TtsEngineLifecycle.kt`)

One slot per engine: `Unloaded → Loading(lease) → Leased(leases) ⇄ Idle → Unloaded`, plus `Probing`.
Narration, the audiobook generator, voice preview and the settings screen each hold a
`TtsEngineLease` (via `TtsEngineProvider.acquire`). An engine with any lease is never freed:
`Evict` (engine switch, provider change, uninstall) and `ProbeStarted` only act on `Idle`/`Unloaded`.
The generator closes with `freeIfIdle = true`, so it frees the weights only when paused narration
does not still hold them. `TtsEngineLeases` executes the `Load`/`Free` effects under one lock.

## Audiobook chapter render (`domain/audiobook/ChapterRenderMachine.kt`)

`Rendering(sentences, failed, consecutive, samples) → Rendered(samples) | Failed(reason)`.
A single failed sentence is skipped. The chapter fails on an unloaded engine, on
`MAX_CONSECUTIVE_FAILURES` in a row, when more than half its sentences failed, or when it wrote
no audio. Only `Rendered` is stored as `COMPLETE`; `Failed` stores the chapter row as `FAILED`
and the book as failed, so a retry resumes at that chapter.
