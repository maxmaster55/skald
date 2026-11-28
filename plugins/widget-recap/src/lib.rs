//! "Previously on…" recap card: what happened in the chapters before the one
//! you are about to read, and where you left off. Only chapters strictly
//! before the current one are read, so it cannot spoil what comes next.

use skald_sdk::{json, skald_plugin, story, Host, Value};

/// How many preceding chapters feed the recap.
const WINDOW: i64 = 2;

fn render<H: Host>(host: &H, book: i64, chapter: Option<i64>) -> Result<Value, String> {
    let info = host.book_info(book)?;
    let titles: Vec<String> = info["chapters"].as_array().map(|c| c.iter().map(|c| c["title"].as_str().unwrap_or("").to_string()).collect()).unwrap_or_default();
    let current = chapter.unwrap_or(0).clamp(0, (titles.len() as i64 - 1).max(0));
    if current == 0 {
        return Ok(json!({ "type": "markdown", "title": "Previously on…", "markdown": "You are at the very beginning — nothing to recap yet." }));
    }

    let from = (current - WINDOW).max(0);
    let mut md = String::new();
    let mut last_text = String::new();
    let mut summary: Vec<String> = Vec::new();
    for ch in from..current {
        let text = skald_sdk::text::clean(&host.chapter_text(book, ch)?);
        let bullets = story::summarize(&text, 3);
        md.push_str(&format!("**{}**\n", titles.get(ch as usize).filter(|t| !t.is_empty()).cloned().unwrap_or_else(|| format!("Chapter {}", ch + 1))));
        summary.extend(bullets.iter().cloned());
        for b in &bullets {
            md.push_str(&format!("- {b}\n"));
        }
        md.push('\n');
        last_text = text;
    }

    let mut cast: Vec<(String, usize)> = story::names(&last_text).into_iter().map(|(n, i)| (n, i.count)).filter(|(_, c)| *c >= 2).collect();
    cast.sort_by(|a, b| b.1.cmp(&a.1).then(a.0.cmp(&b.0)));
    if !cast.is_empty() {
        md.push_str(&format!("**In the spotlight:** {}\n\n", cast.iter().take(4).map(|(n, _)| n.as_str()).collect::<Vec<_>>().join(", ")));
    }
    let tail: Vec<&str> = story::sentences(&last_text);
    let left_off = tail[tail.len().saturating_sub(2)..].join(" ");
    md.push_str(&format!("**Where you left off:** {left_off}"));

    let prev_title = titles.get(current as usize - 1).filter(|t| !t.is_empty()).cloned().unwrap_or_else(|| format!("Chapter {current}"));
    // `type`/`summary`/… feed the native recap card; `title`/`markdown` are the generic fallback.
    Ok(json!({
        "type": "recap",
        "summary": summary.join(" "),
        "lastLines": left_off,
        "daysAway": 0,
        "chapterTitle": prev_title,
        "title": format!("Previously on… (before chapter {})", current + 1),
        "markdown": md.trim().to_string(),
    }))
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

    fn card(h: &MockHost, chapter: i64) -> Value {
        let r: Value = serde_json::from_str(&dispatch(h, handle, json!({"fn": "render", "args": {"bookId": 1, "chapter": chapter}}).to_string().as_bytes())).unwrap();
        assert!(r["err"].is_null(), "{r}");
        r["ok"].clone()
    }

    #[test]
    fn recap_of_real_chapters() {
        let mut h = MockHost::default();
        h.add_fixture_book(1, "Unsheathed", include_str!("../../fixtures/unsheathed_ch1-4.json"));
        let c = card(&h, 2);
        let md = c["markdown"].as_str().unwrap();
        println!("{}\n{md}", c["title"]);
        assert_eq!(c["title"], "Previously on… (before chapter 3)");
        assert!(md.contains("**Chapter 1: Jingzhe**") && md.contains("**Chapter 2: Open the Door**"));
        assert!(!md.contains("Chapter 3"), "must not reach into the current chapter");
        assert!(md.contains("Chen Ping'an"));
        assert!(md.contains("**Where you left off:**"));
        assert_eq!(c["type"], "recap");
        assert_eq!(c["chapterTitle"], "Chapter 2: Open the Door");
        assert!(c["lastLines"].as_str().unwrap().contains("remaining five copper coins"));
        assert!(c["summary"].as_str().unwrap().contains("Chen Ping'an"));
        assert!(md.matches("\n- ").count() >= 4);
    }

    #[test]
    fn first_chapter_has_no_recap() {
        let mut h = MockHost::default();
        h.add_fixture_book(1, "Unsheathed", include_str!("../../fixtures/unsheathed_ch1-4.json"));
        assert!(card(&h, 0)["markdown"].as_str().unwrap().contains("nothing to recap"));
    }
}
