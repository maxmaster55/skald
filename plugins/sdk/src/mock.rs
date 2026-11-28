//! In-memory [`Host`] for native tests: canned HTTP responses, a real kv map
//! and a fake library of books.

use crate::abi::Host;
use serde_json::Value;
use std::cell::RefCell;
use std::collections::HashMap;

#[derive(Default)]
pub struct MockHost {
    /// url → body. A request for an unknown URL is an error.
    pub http: HashMap<String, String>,
    pub kv: RefCell<HashMap<String, String>>,
    /// book id → (title, chapter titles, chapter texts).
    pub books: HashMap<i64, (String, Vec<String>, Vec<String>)>,
    pub requested: RefCell<Vec<String>>,
}

impl Host for MockHost {
    fn log(&self, _level: i32, _msg: &str) {}

    fn http_get(&self, url: &str, _headers: &[(&str, &str)]) -> Result<String, String> {
        self.requested.borrow_mut().push(url.to_string());
        self.http.get(url).cloned().ok_or_else(|| format!("HTTP 404 for {url}"))
    }

    fn kv_get(&self, key: &str) -> Result<Option<String>, String> {
        Ok(self.kv.borrow().get(key).cloned())
    }

    fn kv_put(&self, key: &str, value: Option<&str>) -> Result<(), String> {
        let mut kv = self.kv.borrow_mut();
        match value {
            Some(v) => kv.insert(key.to_string(), v.to_string()),
            None => kv.remove(key),
        };
        Ok(())
    }

    fn book_info(&self, book_id: i64) -> Result<Value, String> {
        let (title, chapters, _) = self.books.get(&book_id).ok_or("unknown book")?;
        Ok(serde_json::json!({
            "id": book_id, "title": title, "author": "",
            "chapters": chapters.iter().enumerate().map(|(i, t)| serde_json::json!({"index": i, "title": t})).collect::<Vec<_>>(),
        }))
    }

    fn chapter_text(&self, book_id: i64, chapter: i64) -> Result<String, String> {
        let (_, _, texts) = self.books.get(&book_id).ok_or("unknown book")?;
        texts.get(chapter as usize).cloned().ok_or_else(|| "unknown chapter".to_string())
    }
}

impl MockHost {
    /// Registers a book from a fixture `[{"title","content"(html)}]` as chapters in order.
    pub fn add_fixture_book(&mut self, id: i64, title: &str, fixture: &str) {
        let items: Vec<Value> = serde_json::from_str(fixture).expect("fixture is a JSON array");
        let titles = items.iter().map(|c| c["title"].as_str().unwrap_or_default().to_string()).collect();
        let texts = items.iter().map(|c| crate::html::to_text(c["content"].as_str().unwrap_or_default())).collect();
        self.books.insert(id, (title.to_string(), titles, texts));
    }
}
