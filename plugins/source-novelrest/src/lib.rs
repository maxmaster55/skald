//! NovelRest (novelrest.vercel.app) — a clean JSON API under /api/lnreader.
//! Port of the app's built-in `NovelRestSource`.

use skald_sdk::{arg, field, get_json, html, json, skald_plugin, to_value, url_encode, Book, Chapter, Host, Value};

const SITE: &str = "https://novelrest.vercel.app";

fn api() -> String {
    format!("{SITE}/api/lnreader")
}

fn books(payload: &Value) -> Vec<Book> {
    payload["novels"]
        .as_array()
        .map(|a| a.as_slice())
        .unwrap_or_default()
        .iter()
        .filter_map(|n| {
            let (slug, title) = (field(n, "slug"), field(n, "title"));
            if slug.is_empty() || title.is_empty() {
                return None;
            }
            Some(Book {
                url: format!("{SITE}/novels/{slug}"),
                id: slug,
                title,
                author: Some(field(n, "author")).filter(|a| !a.is_empty()),
                cover_url: Some(field(n, "coverImage")).filter(|c| !c.is_empty()),
            })
        })
        .collect()
}

fn chapters<H: Host>(host: &H, book: &Book) -> Result<Vec<Chapter>, String> {
    let slug = book.id.trim_matches('/');
    let novel = get_json(host, &format!("{}/novels/{slug}", api()))?;
    Ok(novel["chapters"]
        .as_array()
        .map(|a| a.as_slice())
        .unwrap_or_default()
        .iter()
        .filter(|c| !field(c, "number").is_empty())
        .enumerate()
        .map(|(index, c)| {
            let number = field(c, "number");
            Chapter {
                index,
                title: Some(field(c, "title")).filter(|t| !t.is_empty()).unwrap_or_else(|| format!("Chapter {number}")),
                url: format!("{SITE}/novels/{slug}/{number}"),
            }
        })
        .collect())
}

/// Chapter URLs are `/novels/{slug}/{number}`; the API wants `/novels/{slug}/chapters/{number}`.
fn chapter_text<H: Host>(host: &H, chapter: &Chapter) -> Result<String, String> {
    let rest = chapter.url.split("/novels/").nth(1).ok_or("not a NovelRest chapter URL")?;
    let (slug, number) = rest.split_once('/').ok_or("not a NovelRest chapter URL")?;
    let payload = get_json(host, &format!("{}/novels/{slug}/chapters/{}", api(), number.split('?').next().unwrap_or(number)))?;
    Ok(html::to_text(&field(&payload, "contentHtml")))
}

pub fn handle<H: Host>(host: &H, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "popular" => to_value(&books(&get_json(host, &format!("{}/novels?page=1&limit=20&sort=popular", api()))?)),
        "search" => {
            let query: String = arg(args, "query")?;
            if query.trim().is_empty() {
                return Ok(json!([]));
            }
            to_value(&books(&get_json(host, &format!("{}/novels?q={}&page=1&limit=20", api(), url_encode(query.trim())))?))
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

    fn host() -> MockHost {
        let mut h = MockHost::default();
        let api = api();
        h.http.insert(format!("{api}/novels?page=1&limit=20&sort=popular"), include_str!("../../fixtures/nr_pop.json").into());
        h.http.insert(format!("{api}/novels/a-regressor-s-tale-of-cultivation"), include_str!("../../fixtures/nr_novel.json").into());
        h.http.insert(format!("{api}/novels/a-regressor-s-tale-of-cultivation/chapters/1"), include_str!("../../fixtures/nr_ch.json").into());
        h.http.insert(format!("{api}/novels?q=regressor&page=1&limit=20"), include_str!("../../fixtures/nr_pop.json").into());
        h
    }

    fn call(h: &MockHost, req: Value) -> Value {
        serde_json::from_str(&dispatch(h, handle, req.to_string().as_bytes())).unwrap()
    }

    #[test]
    fn full_flow_on_real_responses() {
        let h = host();
        let popular = call(&h, json!({"fn": "popular", "args": {}}));
        let book = popular["ok"][1].clone();
        assert_eq!(book["title"], "A Regressor's Tale of Cultivation");
        assert_eq!(book["id"], "a-regressor-s-tale-of-cultivation");
        assert_eq!(book["author"], "Tremendous");

        assert_eq!(call(&h, json!({"fn": "search", "args": {"query": "regressor"}}))["ok"][1]["id"], book["id"]);
        assert_eq!(call(&h, json!({"fn": "search", "args": {"query": "  "}}))["ok"], json!([]));

        let chapters = call(&h, json!({"fn": "chapters", "args": {"book": book}}));
        let first = chapters["ok"][0].clone();
        assert_eq!(first["title"], "Information");
        assert_eq!(first["url"], "https://novelrest.vercel.app/novels/a-regressor-s-tale-of-cultivation/1");

        let text = call(&h, json!({"fn": "chapter_text", "args": {"book": book, "chapter": first}}));
        let text = text["ok"].as_str().unwrap();
        assert!(text.starts_with("Table of Contents URL: https://freewebnovel.com/novel/a-regressors-tale-of-cultivation\n\nOn the way to a company workshop"), "{text}");
        assert!(text.ends_with("Until I regressed."));
    }

    #[test]
    fn errors_are_envelopes() {
        let h = MockHost::default();
        let r = call(&h, json!({"fn": "popular", "args": {}}));
        assert!(r["err"].as_str().unwrap().contains("HTTP 404"));
        assert!(call(&h, json!({"fn": "nope", "args": {}}))["err"].is_string());
    }
}
