//! TTS pronunciation fixes: a built-in pack (xianxia/pinyin terms, abbreviations)
//! plus a per-book dictionary kept in plugin storage under `pron:<bookId>`
//! (and a global one under `pron:*`). Book entries override global ones, which
//! override the built-ins.
//!
//! Extra entry point `set_rules` `{bookId|null, rules}` stores a dictionary
//! (`{"Xiao Yan":"Shyow Yen"}` or `[{"from":[..],"to":".."}]`).

use skald_sdk::{json, skald_plugin, terms, Host, Value};
use terms::Rule;

const BUILTIN: &[(&str, &str)] = &[
    ("Mr.", "Mister"), ("Mrs.", "Missus"), ("Dr.", "Doctor"), ("vs.", "versus"), ("Xianxia", "Shyen-shyah"),
    ("Xian", "Shyen"), ("Xiao", "Shyow"), ("Xuan", "Shwen"), ("Qing", "Ching"), ("Qin", "Chin"),
    ("Qi", "Chee"), ("Zhang", "Jahng"), ("Zhao", "Jow"), ("Zhou", "Joe"), ("Zhu", "Joo"),
    ("Zhen", "Jun"), ("Jiang", "Jyahng"), ("Daoist", "Dowist"), ("Dao", "Dow"), ("Yue", "Yweh"),
];

fn builtin() -> Vec<Rule> {
    BUILTIN.iter().map(|(f, t)| Rule { from: vec![f.to_string()], to: t.to_string() }).collect()
}

fn keys(book_id: Option<i64>) -> Vec<String> {
    let mut k = vec!["pron:*".to_string()];
    k.extend(book_id.map(|b| format!("pron:{b}")));
    k
}

pub fn handle<H: Host>(host: &H, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "filter" => {
            let text = args["text"].as_str().ok_or("filter needs args.text")?;
            let mut rules = builtin();
            // User rules go first so they win over built-ins at equal length.
            let mut user = terms::load_rules(host, &keys(args["bookId"].as_i64()));
            user.extend(rules);
            rules = user;
            Ok(json!(terms::replace_terms(text, &rules, false)))
        }
        "set_rules" => {
            let key = match args["bookId"].as_i64() {
                Some(b) => format!("pron:{b}"),
                None => "pron:*".to_string(),
            };
            terms::store_rules(host, &key, &args["rules"])
        }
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
    fn builtin_and_per_book_dictionary() {
        let h = MockHost::default();
        let text = "Dr. Xiao Yan drew Qi from the Daoist's scroll; Qiang watched. Xiao Yan smiled.";
        let r = call(&h, json!({"fn": "filter", "args": {"text": text, "bookId": 7, "chapter": 0}}));
        assert_eq!(r["ok"], "Doctor Shyow Yan drew Chee from the Dowist's scroll; Qiang watched. Shyow Yan smiled.");

        // Per-book override: a whole-name entry beats the built-in Xiao; another book is unaffected.
        let set = call(&h, json!({"fn": "set_rules", "args": {"bookId": 7, "rules": {"Xiao Yan": "Shyow Yen", "Qiang": "Chyahng"}}}));
        assert_eq!(set["ok"]["stored"], 2);
        let r = call(&h, json!({"fn": "filter", "args": {"text": text, "bookId": 7, "chapter": 1}}));
        assert_eq!(r["ok"], "Doctor Shyow Yen drew Chee from the Dowist's scroll; Chyahng watched. Shyow Yen smiled.");
        let other = call(&h, json!({"fn": "filter", "args": {"text": "Qiang", "bookId": 8, "chapter": 0}}));
        assert_eq!(other["ok"], "Qiang");
    }

    #[test]
    fn bad_rules_rejected() {
        let h = MockHost::default();
        assert!(call(&h, json!({"fn": "set_rules", "args": {"bookId": 1, "rules": 5}}))["err"].is_string());
    }
}
