# Skald plugins (WASM)

Skald runs third-party plugins as sandboxed WebAssembly modules on
[Chicory](https://github.com/dylibso/chicory), a pure-JVM WebAssembly
interpreter (no NDK, no JIT). A plugin is one `.wasm` file plus a JSON
manifest. A plugin can only do what the host functions granted by its manifest
let it do: it has no WASI, no files, no sockets, no clock.

Three kinds:

| kind     | what it does                                   | entry functions                      |
|----------|------------------------------------------------|--------------------------------------|
| `source` | an online catalog (search, chapters, text)     | `search`, `popular`, `chapters`, `chapter_text` |
| `filter` | rewrites chapter text before reading/TTS       | `filter`                             |
| `widget` | draws a small card about a book                | `render`                             |

ABI version: **1**.

## Manifest (`plugin.json`)

```json
{
  "abi": 1,
  "id": "dev.example.rot13",
  "name": "ROT13",
  "version": "1.0.0",
  "kind": "filter",
  "description": "Optional one-line description.",
  "author": "Optional",
  "permissions": ["storage", "book"],
  "allowedHosts": [],
  "limits": { "fuel": 50000000, "timeoutMs": 5000, "memoryPages": 256 },
  "wasm": "plugin.wasm",
  "sha256": "9f86d08...lowercase hex of the .wasm bytes"
}
```

| field          | required | rules |
|----------------|----------|-------|
| `abi`          | no (1)   | must be `1` |
| `id`           | yes      | reverse-DNS, `[a-z0-9_.-]`, 3..64 chars; directory name on disk |
| `name`         | yes      | display name, 1..64 chars |
| `version`      | yes      | `MAJOR.MINOR.PATCH` (numeric); used for updates |
| `kind`         | yes      | `source` \| `filter` \| `widget` |
| `permissions`  | no ([])  | subset of `http`, `storage`, `book`, `activity` (see below) |
| `allowedHosts` | no ([])  | hostnames `http_get` may reach; `*.example.com` matches subdomains only. Required (non-empty) iff `http` is granted |
| `limits`       | no       | requests; the host clamps each to its own ceiling (fuel 500M, 30 s, 1024 pages = 64 MiB) |
| `wasm`         | no       | module path or URL, resolved against the manifest's location; default `plugin.wasm` |
| `stage`        | no (`display`) | filters only: `display` = runs on the text the reader shows (TTS reads that text too); `speech` = runs only on what TTS speaks (pronunciation respellings) |
| `sha256`       | for URL installs | hex SHA-256 of the module; install fails on mismatch. Checked for bundled plugins too when present |

Permission rules (manifest is rejected otherwise):

- `http` — only for `kind: source`, and `allowedHosts` must be non-empty. https only.
- `storage` — any kind. Per-plugin key/value store.
- `book` — only for `filter` and `widget`. Read access to library book text.
- `activity` — only for `widget`. Read access to the reading history (book opens).

Defaults when `limits` is absent: fuel 50 000 000 instructions, 5 000 ms,
256 pages (16 MiB).

## Where plugins come from

- Bundled: `app/src/main/assets/plugins/<id>/plugin.json` + the module it
  names (default `plugin.wasm`). Read-only; cannot be uninstalled.
- Installed: `filesDir/plugins/<id>/plugin.json` + `plugin.wasm`, written by
  `PluginRepository.install(url)`. An installed plugin with the same id as a
  bundled one overrides it.
- Install/update from a URL: the URL points at a manifest. The host fetches it,
  resolves `wasm` against it, downloads the module, checks `sha256`, parses and
  link-checks it, and only then atomically swaps it into place. Update = same
  flow when the remote `version` is greater than the installed one.
- Catalog: `PluginRegistry.catalogUrl` (default
  `https://max-server.tail2415f8.ts.net:8420/index.json`) lists installable
  plugins: `{"abi": 1, "plugins": [{"id", "name", "version", "kind",
  "description", "permissions", "allowedHosts", "sha256", "manifest", "size"}]}`
  with `manifest` relative to the index. It is also the update channel for
  bundled plugins and for plugins installed without a source URL.

## ABI

All values crossing the boundary are **UTF-8 JSON** in the plugin's linear
memory. A buffer is passed as `(ptr: i32, len: i32)`. A returned buffer is an
`i64` packing `(ptr << 32) | len` (both unsigned 32-bit); `0` means "empty".

### Plugin exports (required)

| export | signature | meaning |
|--------|-----------|---------|
| `memory` | memory | the linear memory (must be exported as `memory`) |
| `skald_alloc` | `(len: i32) -> i32` | allocate `len` bytes, return ptr. The host writes inputs and host-call results here |
| `skald_invoke` | `(ptr: i32, len: i32) -> i64` | run one call; input is a request envelope, returns a response envelope |

No `_start`/`main` is run. A fresh instance is created for every
`skald_invoke`, so plugins hold no state between calls (use `kv_*`), and
never need to free memory.

Request envelope (host -> plugin):

```json
{ "fn": "search", "args": { "query": "dune" } }
```

Response envelope (plugin -> host), exactly one of:

```json
{ "ok": <any JSON> }
{ "err": "human readable message" }
```

### Host imports (module `"skald"`)

Only the imports the manifest's permissions allow are linked. Importing
anything else (including WASI) makes the module fail to load with a link
error — it never gets a runtime "permission denied" it could probe.

| import | signature | permission | request -> `ok` value |
|--------|-----------|------------|------------------------|
| `log` | `(level: i32, ptr: i32, len: i32)` | always | message is plain UTF-8, not JSON. level 0 debug, 1 info, 2 warn, 3 error. Max 4 KiB/message, 200 messages/call |
| `http_get` | `(ptr: i32, len: i32) -> i64` | `http` | `{"url": "https://host/path", "headers": {"Accept": "..."}}` -> `{"status": 200, "url": "<final url>", "body": "<text>"}` |
| `kv_get` | `(ptr: i32, len: i32) -> i64` | `storage` | `{"key": "k"}` -> `"value"` or `null` |
| `kv_put` | `(ptr: i32, len: i32) -> i64` | `storage` | `{"key": "k", "value": "v"}` (`null` deletes) -> `null` |
| `book_info` | `(ptr: i32, len: i32) -> i64` | `book` | `{"bookId": 12}` -> `{"id": 12, "title": "...", "author": "...", "chapters": [{"index": 0, "title": "..."}], "progress": 0.42}` |
| `chapter_text` | `(ptr: i32, len: i32) -> i64` | `book` | `{"bookId": 12, "chapter": 0}` -> `"plain text"` |
| `reading_stats` | `(ptr: i32, len: i32) -> i64` | `activity` | `{"days": 28}` (1..365, default 28) -> `{"now": 1764370000, "tzOffsetMinutes": 120, "events": [{"bookId": 12, "title": "...", "time": 1764300000, "progress": 0.42}]}` |

`reading_stats` events are book opens (unix seconds, oldest first) with the
book's current progress (0..1). Skald does not record minutes or pages read,
so widgets estimate them. `now` is the host clock: plugins have no clock.

Every `(ptr, len) -> i64` import returns a response envelope (`{"ok":..}` /
`{"err":..}`) that the host wrote into a buffer it got from `skald_alloc`.
Host-call errors (not allowed host, HTTP failure, unknown book) come back as
`err`, never as a trap.

Limits on host calls: `http_get` bodies are capped at 4 MiB, redirects are
followed only to allowed hosts, plain `http://` is refused; `kv` keys are
1..128 chars, values up to 64 KiB, 1 MiB total per plugin.

### Entry functions per kind

`source` (`OnlineBook`/`OnlineChapter` in Skald):

| fn | args | ok |
|----|------|----|
| `search` | `{"query": "dune"}` | `[Book]` |
| `popular` | `{}` | `[Book]` |
| `chapters` | `{"book": Book}` | `[{"index": 0, "title": "Chapter 1", "url": "https://..."}]` |
| `chapter_text` | `{"book": Book, "chapter": Chapter}` | `"plain text"` |

`Book` = `{"id": "remote-id", "title": "...", "author": "...", "url": "https://...", "coverUrl": "https://..." | null}`.
Topic search (recommendations) calls `search` with the topic as `query`.
Whole-book text = `chapter_text` of every chapter, joined by blank lines.

`filter` (enabled filters of a stage run in plugin-id order; display filters get one
call per run of paragraphs, joined by `\n`; speech filters one call per sentence):

| fn | args | ok |
|----|------|----|
| `filter` | `{"text": "...", "bookId": 12, "chapter": 3}` | `"rewritten text"` |

`widget`:

| fn | args | ok |
|----|------|----|
| `render` | `{"bookId": 12, "chapter": 3, "now": 1764370000, "tzOffsetMinutes": 120}` (`chapter` may be `null`; `now` = unix seconds; local time = UTC + `tzOffsetMinutes`) | a card object, see below |

Card objects carry a `type`; unknown types are skipped by the UI:

```json
{"type": "markdown", "title": "Card title", "markdown": "**CommonMark** body"}
{"type": "recap", "summary": "...", "lastLines": "...", "daysAway": 3, "chapterTitle": "Chapter 4"}
{"type": "characters", "characters": [{"name": "Paul", "note": "heir", "mentions": 42,
  "firstSeenChapter": "Chapter 1", "inThisChapter": true}]}
{"type": "stats", "minutesThisWeek": 95, "minutesLastWeek": 60, "streakDays": 4, "pagesThisWeek": 120}
```

`PluginWidget.render` returns the raw card object (`JsonObject`); the UI maps
each `type` onto its own model.

### Sandbox limits

- **Fuel**: every executed WASM instruction costs 1. Running out aborts the call (`PluginException.OutOfFuel`).
- **Time**: wall-clock deadline per call, including host calls (`PluginException.Timeout`). Coroutine cancellation also stops the plugin.
- **Memory**: the instance's memory may not grow past `memoryPages` (64 KiB each); `memory.grow` returns -1 beyond it.
- Traps (unreachable, out-of-bounds, stack overflow) surface as `PluginException.Trap`.
- `PluginHost.stats` (`StateFlow<Map<id, PluginCallStats>>`) counts calls, failures and
  consecutive failures per plugin, for health badges (e.g. a source is "broken" after 3 in a row).
- Chicory runs with `ByteBufferMemory` (its default memory needs VarHandles, API 33+). Plugins
  need Android 9+; on 8.x every plugin fails to load with a clear error instead of crashing.

### Speed: bundled plugins are compiled ahead of time

The interpreter is slow on ART. On the API 36 x86_64 emulator, one 16 KB piece took:

| filter | interpreter | build-time compiled |
|--------|-------------|---------------------|
| cleanup | 21.4 s | 0.73 s |
| glossary | 9.3 s | 0.51 s |
| pronounce | 6.3 s | 0.38 s |

`compileBundledPlugins` (Gradle; `scripts/ChicoryAot.java`) runs Chicory's
build-time compiler over `assets/plugins/*/plugin.wasm`, and D8 dexes the
classes. `AotPlugins.machineFor(sha256)` maps each exact module hash to its
compiled machine. A plugin installed or updated from a URL has a different
hash, so it runs in the interpreter with fuel as before. Compiled code skips
the fuel counter, which is acceptable because only our own pinned builds
compile; its time limit is a watchdog interrupt.

## Kotlin API (`com.skald.data.plugin`)

Hilt provides `PluginHost` and `PluginRegistry` (`data/di/PluginHostModule.kt`).

```kotlin
// Manifest
@Serializable data class PluginManifest(abi, id, name, version, kind: PluginKind, description, author,
    permissions: Set<PluginPermission>, allowedHosts: List<String>, limits: PluginLimits?, wasm: String,
    sha256: String?) { fun validate(): PluginManifest; companion object { fun parse(text: String) } }
enum class PluginKind { SOURCE, FILTER, WIDGET }            // JSON: source|filter|widget
enum class PluginPermission { HTTP, STORAGE, BOOK, ACTIVITY } // JSON: http|storage|book|activity

// Runtime
class PluginHost(services: PluginServices, ceiling: PluginLimits = PluginLimits.CEILING) {
    fun load(manifest: PluginManifest, wasm: ByteArray): LoadedPlugin      // validate + sha256 + parse + link check
    suspend fun invoke(plugin: LoadedPlugin, fn: String, args: JsonElement = JsonObject(emptyMap())): JsonElement
    val stats: StateFlow<Map<String, PluginCallStats>>   // calls, failures, consecutiveFailures, lastError, lastSuccessAt
}
class LoadedPlugin { val manifest: PluginManifest; val sha256: String }
sealed class PluginException : Exception   // InvalidManifest, Link, Abi, Trap, OutOfFuel, Timeout, Failed, Install

// What host imports call into (app implementations in parentheses)
class PluginServices(http: PluginHttp, kv: PluginKvStoreFactory, books: PluginBookAccess, log: PluginLog,
    activity: PluginActivityAccess, clock: () -> Long)                                           // (RepositoryPluginActivityAccess)
fun interface PluginHttp { fun get(url, headers, timeoutMs, maxBytes, isAllowed: (String) -> Boolean): PluginHttpResponse } // (OkHttpPluginNetwork)
interface PluginKvStore { fun get(key: String): String?; fun put(key: String, value: String?) }
fun interface PluginKvStoreFactory { fun forPlugin(pluginId: String): PluginKvStore }               // (FilePluginKvStore)
interface PluginBookAccess { fun book(bookId: Int): PluginBook?; fun chapterText(bookId: Int, chapter: Int): String? } // (RepositoryPluginBookAccess)

// Discovery / install
class PluginRegistry {
    val plugins: StateFlow<List<InstalledPlugin>>
    fun get(id: String): InstalledPlugin?
    fun usable(kind: PluginKind): List<LoadedPlugin>                   // enabled + loaded
    suspend fun refresh()                                              // call once at startup
    suspend fun fetchManifest(url: String): Result<PluginManifest>     // preview before install
    suspend fun install(manifestUrl: String): Result<InstalledPlugin>
    val catalogUrl: String                                             // DEFAULT_CATALOG_URL
    suspend fun catalog(): Result<List<PluginCatalogEntry>>            // entry.manifest = absolute URL
    suspend fun availableUpdates(): Result<Map<String, PluginCatalogEntry>>  // one fetch, for badges
    suspend fun checkUpdate(id: String): Result<PluginManifest?>       // null = up to date
    suspend fun update(id: String): Result<InstalledPlugin>
    suspend fun uninstall(id: String): Result<Unit>                    // installed -> .trash, bundled -> hidden
    suspend fun restore(id: String): Result<Unit>                      // undo uninstall
    suspend fun setEnabled(id: String, enabled: Boolean)
}
data class InstalledPlugin(manifest, origin: PluginOrigin, sha256, enabled, loaded: LoadedPlugin?, error: String?,
    sourceUrl: String?) { val usable: Boolean }
enum class PluginOrigin { BUNDLED, INSTALLED }

// Typed adapters per kind
class PluginOnlineSource(plugin, host) : OnlineSource            // id = "plugin:<plugin id>"
class PluginTextFilter(plugin, host) { suspend fun apply(text: String, bookId: Int, chapter: Int): String }
class PluginWidget(plugin, host, clock) { suspend fun render(bookId: Int, chapter: Int?): JsonObject }  // card with "type"; sends "now"
```

## How the app uses plugins

- `PluginRuntime.run()` (started from `Application.onCreate`) refreshes the
  registry and keeps enabled source plugins in `SourceCatalog` (after
  Gutenberg, before the built-in sites), with ids `plugin:<plugin id>`. The
  online screens, search and imports see them like any other source.
- `TextFilters` (domain, bound to `PluginTextFilters`). Filters of one stage
  run in plugin-id order. Failures leave the text unchanged and are logged
  under `Plugin/<id>`.
  - Reader: once the book is parsed, `ReaderModel` collects
    `GetTextUseCase.filterUpdates`. The raw text shows at once and `display`
    filters swap in piece by piece, nearest the reading position first,
    because filters cost about 0.5-1 s per 16 KB piece on a desktop JVM and
    more on ART. Results are cached by content. Paragraph counts are kept, so
    saved positions and progress stay valid.
  - TTS: `NarrationPlayer` and the audiobook generator pass each utterance
    through display and then speech filters (`forSpeech(includeDisplay =
    true)`) just before synthesis. Highlighting still follows the page, and
    audio is cleaned even where the page is not filtered yet. An utterance
    that filters would blank is spoken unchanged.
- `RealPluginRepository` (domain `PluginRepository`, bound in
  `PluginModule`): plugin list, update badges from the catalog, source health
  (`BROKEN` after 3 failed calls in a row or when the module failed to load),
  and soft uninstall: installed plugins go to `.trash/` and bundled ones are
  hidden, so `restore` can undo it. `characters(bookId)` and `readingStats()`
  render the first enabled widget whose card `type` is `characters` or
  `stats`. The chapter is estimated from the book's progress, and reading
  stats use the most recently opened book.

## Writing a plugin in Rust (no SDK needed)

`Cargo.toml`: `crate-type = ["cdylib"]`, `serde_json`, `[profile.release] opt-level = "s", lto = true, panic = "abort"`.
Build with `cargo build --release --target wasm32-unknown-unknown`.

```rust
use serde_json::{json, Value};

#[link(wasm_import_module = "skald")]
extern "C" {
    fn log(level: i32, ptr: *const u8, len: usize);
    fn kv_get(ptr: *const u8, len: usize) -> u64; // needs "storage"
}

#[no_mangle]
pub extern "C" fn skald_alloc(len: usize) -> *mut u8 {
    let mut buf = Vec::<u8>::with_capacity(len);
    let ptr = buf.as_mut_ptr();
    std::mem::forget(buf); // instance is thrown away after the call
    ptr
}

fn out(v: &Value) -> u64 {
    let bytes = v.to_string().into_bytes().leak();
    ((bytes.as_ptr() as u64) << 32) | bytes.len() as u64
}

unsafe fn read(packed: u64) -> Value {
    let (ptr, len) = ((packed >> 32) as usize, (packed & 0xffff_ffff) as usize);
    serde_json::from_slice(std::slice::from_raw_parts(ptr as *const u8, len)).unwrap_or(Value::Null)
}

#[no_mangle]
pub unsafe extern "C" fn skald_invoke(ptr: *const u8, len: usize) -> u64 {
    let req: Value = serde_json::from_slice(std::slice::from_raw_parts(ptr, len)).unwrap();
    let msg = "filter called";
    log(1, msg.as_ptr(), msg.len());
    match req["fn"].as_str() {
        Some("filter") => {
            let text = req["args"]["text"].as_str().unwrap_or("");
            out(&json!({ "ok": text.to_uppercase() }))
        }
        _ => out(&json!({ "err": "unknown fn" })),
    }
}
```

Host-call helper pattern: serialize the request, call the import, then
`read(packed)` and look at `ok` / `err`.

The unit tests (`app/src/test/java/com/skald/data/plugin/`) carry small WAT
plugins that show the ABI without any toolchain.
