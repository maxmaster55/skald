# Skald app redesign — listening-first design document

Status: Proposed for review  
Date: 2026-08-30  
Scope: Product-wide visual system, navigation, library, player, reader, AI, settings, and adaptive layouts

## 1. Product thesis

Skald is a personal narrator for long-form fiction. Its primary job is not to
show a collection of files; it is to help someone start listening quickly,
remain oriented inside a long book, and return to the exact moment they left.
Reading, character discovery, and on-device AI support the listening journey.

The redesigned app should feel calm enough for hours of use but alive when
audio is active. It should look like it belongs to stories and voices rather
than like a generic media player or a technical AI dashboard.

Primary audience: people who collect web novels and ebooks and regularly move
between listening and reading on a phone. Secondary audience: users who create
audiobooks offline or tune local models and voices.

Primary success action: resume the current book in one tap.

## 2. Goals

1. Make listening the visual and navigational center of the app.
2. Reduce the number of decisions between opening Skald and hearing a book.
3. Preserve the reader's unusually deep controls without showing all of them at once.
4. Make model downloads, voice cloning, acceleration, and errors understandable in human terms.
5. Establish a recognizable visual identity while preserving dynamic color and user themes.
6. Work well on compact phones, tablets, foldables, large text, RTL, and dark mode.

## 3. Non-goals

- Do not turn every surface into an animated card.
- Do not hide essential playback controls behind the mascot.
- Do not force one brand palette over the existing theme choices.
- Do not decorate the reading canvas; text remains the quietest surface.
- Do not expose provider names, model filenames, or benchmark terminology in the normal flow.

## 4. Design direction: “The living bookmark”

The defining visual is a narrow bookmark spine attached to the active book.
It carries progress, narration state, and the current speaker color across the
library card, Now Listening dock, full player, and reader. It is functional:
the length represents progress and its pulse means audio is playing.

This is the one expressive signature. Everything around it stays restrained.
There are no decorative gradients, fake paper textures, or excessive shadows.

### Why it belongs to Skald

- A bookmark is native to reading.
- A moving spine connects reading position to listening progress.
- Speaker color supports Skald's character-casting feature.
- The same element gives visual continuity between otherwise separate screens.

### Self-critique

An early direction used warm paper, serif headlines, and stacked rounded cards.
That could belong to almost any reading app and resembles a common generated UI
style. The revised direction uses cool ink surfaces, type contrast only where
book identity matters, fewer containers, and one purposeful bookmark element.

## 5. Information architecture

### Compact navigation

Keep four bottom destinations so existing concepts remain easy to find:

1. **Listen** — current book, queue, recent listening, downloaded audio.
2. **Library** — the complete collection, shelves, filters, and book management.
3. **Browse** — online sources, discovery, and search.
4. **Audiobooks** — generated audio, active conversion progress, and offline playback.

History becomes part of Listen and Library rather than a full top-level
destination. Chat is not a permanent destination: tapping the companion opens
the book-aware assistant from anywhere, while a screen may temporarily replace
that action with something more relevant (for example, searching online from an
empty local result). This keeps the shell centered on reading and listening
without making the assistant difficult to reach. Settings remains a secondary
destination behind the gear in Listen and Audiobooks.

When narration exists, a persistent Now Listening dock sits immediately above
the navigation bar. It contains cover, book/chapter, play/pause, and progress.
Tapping the dock opens the full player.

### Medium and expanded navigation

- Medium width: navigation rail plus persistent Now Listening dock at the bottom.
- Expanded width: navigation rail, content pane, and optional contextual detail/player pane.
- Reader mode remains immersive at every width; secondary controls move into a side panel on expanded layouts.

```text
Compact                    Expanded
┌────────────────────┐     ┌──────┬───────────────┬────────────┐
│ Listen             │     │ Nav  │ Library       │ Now playing│
│                    │     │ rail │ / Listen      │ / details  │
│ [current book]     │     │      │               │            │
│ Continue listening │     │      │               │            │
│ Queue / Recent     │     │      │               │            │
├────────────────────┤     └──────┴───────────────┴────────────┘
│ Now listening  ▶   │
├────────────────────┤
│ Listen Library ... │
└────────────────────┘
```

## 6. Visual system

### Color

The current dynamic and selectable themes remain. The following default palette
defines the intended relationships and provides the fallback identity:

