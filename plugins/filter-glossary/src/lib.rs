//! Consistent character names across a web novel.
//!
//! Two layers:
//! 1. an explicit per-book glossary in storage (`gloss:<bookId>`), set via `set_rules`;
//! 2. automatic unification: multi-word names that differ only in spacing /
//!    hyphenation / camel-casing (`Lin Feng`, `Lin-Feng`, `LinFeng`) are rewritten
//!    to one canonical spelling. The canonical form is remembered per book
//!    (`canon:<bookId>`) so later chapters stay consistent with earlier ones.

use skald_sdk::{json, skald_plugin, terms, Host, Value};
use std::collections::{BTreeMap, HashMap};

struct Span {
    start: usize,
    end: usize,
    key: String,
}

fn is_cap_word(w: &str) -> bool {
    w.chars().next().map_or(false, char::is_uppercase)
}

/// Finds candidate names: runs of capitalised words (single-space separated),
/// plus single hyphenated/camel-cased tokens. Offsets are byte offsets.
fn spans(text: &str) -> Vec<Span> {
    let mut words: Vec<(usize, usize)> = Vec::new(); // (start,end) of alphabetic-with-inner-hyphen tokens
    let mut start = None;
    for (i, c) in text.char_indices().chain(std::iter::once((text.len(), ' '))) {
        let wordish = c.is_alphabetic() || (c == '-' && start.is_some());
        match (wordish, start) {
            (true, None) => start = Some(i),
            (false, Some(s)) => {
                let mut e = i;
                while text[s..e].ends_with('-') {
                    e -= 1;
                }
                words.push((s, e));
                start = None;
            }
            _ => {}
        }
    }
    let mut out = Vec::new();
    let mut i = 0;
    while i < words.len() {
        if !is_cap_word(&text[words[i].0..words[i].1]) {
            i += 1;
            continue;
        }
        let mut j = i;
        while j + 1 < words.len()
            && words[j + 1].0 == words[j].1 + 1
            && text.as_bytes()[words[j].1] == b' '
            && is_cap_word(&text[words[j + 1].0..words[j + 1].1])
        {
            j += 1;
        }
        let mut first = i;
        while first < j && skald_sdk::story::STOPWORDS.contains(&&text[words[first].0..words[first].1]) {
            first += 1;
        }
        let (s, e) = (words[first].0, words[j].1);
        let surface = &text[s..e];
        let camel = j == first && surface.chars().skip(1).any(char::is_uppercase) && !surface.contains('-') && !surface.chars().all(char::is_uppercase);
        let hyph = surface.contains('-') && surface.split('-').all(is_cap_word);
        if j > first || camel || hyph {
            let key: String = surface.chars().filter(|c| c.is_alphabetic()).flat_map(char::to_lowercase).collect();
            if key.chars().count() >= 4 {
                out.push(Span { start: s, end: e, key });
            }
        }
        i = j + 1;
    }
    out
}

/// Prefer spaced spellings (`Lin Feng`), then the most frequent, then lexical order.
fn pick_canonical(forms: &BTreeMap<String, usize>) -> String {
    forms
        .iter()
        .max_by_key(|(form, count)| (form.contains(' '), **count, std::cmp::Reverse((*form).clone())))
        .map(|(f, _)| f.clone())
        .unwrap_or_default()
}

pub fn unify_names(text: &str, canon: &mut HashMap<String, String>) -> (String, bool) {
    let spans = spans(text);
    let mut forms: HashMap<&str, BTreeMap<String, usize>> = HashMap::new();
    for s in &spans {
        *forms.entry(&s.key).or_default().entry(text[s.start..s.end].to_string()).or_default() += 1;
    }
    let mut changed_canon = false;
    let mut chosen: HashMap<&str, String> = HashMap::new();
    for (key, f) in &forms {
        let c = match canon.get(*key) {
            Some(c) => c.clone(),
            None => {
                let c = pick_canonical(f);
                // Remember only names that actually appeared in several spellings,
                // keeping the stored map small.
                if f.len() > 1 {
                    canon.insert(key.to_string(), c.clone());
                    changed_canon = true;
                }
                c
            }
        };
        chosen.insert(key, c);
    }
    let mut out = String::with_capacity(text.len());
    let mut at = 0;
    for s in &spans {
        out.push_str(&text[at..s.start]);
        out.push_str(&chosen[s.key.as_str()]);
        at = s.end;
    }
    out.push_str(&text[at..]);
    (out, changed_canon)
}

