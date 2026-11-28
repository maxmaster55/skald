//! Character tracker: "who's who so far", never past the chapter being read.
//!
//! Names are mined chapter by chapter with `story::names` and cached in plugin
//! storage (`chars:<book>:<chapter>`), so only chapters not yet analysed cost
//! anything. At most [`BATCH`] new chapters are analysed per render; the card
//! says so while indexing is still catching up.

use skald_sdk::{json, skald_plugin, story, Host, Value};
use std::collections::BTreeMap;

/// New chapters analysed per render (keeps one call inside the fuel budget).
const BATCH: i64 = 12;
const TOP: usize = 12;
/// Per-chapter names kept in the cache.
const PER_CHAPTER: usize = 60;

#[derive(Default)]
struct Agg {
    count: usize,
    first: i64,
    last: i64,
    snippet: String,
    in_current: bool,
    role: Option<String>,
}

fn analyse<H: Host>(host: &H, book: i64, chapter: i64) -> Result<Vec<Value>, String> {
    let key = format!("chars:{book}:{chapter}");
    if let Some(raw) = host.kv_get(&key)? {
        if let Ok(Value::Array(rows)) = serde_json::from_str(&raw) {
            return Ok(rows);
        }
    }
    let text = skald_sdk::text::clean(&host.chapter_text(book, chapter)?);
    let mut rows: Vec<(String, story::NameInfo)> = story::names(&text).into_iter().collect();
    rows.sort_by(|a, b| b.1.count.cmp(&a.1.count).then(a.0.cmp(&b.0)));
    let rows: Vec<Value> = rows
        .into_iter()
        .take(PER_CHAPTER)
        .map(|(n, i)| json!([n, i.count, i.snippet, i.role]))
        .collect();
    host.kv_put(&key, Some(&Value::Array(rows.clone()).to_string()))?;
    Ok(rows)
}

/// Folds a bare first/last name into the full name that contains it
/// ("Ping'an" → "Chen Ping'an") when that full name is at least as common.
fn merge_aliases(agg: &mut BTreeMap<String, Agg>) {
    let full: Vec<String> = agg.keys().filter(|k| k.contains(' ')).cloned().collect();
    let singles: Vec<String> = agg.keys().filter(|k| !k.contains(' ')).cloned().collect();
    for s in singles {
        let owners: Vec<&String> = full.iter().filter(|f| f.split(' ').next() == Some(&s) || f.split(' ').last() == Some(&s)).collect();
        if owners.len() == 1 {
            let owner = owners[0].clone();
            if let Some(part) = agg.remove(&s) {
                let o = agg.get_mut(&owner).expect("owner exists");
                o.count += part.count;
                o.first = o.first.min(part.first);
                o.last = o.last.max(part.last);
                o.in_current |= part.in_current;
            }
        }
    }
}

pub fn render<H: Host>(host: &H, book: i64, chapter: Option<i64>) -> Result<Value, String> {
    let info = host.book_info(book)?;
    let total = info["chapters"].as_array().map_or(0, |c| c.len()) as i64;
    let current = chapter.unwrap_or(0).clamp(0, (total - 1).max(0));

    let mut agg: BTreeMap<String, Agg> = BTreeMap::new();
    let mut fresh = 0;
    let mut indexed_to = -1;
    for ch in 0..=current {
        let cached = host.kv_get(&format!("chars:{book}:{ch}"))?.is_some();
        if !cached {
            if fresh >= BATCH {
                break;
            }
            fresh += 1;
        }
        for row in analyse(host, book, ch)? {
            let (name, count) = (row[0].as_str().unwrap_or_default().to_string(), row[1].as_u64().unwrap_or(0) as usize);
            let a = agg.entry(name).or_insert_with(|| Agg { first: ch, snippet: row[2].as_str().unwrap_or_default().to_string(), ..Default::default() });
            a.count += count;
            a.last = ch;
            a.in_current = ch == current;
            if a.role.is_none() {
                a.role = row[3].as_str().map(str::to_string);
            }
        }
        indexed_to = ch;
    }
    merge_aliases(&mut agg);

    let mut list: Vec<(String, Agg)> = agg
        .into_iter()
        .filter(|(n, a)| a.count >= 3 || (n.contains(' ') && a.count >= 2))
        .collect();
    list.sort_by(|a, b| b.1.count.cmp(&a.1.count).then(a.0.cmp(&b.0)));

    let title = format!("Who's who · up to chapter {}", current + 1);
    let mut md = String::new();
    if list.is_empty() {
        md.push_str("No recurring characters yet.");
    }
    for (name, a) in list.iter().take(TOP) {
        md.push_str(&format!("- **{name}**"));
        if let Some(role) = &a.role {
            md.push_str(&format!(" — {role}"));
        }
        md.push_str(&format!(" · ch. {} · {} mentions\n", a.first + 1, a.count));
    }
    if indexed_to < current {
        md.push_str(&format!("\n_Still indexing: chapter {} of {} read so far. Reopen to continue._", indexed_to + 1, current + 1));
    } else {
        md.push_str("\n_Spoiler-safe: only chapters up to the one you are reading._");
    }
    let characters: Vec<Value> = list
        .iter()
        .take(TOP)
        .map(|(name, a)| json!({
            "name": name,
            "note": a.role.clone().unwrap_or_else(|| a.snippet.clone()),
            "mentions": a.count,
            "firstSeenChapter": a.first + 1,
            "inThisChapter": a.in_current,
        }))
        .collect();
    // `type`/`characters` feed the native card; `title`/`markdown` are the generic fallback.
    Ok(json!({ "type": "characters", "characters": characters, "title": title, "markdown": md.trim().to_string() }))
}

