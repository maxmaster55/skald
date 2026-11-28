//! Reading stats card: progress, time spent, streak and pace.
//!
//! Plugins have no clock, so the host passes `now` (unix seconds, optionally
//! `tzOffsetMinutes`) in `render` args. Each render is a "visit"; the gap
//! between two visits of the same book counts as reading time when it is under
//! [`MAX_GAP_SECS`]. Without `now` the card still shows progress and an
//! estimate at the default pace.

use skald_sdk::{json, skald_plugin, story, Host, Value};
use std::collections::BTreeMap;

const MAX_GAP_SECS: i64 = 20 * 60;
const DEFAULT_WPM: f64 = 230.0;
/// Words per printed page, for the pages-read figure.
const WORDS_PER_PAGE: f64 = 250.0;
const KEEP_DAYS: usize = 120;

#[derive(Default)]
struct BookState {
    last_t: i64,
    last_ch: i64,
    minutes: f64,
    words: f64,
    avg_words: f64,
}

fn load<H: Host>(host: &H, key: &str) -> Value {
    host.kv_get(key).ok().flatten().and_then(|r| serde_json::from_str(&r).ok()).unwrap_or(Value::Null)
}

/// Longest run of consecutive active days ending today or yesterday.
fn streak(days: &BTreeMap<i64, (f64, f64)>, today: i64) -> usize {
    let mut d = if days.contains_key(&today) { today } else { today - 1 };
    let mut n = 0;
    while days.contains_key(&d) {
        n += 1;
        d -= 1;
    }
    n
}

fn fmt_minutes(m: f64) -> String {
    let m = m.round() as i64;
    if m >= 60 { format!("{}h {:02}m", m / 60, m % 60) } else { format!("{m} min") }
}

fn render<H: Host>(host: &H, book: i64, chapter: Option<i64>, now: Option<i64>, tz_min: i64) -> Result<Value, String> {
    let info = host.book_info(book)?;
    let total = info["chapters"].as_array().map_or(0, |c| c.len()) as i64;
    let current = chapter.unwrap_or(0).clamp(0, (total - 1).max(0));
    let text = host.chapter_text(book, current)?;

    let bkey = format!("stats:b:{book}");
    let s = load(host, &bkey);
    let mut st = BookState {
        last_t: s["lastT"].as_i64().unwrap_or(0),
        last_ch: s["lastCh"].as_i64().unwrap_or(current),
        minutes: s["minutes"].as_f64().unwrap_or(0.0),
        words: s["words"].as_f64().unwrap_or(0.0),
        avg_words: s["avgWords"].as_f64().unwrap_or(0.0),
    };
    // Running mean of chapter length over the chapters this reader opened.
    let n = s["samples"].as_f64().unwrap_or(0.0);
    let this_words = story::word_count(&text) as f64;
    if this_words > 0.0 && s["lastCh"].as_i64() != Some(current) {
        st.avg_words = (st.avg_words * n + this_words) / (n + 1.0);
    }
    let samples = if s["lastCh"].as_i64() != Some(current) { n + 1.0 } else { n };
    if st.avg_words == 0.0 {
        st.avg_words = this_words;
    }

    let mut days: BTreeMap<i64, (f64, f64)> = load(host, "stats:days")
        .as_object()
        .map(|o| o.iter().filter_map(|(k, v)| Some((k.parse().ok()?, (v["m"].as_f64()?, v["w"].as_f64()?)))).collect())
        .unwrap_or_default();
    let mut today = None;
    if let Some(now) = now {
        let day = (now + tz_min * 60).div_euclid(86_400);
        today = Some(day);
        let gap = now - st.last_t;
        let (mut gained, mut gained_words) = (0.0, 0.0);
        if st.last_t > 0 && (1..=MAX_GAP_SECS).contains(&gap) {
            gained = gap as f64 / 60.0;
            st.minutes += gained;
            if current > st.last_ch {
                gained_words = (current - st.last_ch) as f64 * st.avg_words;
                st.words += gained_words;
            }
        }
        let entry = days.entry(day).or_insert((0.0, 0.0));
        entry.0 += gained;
        entry.1 += gained_words;
        while days.len() > KEEP_DAYS {
            let oldest = *days.keys().next().expect("non-empty");
            days.remove(&oldest);
        }
        st.last_t = now;
        st.last_ch = current;
        host.kv_put(&bkey, Some(&json!({"lastT": st.last_t, "lastCh": st.last_ch, "minutes": st.minutes, "words": st.words, "avgWords": st.avg_words, "samples": samples}).to_string()))?;
        host.kv_put("stats:days", Some(&Value::Object(days.iter().map(|(d, m)| (d.to_string(), json!({"m": m.0, "w": m.1}))).collect()).to_string()))?;
    }

    let measured_wpm = (st.minutes >= 5.0 && st.words > 0.0).then(|| st.words / st.minutes);
    let wpm = measured_wpm.unwrap_or(DEFAULT_WPM);
    let remaining_chapters = (total - current - 1).max(0) as f64;
    let remaining_min = remaining_chapters * st.avg_words / wpm;
    let pct = if total > 0 { (current + 1) as f64 * 100.0 / total as f64 } else { 0.0 };

    let mut md = format!("- **Progress:** chapter {} of {} ({:.0}%)\n", current + 1, total, pct);
    md.push_str(&format!("- **Left to read:** ~{} at {} wpm{}\n", fmt_minutes(remaining_min), wpm.round(), if measured_wpm.is_some() { "" } else { " (default pace)" }));
    match today {
        Some(day) => {
            md.push_str(&format!("- **Time in this book:** {}\n", fmt_minutes(st.minutes)));
            md.push_str(&format!("- **Today:** {}\n", fmt_minutes(days.get(&day).map_or(0.0, |d| d.0))));
            md.push_str(&format!("- **Streak:** {} day{}\n", streak(&days, day), if streak(&days, day) == 1 { "" } else { "s" }));
        }
        None => md.push_str("- _Time, streak and pace need the host clock (`now` in render args)._\n"),
    }
    // Weeks are the 7 days ending today / the 7 before.
    let sum = |from: i64, to: i64, pick: fn(&(f64, f64)) -> f64| days.range(from..=to).map(|(_, v)| pick(v)).sum::<f64>();
    let day = today.unwrap_or(0);
    // `type`/stats fields feed the native card; `title`/`markdown` are the generic fallback.
    Ok(json!({
        "type": "stats",
        "minutesThisWeek": sum(day - 6, day, |d| d.0).round() as i64,
        "minutesLastWeek": sum(day - 13, day - 7, |d| d.0).round() as i64,
        "streakDays": today.map_or(0, |d| streak(&days, d)),
        "pagesThisWeek": (sum(day - 6, day, |d| d.1) / WORDS_PER_PAGE).round() as i64,
        "title": "Reading stats",
        "markdown": md.trim().to_string(),
    }))
}

