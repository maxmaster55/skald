//! End-to-end: the real `.wasm` files, real sample text, mock host.

use plugin_runner::invoke;
use serde_json::{json, Value};
use skald_sdk::mock::MockHost;

fn ok(o: &plugin_runner::Outcome) -> &Value {
    assert!(o.response["err"].is_null(), "plugin error: {}", o.response);
    &o.response["ok"]
}

fn book_host() -> MockHost {
    let mut h = MockHost::default();
    h.add_fixture_book(1, "Unsheathed", include_str!("../../fixtures/unsheathed_ch1-4.json"));
    h
}

#[test]
fn cleanup_filter_removes_real_watermark() {
    let text = "leaving Chen Ping'an to look on with furrowed brows.𝚋𝚎ｄｎｏ𝚟𝚎𝚕．𝚌ｏｍ\n\nRead latest chapters at NovelFull.com\n\nHe left.The  end ,really.";
    let o = invoke("filter-cleanup", &MockHost::default(), &json!({"fn": "filter", "args": {"text": text, "bookId": 1, "chapter": 0}}));
    assert_eq!(ok(&o), "leaving Chen Ping'an to look on with furrowed brows.\n\nHe left. The end, really.");
    assert!(o.imports.is_empty(), "cleanup needs no host imports: {:?}", o.imports);
}

#[test]
fn glossary_and_pronounce_use_storage() {
    let h = MockHost::default();
    let o = invoke("filter-glossary", &h, &json!({"fn": "filter", "args": {"text": "Lin Feng met Lin-Feng.", "bookId": 2, "chapter": 0}}));
    assert_eq!(ok(&o), "Lin Feng met Lin Feng.");
    assert!(h.kv.borrow().contains_key("canon:2"));
    let o = invoke("filter-pronounce", &h, &json!({"fn": "filter", "args": {"text": "Dr. Xiao Yan used Qi.", "bookId": 2, "chapter": 0}}));
    assert_eq!(ok(&o), "Doctor Shyow Yan used Chee.");
}

#[test]
fn novelbuddy_source_over_http_import() {
    let mut h = MockHost::default();
    h.http.insert("https://api.novelbuddy.me/titles/search?q=sword&page=1&limit=24".into(), include_str!("../../fixtures/nb_search.json").into());
    h.http.insert("https://api.novelbuddy.me/titles/yDEpRAYm/chapters".into(), include_str!("../../fixtures/nb_chapters.json").into());
    h.http.insert("https://api.novelbuddy.me/titles/yDEpRAYm/chapters/DwlogRj2".into(), include_str!("../../fixtures/nb_text.json").into());
    let found = invoke("source-novelbuddy", &h, &json!({"fn": "search", "args": {"query": "sword"}}));
    let book = ok(&found)[0].clone();
    assert_eq!(book["title"], "Unsheathed");
    let chapters = invoke("source-novelbuddy", &h, &json!({"fn": "chapters", "args": {"book": book}}));
    let first = ok(&chapters)[0].clone();
    assert_eq!(first["title"], "Chapter 1: Jingzhe");
    let text = invoke("source-novelbuddy", &h, &json!({"fn": "chapter_text", "args": {"book": book, "chapter": first}}));
    assert!(ok(&text).as_str().unwrap().contains("The young boy's name was Chen Ping'an"));
    println!("novelbuddy chapter_text fuel: {}", text.fuel_used);
}

#[test]
fn novelrest_source_over_http_import() {
    let mut h = MockHost::default();
    let api = "https://novelrest.vercel.app/api/lnreader";
    h.http.insert(format!("{api}/novels?page=1&limit=20&sort=popular"), include_str!("../../fixtures/nr_pop.json").into());
    h.http.insert(format!("{api}/novels/a-regressor-s-tale-of-cultivation"), include_str!("../../fixtures/nr_novel.json").into());
    h.http.insert(format!("{api}/novels/a-regressor-s-tale-of-cultivation/chapters/1"), include_str!("../../fixtures/nr_ch.json").into());
    let pop = invoke("source-novelrest", &h, &json!({"fn": "popular", "args": {}}));
    let book = ok(&pop)[1].clone();
    let chapters = invoke("source-novelrest", &h, &json!({"fn": "chapters", "args": {"book": book}}));
    let first = ok(&chapters)[0].clone();
    let text = invoke("source-novelrest", &h, &json!({"fn": "chapter_text", "args": {"book": book, "chapter": first}}));
    assert!(ok(&text).as_str().unwrap().ends_with("Until I regressed."));
    // A host-side HTTP failure is an `err` envelope, not a trap.
    let bad = invoke("source-novelrest", &MockHost::default(), &json!({"fn": "popular", "args": {}}));
    assert!(bad.response["err"].as_str().unwrap().contains("HTTP 404"));
}

#[test]
fn widgets_render_cards_within_fuel() {
    let h = book_host();
    let chars = invoke("widget-characters", &h, &json!({"fn": "render", "args": {"bookId": 1, "chapter": 3}}));
    assert_eq!(ok(&chars)["type"], "characters");
    assert_eq!(ok(&chars)["characters"][0]["name"], "Chen Ping'an");
    println!("characters card:\n{}", ok(&chars)["markdown"].as_str().unwrap());

    let recap = invoke("widget-recap", &h, &json!({"fn": "render", "args": {"bookId": 1, "chapter": 2}}));
    assert_eq!(ok(&recap)["type"], "recap");
    assert_eq!(ok(&recap)["chapterTitle"], "Chapter 2: Open the Door");

    let stats = invoke("widget-stats", &h, &json!({"fn": "render", "args": {"bookId": 1, "chapter": 1, "now": 20785 * 86400 + 3600}}));
    assert_eq!(ok(&stats)["type"], "stats");
    assert_eq!(ok(&stats)["streakDays"], 1);

    for (name, o, limit) in [("characters", &chars, 400_000_000u64), ("recap", &recap, 400_000_000), ("stats", &stats, 50_000_000)] {
        println!("{name}: {} fuel", o.fuel_used);
        assert!(o.fuel_used < limit / 2, "{name} uses {} of {limit} fuel", o.fuel_used);
    }
}

#[test]
fn fuel_profile_filters_on_a_real_chapter() {
    let fx: Value = serde_json::from_str(include_str!("../../fixtures/unsheathed_ch1-4.json")).unwrap();
    let text = skald_sdk::html::to_text(fx[0]["content"].as_str().unwrap());
    for name in ["filter-cleanup", "filter-glossary", "filter-pronounce"] {
        let o = invoke(name, &MockHost::default(), &json!({"fn": "filter", "args": {"text": text, "bookId": 1, "chapter": 0}}));
        println!("{name}: {} chars -> {} fuel", text.len(), o.fuel_used);
        assert!(o.fuel_used < 50_000_000, "{name} exceeds the default fuel budget");
    }
}