pub fn handle<H: Host>(host: &H, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "render" => render(host, args["bookId"].as_i64().ok_or("render needs bookId")?, args["chapter"].as_i64()),
        other => Err(format!("unknown fn {other}")),
    }
}

skald_plugin!(handle);

#[cfg(test)]
mod tests {
    use super::*;
    use skald_sdk::{abi::dispatch, mock::MockHost};

    fn host() -> MockHost {
        let mut h = MockHost::default();
        h.add_fixture_book(1, "Unsheathed", include_str!("../../fixtures/unsheathed_ch1-4.json"));
        h
    }

    fn render_md(h: &MockHost, chapter: i64) -> String {
        let r: Value = serde_json::from_str(&dispatch(h, handle, json!({"fn": "render", "args": {"bookId": 1, "chapter": chapter}}).to_string().as_bytes())).unwrap();
        assert!(r["err"].is_null(), "{r}");
        r["ok"]["markdown"].as_str().unwrap().to_string()
    }

    #[test]
    fn tracks_characters_without_spoilers() {
        let h = host();
        let early = render_md(&h, 0);
        assert!(early.contains("**Chen Ping'an**"), "{early}");
        let card: Value = serde_json::from_str(&dispatch(&h, handle, json!({"fn": "render", "args": {"bookId": 1, "chapter": 0}}).to_string().as_bytes())).unwrap();
        assert_eq!(card["ok"]["type"], "characters");
        assert_eq!(card["ok"]["characters"][0]["name"], "Chen Ping'an");
        assert_eq!(card["ok"]["characters"][0]["firstSeenChapter"], 1);
        assert_eq!(card["ok"]["characters"][0]["inThisChapter"], true);
        assert!(card["ok"]["characters"][0]["note"].as_str().unwrap().len() > 5);
        assert!(early.contains("ch. 1"));
        // Anyone who first appears after chapter 1 must not leak into the chapter-1 card.
        let late = render_md(&h, 3);
        let early_names: Vec<&str> = early.lines().filter(|l| l.starts_with("- **")).collect();
        let late_names: Vec<&str> = late.lines().filter(|l| l.starts_with("- **")).collect();
        assert!(late_names.len() >= early_names.len());
        for line in late.lines().filter(|l| l.starts_with("- **")) {
            let first_seen: i64 = line.split("ch. ").nth(1).unwrap().split(' ').next().unwrap().parse().unwrap();
            assert!((1..=4).contains(&first_seen));
        }
        for line in early.lines().filter(|l| l.starts_with("- **")) {
            assert!(line.contains("ch. 1"), "{line}");
        }
        println!("{early}\n---\n{late}");
    }

    #[test]
    fn second_render_uses_cache() {
        let h = host();
        render_md(&h, 3);
        let kv_before = h.kv.borrow().len();
        assert_eq!(kv_before, 4);
        render_md(&h, 3);
        assert_eq!(h.kv.borrow().len(), kv_before);
    }
}