| Token | Light | Dark | Use |
|---|---:|---:|---|
| Moon | `#F4F7F8` | `#0E151B` | App background / quiet reading chrome |
| Ink | `#17232D` | `#E5EDF0` | Primary text and high-emphasis icons |
| Fjord | `#315F68` | `#9BCBD1` | Main actions and active navigation |
| Aurora | `#5EAA9A` | `#70C4B2` | Playing state and positive progress |
| Ember | `#C96845` | `#ED9878` | Current speaker, attention, destructive confirmation |
| Mist | `#DCE6E8` | `#25323A` | Tonal containers and dividers |

Rules:

- Map these relationships to Material semantic roles; never hard-code colors inside feature composables.
- Preserve wallpaper dynamic color on Android 12+, but retain the bookmark spine and type hierarchy as brand anchors.
- Pair every container role with its matching `on*` role.
- Pure black mode uses black only for the background; raised surfaces stay distinguishable.
- Speaker colors must meet at least 3:1 against their container and never be the only indicator of identity.

### Typography

The required fonts already ship in the app.

- **Book identity:** Noto Serif Variable, medium or semibold. Use for book titles, chapter titles, quotes, and empty-state invitations.
- **Interface:** Jost Variable, regular/medium. Use for navigation, controls, settings, and short descriptions.
- **Utility/data:** Roboto Variable, medium with tabular figures. Use for time, percentage, speed, file size, and performance data.
- **Reader body:** always the reader's chosen font; the redesign must not override it.

Use emphasized typography only for the current book, full-player title, and one
primary heading per screen. Supporting content should be quieter, not merely smaller.

### Shape

- 8 dp: tiny status elements and progress badges.
- 16 dp: list selections, compact controls, and text fields.
- 24 dp: major surfaces such as the Now Listening dock and transport deck.
- Full pill: play state, filters, and short mutually exclusive controls.
- Book covers retain a modest 10–12 dp radius so they continue to look like books.

Avoid nested rounded rectangles. A section may use spacing, a divider, or a
tonal surface; it should not use all three.

### Spacing

Use a 4 dp base grid with primary steps of 8, 12, 16, 24, and 32 dp.

- Screen horizontal margins: 16 dp compact, 24 dp medium, 32 dp expanded.
- Minimum touch target: 48 × 48 dp.
- List row minimum height: 64 dp; settings rows with descriptions: 72 dp.
- Use 24–32 dp to separate semantic zones, not a divider after every row.

### Iconography and imagery

- Use one consistent Material Symbols style; active destinations may use filled variants.
- Covers are the dominant imagery. Do not add generic illustrations when real covers exist.
- Empty states use the existing mascot sparingly with a direct next action.
- The mascot is a companion and status messenger, not a substitute for buttons or error text.
- The idle mascot opens the assistant; contextual screens may give it a more useful local action.
- Long-running work uses a task-specific phrase and visible determinate progress when available.
  Indeterminate work uses the same compact wavy meter instead of alarming “taking too long” copy.
- The active status capsule can be swiped sideways into the compact mascot when it obstructs content.

## 7. Motion and sound behavior

Use Material 3 Expressive motion selectively:

- Fast effect spring: button press, play/pause, switch, and selection feedback.
- Default spatial spring: opening the player, expanding the queue, changing settings sections.
- Shared cover transition: current-book card → full player → reader header.
- Bookmark spine: subtle amplitude motion only while audio is playing; no infinite bounce.
- Downloads and audiobook generation: determinate progress with calm, continuous movement.

The reader canvas does not bounce, pulse, or morph during ordinary reading.
Honor reduced-motion settings with fades or immediate state changes. Animation
values must be remembered and visual transforms should use the drawing layer to
avoid layout work on every frame.

## 8. Core screen specifications

### 8.1 Listen — new home

The first screen answers three questions: what am I hearing, where was I, and
what can I play next?

```text
┌──────────────────────────┐
│ Good evening       ⚙  🔍 │
│                          │
│ ┌──────┐  Current book   │
│ │cover │  Chapter title  │
│ │ spine│  42% • 8h left  │
│ └──────┘  [ Continue ▶ ] │
│                          │
│ Up next              Edit│
│  1  Chapter 24       ⋮   │
│  2  Chapter 25       ⋮   │
│                          │
│ Recent listening         │
│ [cover] [cover] [cover]  │
├──────────────────────────┤
│ cover  Chapter 23   ▶    │
├──────────────────────────┤
│ Listen Library Find  AI  │
└──────────────────────────┘
```

