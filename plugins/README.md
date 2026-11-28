# Skald WASM plugins

Rust → `wasm32-unknown-unknown`, ABI v1 (see `docs/plugins.md` on `skald/wasm-host`).

| crate | id | kind | needs |
|---|---|---|---|
| `source-novelrest` | dev.skald.source.novelrest | source | http: novelrest.vercel.app |
| `source-novelbuddy` | dev.skald.source.novelbuddy | source | http: api.novelbuddy.me |
| `filter-cleanup` | dev.skald.filter.cleanup | filter | – |
| `filter-glossary` | dev.skald.filter.glossary | filter | storage |
| `filter-pronounce` | dev.skald.filter.pronounce | filter | storage |
| `widget-characters` | dev.skald.widget.characters | widget | book, storage |
| `widget-recap` | dev.skald.widget.recap | widget | book |
| `widget-stats` | dev.skald.widget.stats | widget | book, storage |

- `sdk/` — shared logic and the ABI glue (`skald_plugin!(handler)`); plugin logic is generic over `Host`, so it runs natively against `MockHost` in unit tests.
- `runner/` — loads the *built* `.wasm` in wasmi, links only manifest-permitted imports, reports fuel used. Run via the build script.
- `fixtures/` — real responses/chapter text captured from NovelBuddy/NovelRest (Unsheathed ch. 1–4).
- Filters also accept `set_rules {bookId|null, rules}` (glossary `gloss:<id>`, pronounce `pron:<id>` / `pron:*`).
- Widgets return the generic `{title, markdown}` plus a typed card (`type: characters|recap|stats`). `widget-stats` wants `now` (unix s) and optional `tzOffsetMinutes` in `render` args for time/streak/pace.
- To fix a broken site: edit the source crate, bump `version` in its `plugin.json`, run `scripts/build-plugins.py --publish`.

`scripts/build-plugins.py` builds, tests, writes `app/src/main/assets/plugins/<id>/` and `plugins/dist/` (+ `index.json`), and with `--publish` scp's to `max-server:/srv/skald-plugins/`.
