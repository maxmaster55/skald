//! NovelBuddy (novelbuddy.me) — JSON API on api.novelbuddy.me. Port of the
//! app's built-in `NovelBuddySource`, minus the `__NEXT_DATA__` fallback: the
//! search id works directly with the chapters API.

use skald_sdk::{arg, field, get_json, html, json, skald_plugin, to_value, url_encode, Book, Chapter, Host, Value};

const SITE: &str = "https://novelbuddy.me";
const API: &str = "https://api.novelbuddy.me";

fn books(payload: &Value) -> Vec<Book> {
    payload["data"]["items"]
        .as_array()
        .map(|a| a.as_slice())
        .unwrap_or_default()
        .iter()
        .filter(|i| !field(i, "id").is_empty() && !field(i, "name").is_empty())
        .map(|i| Book {
            id: field(i, "id"),
            title: field(i, "name"),
            url: format!("{SITE}/{}", field(i, "url").trim_start_matches('/')),
            author: None,
            cover_url: Some(field(i, "cover")).filter(|c| !c.is_empty()),
        })
        .collect()
}

/// The API lists newest first; the reader wants oldest first. The ids the
/// reader API needs ride along in the chapter URL's query string.
fn chapters<H: Host>(host: &H, book: &Book) -> Result<Vec<Chapter>, String> {
    let payload = get_json(host, &format!("{API}/titles/{}/chapters", book.id))?;
    if payload["success"] != json!(true) {
        return Err("Chapters API refused the request".into());
    }
    let list = payload["data"]["chapters"].as_array().ok_or("No chapters payload")?;
    Ok(list
        .iter()
        .rev()
        .filter(|c| !field(c, "url").is_empty())
        .enumerate()
        .map(|(index, c)| Chapter {
            index,
            title: Some(field(c, "name")).filter(|t| !t.is_empty()).unwrap_or_else(|| "Chapter".into()),
            url: format!("{SITE}/{}?id={}&chapterId={}", field(c, "url").trim_start_matches('/'), book.id, field(c, "id")),
        })
        .collect())
}

fn query_param<'a>(url: &'a str, key: &str) -> Option<&'a str> {
    url.split_once('?')?.1.split('&').find_map(|kv| kv.strip_prefix(key)?.strip_prefix('='))
}

fn chapter_text<H: Host>(host: &H, chapter: &Chapter) -> Result<String, String> {
    let (id, chapter_id) = query_param(&chapter.url, "id")
        .zip(query_param(&chapter.url, "chapterId"))
        .ok_or("chapter URL lacks id/chapterId")?;
    let payload = get_json(host, &format!("{API}/titles/{id}/chapters/{chapter_id}"))?;
    let content = field(&payload["data"]["chapter"], "content");
    if content.trim().is_empty() {
        return Err("chapter has no content".into());
    }
    // Drop the injected Webnovel promo paragraphs the site mixes into bodies.
    let kept: Vec<&str> = content.split("</p>").filter(|p| !p.to_ascii_lowercase().contains("webnovel")).collect();
    Ok(html::to_text(&kept.join("</p>")))
}

pub fn handle<H: Host>(host: &H, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "popular" => to_value(&books(&get_json(host, &format!("{API}/titles/search?sort=views&page=1&limit=24"))?)),
        "search" => {
            let query: String = arg(args, "query")?;
            if query.trim().is_empty() {
                return Ok(json!([]));
            }
            to_value(&books(&get_json(host, &format!("{API}/titles/search?q={}&page=1&limit=24", url_encode(query.trim())))?))
        }
        "chapters" => to_value(&chapters(host, &arg(args, "book")?)?),
        "chapter_text" => Ok(json!(chapter_text(host, &arg(args, "chapter")?)?)),
        other => Err(format!("unknown fn {other}")),
    }
}

skald_plugin!(handle);

#[cfg(test)]
mod tests {
    use super::*;
    use skald_sdk::{abi::dispatch, mock::MockHost};

    fn call(h: &MockHost, req: Value) -> Value {
        serde_json::from_str(&dispatch(h, handle, req.to_string().as_bytes())).unwrap()
    }

    #[test]
    fn full_flow_on_real_responses() {
        let mut h = MockHost::default();
        h.http.insert(format!("{API}/titles/search?q=sword&page=1&limit=24"), include_str!("../../fixtures/nb_search.json").into());
        h.http.insert(format!("{API}/titles/yDEpRAYm/chapters"), include_str!("../../fixtures/nb_chapters.json").into());
        h.http.insert(format!("{API}/titles/yDEpRAYm/chapters/DwlogRj2"), include_str!("../../fixtures/nb_text.json").into());

        let found = call(&h, json!({"fn": "search", "args": {"query": "sword"}}));
        let book = found["ok"][0].clone();
        assert_eq!(book["title"], "Unsheathed");
        assert_eq!(book["url"], "https://novelbuddy.me/unsheathed");
        assert_eq!(book["coverUrl"], "https://rs.novelbuddy.me/covers/unsheathed.png");

        let chapters = call(&h, json!({"fn": "chapters", "args": {"book": book}}));
        let list = chapters["ok"].as_array().unwrap();
        assert_eq!(list.len(), 4);
        // Oldest first, indices renumbered.
        assert_eq!(list[0]["title"], "Chapter 1: Jingzhe");
        assert_eq!(list[0]["index"], 0);
        assert_eq!(list[0]["url"], "https://novelbuddy.me/unsheathed/chapter-1-jingzhe?id=yDEpRAYm&chapterId=DwlogRj2");

        let text = call(&h, json!({"fn": "chapter_text", "args": {"book": book, "chapter": list[0]}}));
        let text = text["ok"].as_str().unwrap();
        assert!(text.starts_with("Chapter 1: Jingzhe\n\n[1]\n\nThe second day of the second month"), "{}", &text[..120]);
        assert!(text.contains("The young boy's name was Chen Ping'an"));
        assert!(!text.contains('<'));
    }

    #[test]
    fn rejects_foreign_chapter_url() {
        let h = MockHost::default();
        let r = call(&h, json!({"fn": "chapter_text", "args": {"chapter": {"index": 0, "title": "x", "url": "https://novelbuddy.me/x"}}}));
        assert!(r["err"].as_str().unwrap().contains("lacks id"));
    }
}