- If nothing has been played, show “Choose a book to listen to” and recently added books.
- Continue is the single highest-emphasis button.
- Surface model/download problems beside the affected book with “Finish setup,” not in a generic error dialog.
- Queue edits use drag handles and swipe actions with an undo snackbar.

### 8.2 Library

- Keep grid and list choices, but make covers visually primary and remove redundant containers.
- Add a compact “Continue” shelf above the full collection when the Listen tab has no active queue.
- Search, shelf/filter, sort, and layout are one collapsible control row.
- Progress uses the bookmark spine rather than a percentage badge over cover art.
- Long press enters selection mode with a contextual top app bar.
- Missing covers use typographic book tiles generated from the title/author, not a generic image icon.

### 8.3 Full player

- Cover occupies the visual center, followed by book, chapter, and narrator.
- Transport is one anchored tonal deck: seek, elapsed/remaining time, previous, rewind, play, forward, next.
- The play button is the one oversized control and shape-morphs gently between play and pause.
- Speed, sleep timer, voice/cast, and chapters sit in a floating toolbar or one “More playback controls” sheet.
- Show the current sentence in a quiet surface with a “Return to text” action.
- Engine and accelerator choices do not belong on the player; only surface a setup/recovery action if playback cannot continue.

### 8.4 Reader

- Preserve the distraction-free text canvas and current font/color customization.
- Replace separate narration overlays with one compact bottom dock that expands into playback controls.
- Current spoken paragraph uses the user-selected highlight opacity; the bookmark spine indicates chapter progress at the edge.
- Text selection actions use a horizontal floating toolbar: Highlight, Note, Ask, Search, Share.
- Chapter drawer becomes a searchable outline with current chapter pinned.
- Paginated and continuous modes share identical chrome and gestures must not compete.

### 8.5 Discover

- Search is the primary opening control, with source selection secondary.
- Results use cover, title, author, source, and availability; remove low-value metadata from the first row.
- Downloads show their state inline and join the Library automatically.
- Empty and failure states explain whether the issue is query, connection, or source availability.

### 8.6 Assistant

- Start with book-aware prompts: “Summarize this chapter,” “Who is speaking?”, “Find where…”.
- Keep responses visually subordinate to the book; the assistant is a reading tool, not a separate social feed.
- Character cards use name, role, mentions, assigned voice, and a direct “Hear voice” action.
- Clearly label on-device versus online operations only where it changes privacy, cost, or capability.
- Preserve streaming response performance and stable lazy-list keys.

### 8.7 Settings

Replace the current mixture of nested categories and AI/Voice/Advanced tabs with
task-based destinations:

1. **Listening & voices** — narrator, cloned voices, speed defaults, character casting.
2. **Reading** — type, layout, gestures, highlights, page mode.
3. **Library & downloads** — shelves, import, storage, online sources.
4. **Appearance** — theme, contrast, dynamic color, pure black, navigation labels.
5. **AI & on-device models** — features and model management.
6. **Performance** — hardware test, acceleration, buffer size; explicitly marked advanced.
7. **Accessibility** — text scale behavior, motion, screen-reader descriptions, dyslexic fonts.
8. **About & diagnostics** — version, licenses, logs, crash recovery.

Each landing row shows its current value or status. Put the common action first
and progressive disclosure below it. For example, “Narrator: Pocket TTS” opens
voice selection and cloning; execution-provider details remain under Performance.

### 8.8 Setup and onboarding

Use three short steps:

1. Choose or import a book.
2. Choose listening quality: System voice now, or download an offline neural voice.
3. Personalize appearance, with a live reader preview.

Never require AI model setup to reach the library. Large downloads show size,
Wi-Fi policy, resumability, and an honest time estimate.

## 9. Component inventory

Build a small Skald layer over Material rather than styling screens ad hoc:

- `SkaldTopBar` — collapsible title, optional context, stable action placement.
- `NowListeningDock` — persistent compact player and progress spine.
- `BookCoverCard` — cover, missing-cover treatment, progress spine, selection state.
- `BookRow` — list equivalent with identical semantics.
- `TransportDeck` — player controls with large play target.
- `SettingsGroup` and `SettingsRow` — consistent hierarchy and inline summaries.
- `StatusBanner` — actionable warning/error/download state.
- `EmptyInvitation` — concise explanation plus one primary action.
- `SkaldFilterBar` — search/filter/sort/layout without four unrelated icon buttons.
- `VoiceSampleRow` — select, preview, rename, and delete cloned voices.

