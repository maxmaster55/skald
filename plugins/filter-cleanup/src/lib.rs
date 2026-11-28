//! MTL / web-novel cleanup: removes ads and site watermarks, zero-width junk,
//! and repairs broken spacing. Stateless; needs no permissions.

use skald_sdk::{json, skald_plugin, text, Host, Value};

pub fn handle<H: Host>(_host: &H, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "filter" => Ok(json!(text::clean(args["text"].as_str().ok_or("filter needs args.text")?))),
        other => Err(format!("unknown fn {other}")),
    }
}

skald_plugin!(handle);

#[cfg(test)]
mod tests {
    use super::*;
    use skald_sdk::{abi::dispatch, mock::MockHost};

    const RAW: &str = "Chapter 1: Jingzhe\n\nRead latest chapters at NovelFull.com\n\nThe second day of the second month on the lunar calendar was said to be the day that the dragon raised its head.He was a  thin boy , lonesome and quiet…\n\nTranslator: Atlas  Studios   Editor: Great Lord\n\nHe chanted the mantra:\"leaving no place for snakes\".\u{200B}Then he slept.\n\n[Ads]\n\nIf you find any errors ( broken links, non-standard content, etc.. ), Please let us know < report chapter > so we can fix it as soon as possible.\n\nFind authorized novels in Webnovel, faster updates, better experience, Please click www.webnovel.com for visiting.\n\nThe end.\n";

    #[test]
    fn cleans_real_style_chapter() {
        let out = text::clean(RAW);
        assert_eq!(
            out,
            "Chapter 1: Jingzhe\n\nThe second day of the second month on the lunar calendar was said to be the day that the dragon raised its head. He was a thin boy, lonesome and quiet...\n\nHe chanted the mantra:\"leaving no place for snakes\".Then he slept.\n\nThe end."
        );
    }

    #[test]
    fn real_chapter_fixture_survives_untouched_in_content() {
        let fx: Value = serde_json::from_str(include_str!("../../fixtures/nb_text.json")).unwrap();
        let body = skald_sdk::html::to_text(fx["data"]["chapter"]["content"].as_str().unwrap());
        let cleaned = text::clean(&body);
        assert!(cleaned.contains("The young boy's name was Chen Ping'an"));
        assert!(cleaned.split_whitespace().count() * 100 >= body.split_whitespace().count() * 98, "cleanup must not eat real prose");
    }

    #[test]
    fn envelope() {
        let h = MockHost::default();
        let r: Value = serde_json::from_str(&dispatch(&h, handle, br#"{"fn":"filter","args":{"text":"a ,b","bookId":1,"chapter":0}}"#)).unwrap();
        assert_eq!(r["ok"], "a, b");
    }
}
