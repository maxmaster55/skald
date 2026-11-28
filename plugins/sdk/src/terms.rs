//! Whole-word dictionary replacement shared by the glossary and pronunciation filters.

#[derive(Debug, Clone, serde::Deserialize)]
pub struct Rule {
    /// Variants to look for (e.g. every spelling a translator used).
    pub from: Vec<String>,
    pub to: String,
}

fn eq_char(a: char, b: char, ci: bool) -> bool {
    a == b || (ci && a.to_lowercase().eq(b.to_lowercase()))
}

fn is_word(c: char) -> bool {
    c.is_alphanumeric() || c == '_'
}

/// Replaces every whole-word occurrence of each rule's variants. Longest
/// variant wins at a given position and replaced text is never re-scanned.
/// Word boundaries are only enforced where the variant itself starts/ends with
/// an ASCII alphanumeric, so CJK terms still match inside running text.
pub fn replace_terms(text: &str, rules: &[Rule], case_insensitive: bool) -> String {
    let mut pairs: Vec<(Vec<char>, &str)> = rules
        .iter()
        .flat_map(|r| r.from.iter().filter(|f| !f.is_empty()).map(move |f| (f.chars().collect(), r.to.as_str())))
        .collect();
    pairs.sort_by_key(|(f, _)| std::cmp::Reverse(f.len()));

    // Cheap pre-filter: only positions starting with some rule's first char can match.
    let mut starts = [false; 128];
    let mut non_ascii_start = false;
    for (f, _) in &pairs {
        for c in [f[0], f[0].to_ascii_lowercase(), f[0].to_ascii_uppercase()] {
            match c.is_ascii() {
                true => starts[c as usize] = true,
                false => non_ascii_start = true,
            }
        }
    }
    let can_start = |c: char| if c.is_ascii() { starts[c as usize] } else { non_ascii_start };

    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len());
    let mut i = 0;
    let firsts: Vec<char> = pairs.iter().map(|(f, _)| f[0]).collect();
    'outer: while i < chars.len() {
        if !case_insensitive && !firsts.contains(&chars[i]) {
            out.push(chars[i]);
            i += 1;
            continue;
        }
        if !can_start(chars[i]) {
            out.push(chars[i]);
            i += 1;
            continue;
        }
        let left_ok = i == 0 || !is_word(chars[i - 1]);
        for (from, to) in &pairs {
            let end = i + from.len();
            if end > chars.len() {
                continue;
            }
            if !chars[i..end].iter().zip(from).all(|(a, b)| eq_char(*a, *b, case_insensitive)) {
                continue;
            }
            let need_left = from[0].is_ascii_alphanumeric();
            let need_right = from[from.len() - 1].is_ascii_alphanumeric();
            if (need_left && !left_ok) || (need_right && end < chars.len() && is_word(chars[end])) {
                continue;
            }
            out.push_str(to);
            i = end;
            continue 'outer;
        }
        out.push(chars[i]);
        i += 1;
    }
    out
}

/// Parses rules from JSON: either `[{"from":[..],"to":".."}]` or a plain
/// `{"variant":"replacement"}` map.
pub fn parse_rules(json: &str) -> Result<Vec<Rule>, String> {
    let v: serde_json::Value = serde_json::from_str(json).map_err(|e| format!("rules are not valid JSON: {e}"))?;
    match v {
        serde_json::Value::Object(map) => map
            .into_iter()
            .map(|(k, to)| Ok(Rule { from: vec![k], to: to.as_str().ok_or("rule replacement must be a string")?.to_string() }))
            .collect(),
        other => serde_json::from_value(other).map_err(|e| format!("bad rules: {e}")),
    }
}

/// Loads the rules stored under each kv key (missing/invalid entries are skipped
/// with a warning log), concatenated in order — later keys override earlier
/// ones because they are checked first by being prepended.
pub fn load_rules<H: crate::Host>(host: &H, keys: &[String]) -> Vec<Rule> {
    let mut all = Vec::new();
    for key in keys {
        match host.kv_get(key) {
            Ok(Some(raw)) => match parse_rules(&raw) {
                Ok(mut rules) => {
                    rules.extend(all);
                    all = rules;
                }
                Err(e) => host.log(2, &format!("ignoring {key}: {e}")),
            },
            Ok(None) => {}
            Err(e) => host.log(2, &format!("kv_get {key}: {e}")),
        }
    }
    all
}

/// Validates and stores rules for `set_rules` entry points.
pub fn store_rules<H: crate::Host>(host: &H, key: &str, rules: &serde_json::Value) -> Result<serde_json::Value, String> {
    let raw = rules.to_string();
    let n = parse_rules(&raw)?.len();
    host.kv_put(key, if n == 0 { None } else { Some(&raw) })?;
    Ok(serde_json::json!({ "stored": n }))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rule(from: &[&str], to: &str) -> Rule {
        Rule { from: from.iter().map(|s| s.to_string()).collect(), to: to.into() }
    }

    #[test]
    fn whole_words_only_longest_first() {
        let r = [rule(&["Lin"], "Lynn"), rule(&["Lin Feng", "Lynn Fung"], "Lin Feng")];
        assert_eq!(replace_terms("Lynn Fung met Lin. Linden stayed. Lin Feng's sword", &r, false),
                   "Lin Feng met Lynn. Linden stayed. Lin Feng's sword");
    }

    #[test]
    fn case_insensitive_and_cjk() {
        let r = [rule(&["xiao yan"], "Shyow Yen"), rule(&["云"], "Yun")];
        assert_eq!(replace_terms("XIAO YAN saw 云山", &r, true), "Shyow Yen saw Yun山");
    }
}