Every component must have previews for light, dark, large font, RTL where
relevant, and compact/expanded width.

## 10. Content rules

- Name outcomes: “Use this voice,” “Download for offline listening,” “Test this device.”
- Avoid implementation labels in the main flow: NNAPI, ONNX, RTF, and thread count belong in Performance.
- Error messages state the failure and next action: “This clip is not WAV audio. Choose a 1–15 second WAV file.”
- Empty states invite one action rather than describing absence.
- Use “Listen” consistently for narration and “Read” for the text surface.
- Use “voice sample” for imported cloning audio and “narrator” for a selectable output voice.

## 11. Accessibility requirements

- WCAG AA contrast for text and meaningful controls.
- 48 dp touch targets and at least 8 dp separation between adjacent icon actions.
- Support system font scaling through 200% without clipped labels or inaccessible controls.
- Do not communicate playback, selection, or speaker identity by color alone.
- All changing controls expose state descriptions; progress exposes percentage and context.
- Traversal order follows the visual hierarchy, including sheets and contextual toolbars.
- Reduced motion replaces shared/morph transitions with short fades or immediate changes.
- Test TalkBack, switch access, landscape, RTL, and one-handed reach on a compact phone.

## 12. Performance requirements

- Preserve lazy composition with stable keys for library, queue, chapters, voices, and chat.
- Avoid decoding full-size covers for grid thumbnails.
- Keep scrolling and transport interaction responsive while TTS/model work runs in the background.
- Do not animate layout on every audio callback; throttle visible progress updates.
- Remember animation specs and perform visual-only transforms in `graphicsLayer`/draw phase.
- The Now Listening dock must appear from persisted session state without loading a neural model.

## 13. Implementation sequence

### Phase 0 — baseline and tokens

- Capture golden screenshots and accessibility/performance baselines.
- Add semantic typography, shape, spacing, and motion tokens.
- Create common components and Compose previews without changing navigation.

### Phase 1 — listening core

- Add Listen as the first destination.
- Build Now Listening dock and refactor the full player to `TransportDeck`.
- Connect the living-bookmark progress language across player and library.

### Phase 2 — library and reader

- Redesign grid/list, missing covers, search/filter controls, and selection mode.
- Integrate the narration dock and selection toolbar into the reader.
- Add adaptive two/three-pane layouts.

### Phase 3 — settings and setup

- Replace AI/Voice/Advanced tabs with task-based settings.
- Consolidate model management and move implementation detail to Performance.
- Redesign onboarding around first listen.

### Phase 4 — discover and assistant

- Apply the component system to online results, chat, character, quote, and analysis flows.
- Complete empty, loading, offline, and failure states.

### Phase 5 — polish and verification

- Add selective shared transitions and reduced-motion alternatives.
- Run screenshot, interaction, accessibility, startup, scroll, and playback tests.
- Remove obsolete components only after all callers migrate.

## 14. Acceptance criteria

- A returning user can resume listening from cold launch with one tap.
- A new user can start a built-in/system voice without downloading an AI model.
- The full player exposes play/pause, seek, skip, chapter, speed, and sleep timer without ambiguity.
- Settings usability tests can locate narrator, font, downloads, and acceleration without guessing between tabs.
- Library, player, reader, and assistant share the same tokens and status language.
- Compact, medium, and expanded layouts have intentional compositions, not stretched phone layouts.
- TalkBack can identify every transport control and current state.
- Large text does not clip primary actions at 200% scale.
- Existing narration, reader, import, download, and model behavior remains covered by tests.
- No scrolling regression or new jank is introduced on the connected Huawei test device.

## 15. Skill selection for implementation

Use the installed `frontend-design` skill to protect the product-specific visual
identity and the installed `m3-expressive` skill for Compose motion, accessibility,
and component behavior.

The best external implementation companion found is `mobile-android-design`
from `wshobson/agents`: 21.5K installs and a 39.2K-star repository at review time.
It covers Material 3, Compose layouts, adaptive navigation, state, accessibility,
and performance. Proposed install command, only after approval:

```bash
npx skills add https://github.com/wshobson/agents --skill mobile-android-design -g -y
```

Reference: <https://www.skills.sh/wshobson/agents/mobile-android-design>

## 16. Decision requested

Approve or revise these three foundation choices before implementation:

1. Listening becomes the first destination and History moves into Listen/Library.
2. “The living bookmark” becomes the single cross-app visual signature.
3. Settings changes from AI/Voice/Advanced tabs to task-based destinations.