pub fn handle<H: Host>(host: &H, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "render" => render(
            host,
            args["bookId"].as_i64().ok_or("render needs bookId")?,
            args["chapter"].as_i64(),
            args["now"].as_i64(),
            args["tzOffsetMinutes"].as_i64().unwrap_or(0),
        ),
        other => Err(format!("unknown fn {other}")),
    }
}

skald_plugin!(handle);

#[cfg(test)]
mod tests {
    use super::*;
    use skald_sdk::{abi::dispatch, mock::MockHost};

    const T0: i64 = 20_785 * 86_400 + 9 * 3600; // 2026-11-28 09:00 UTC

    fn md(h: &MockHost, chapter: i64, now: Option<i64>) -> String {
        let r: Value = serde_json::from_str(&dispatch(h, handle, json!({"fn": "render", "args": {"bookId": 1, "chapter": chapter, "now": now}}).to_string().as_bytes())).unwrap();
        assert!(r["err"].is_null(), "{r}");
        r["ok"]["markdown"].as_str().unwrap().to_string()
    }

    fn host() -> MockHost {
        let mut h = MockHost::default();
        h.add_fixture_book(1, "Unsheathed", include_str!("../../fixtures/unsheathed_ch1-4.json"));
        h
    }

    #[test]
    fn without_clock_shows_progress_only() {
        let out = md(&host(), 1, None);
        assert!(out.contains("chapter 2 of 4 (50%)") && out.contains("default pace") && out.contains("host clock"), "{out}");
    }

    #[test]
    fn tracks_time_pace_and_streak_across_days() {
        let h = host();
        // Day 1: open ch1, read 10 min, open ch2.
        md(&h, 0, Some(T0));
        md(&h, 1, Some(T0 + 600));
        // Day 2 and 3: a visit each (gap too long to count as reading, but the day is active).
        md(&h, 1, Some(T0 + 86_400));
        let out = md(&h, 2, Some(T0 + 2 * 86_400));
        println!("{out}");
        assert!(out.contains("**Streak:** 3 days"), "{out}");
        let card: Value = serde_json::from_str(&dispatch(&h, handle, json!({"fn": "render", "args": {"bookId": 1, "chapter": 2, "now": T0 + 2 * 86_400 + 60}}).to_string().as_bytes())).unwrap();
        assert_eq!(card["ok"]["type"], "stats");
        assert_eq!(card["ok"]["streakDays"], 3);
        assert_eq!(card["ok"]["minutesThisWeek"], 11); // 10 min + the 1 min between the last two visits
        assert_eq!(card["ok"]["minutesLastWeek"], 0);
        assert!(card["ok"]["pagesThisWeek"].as_i64().unwrap() >= 1);
        assert!(out.contains("**Time in this book:** 10 min"), "{out}");
        assert!(out.contains("**Today:** 0 min"));
        assert!(!out.contains("default pace"), "pace should be measured after 10 reading minutes: {out}");
    }

    #[test]
    fn broken_streak_resets() {
        let h = host();
        md(&h, 0, Some(T0));
        let out = md(&h, 0, Some(T0 + 3 * 86_400));
        assert!(out.contains("**Streak:** 1 day\n") || out.ends_with("**Streak:** 1 day"), "{out}");
    }
}