pub fn handle<H: Host>(host: &H, name: &str, args: &Value) -> Result<Value, String> {
    let book = args["bookId"].as_i64();
    match name {
        "filter" => {
            let text = args["text"].as_str().ok_or("filter needs args.text")?;
            let book = book.ok_or("filter needs args.bookId")?;
            let canon_key = format!("canon:{book}");
            let mut canon: HashMap<String, String> =
                host.kv_get(&canon_key)?.and_then(|raw| serde_json::from_str(&raw).ok()).unwrap_or_default();
            let (unified, changed) = unify_names(text, &mut canon);
            if changed {
                host.kv_put(&canon_key, Some(&serde_json::to_string(&canon).map_err(|e| e.to_string())?))?;
            }
            let rules = terms::load_rules(host, &[format!("gloss:{book}")]);
            Ok(json!(terms::replace_terms(&unified, &rules, false)))
        }
        "set_rules" => terms::store_rules(host, &format!("gloss:{}", book.ok_or("set_rules needs bookId")?), &args["rules"]),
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

    const CH1: &str = "Lin Feng drew his sword. \"Lin-Feng, wait!\" cried Su Qing. Lin Feng's eyes narrowed; LinFeng knew Su Qing was right. Su-Qing smiled.";

    #[test]
    fn unifies_variants_and_remembers_across_chapters() {
        let h = MockHost::default();
        let r = call(&h, json!({"fn": "filter", "args": {"text": CH1, "bookId": 3, "chapter": 0}}));
        assert_eq!(
            r["ok"],
            "Lin Feng drew his sword. \"Lin Feng, wait!\" cried Su Qing. Lin Feng's eyes narrowed; Lin Feng knew Su Qing was right. Su Qing smiled."
        );
        // Chapter 2 only has the hyphen form; it follows the spelling decided in chapter 1.
        let r = call(&h, json!({"fn": "filter", "args": {"text": "Then Lin-Feng left.", "bookId": 3, "chapter": 1}}));
        assert_eq!(r["ok"], "Then Lin Feng left.");
        // Another book is independent.
        let r = call(&h, json!({"fn": "filter", "args": {"text": "Then Lin-Feng left.", "bookId": 4, "chapter": 0}}));
        assert_eq!(r["ok"], "Then Lin-Feng left.");
    }

    #[test]
    fn explicit_glossary() {
        let h = MockHost::default();
        call(&h, json!({"fn": "set_rules", "args": {"bookId": 3, "rules": [{"from": ["Rin Fong", "Lin Fung"], "to": "Lin Feng"}]}}));
        let r = call(&h, json!({"fn": "filter", "args": {"text": "Rin Fong and Lin Fung met Lin Feng.", "bookId": 3, "chapter": 0}}));
        assert_eq!(r["ok"], "Lin Feng and Lin Feng met Lin Feng.");
    }

    #[test]
    fn leaves_ordinary_prose_alone() {
        let fx: Value = serde_json::from_str(include_str!("../../fixtures/nb_text.json")).unwrap();
        let body = skald_sdk::html::to_text(fx["data"]["chapter"]["content"].as_str().unwrap());
        let h = MockHost::default();
        let r = call(&h, json!({"fn": "filter", "args": {"text": body, "bookId": 1, "chapter": 0}}));
        assert_eq!(r["ok"].as_str().unwrap(), body);
    }
}
