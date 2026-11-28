//! Lightweight story analysis shared by the widgets: sentence splitting,
//! proper-name extraction and extractive summarising. Heuristic by design —
//! no language model, no dictionary beyond a few hundred bytes of stopwords.

use std::collections::{HashMap, HashSet};

/// Capitalised only because they start a sentence; never part of a name.
pub const STOPWORDS: &[&str] = &[
    "The", "Then", "And", "But", "When", "As", "After", "Before", "If", "He", "She", "They", "It", "We", "You", "I", "A", "An",
    "This", "That", "While", "Even", "Just", "So", "Now", "With", "At", "In", "On", "For", "From", "Of", "To", "By", "Suddenly",
    "However", "Still", "Once", "Her", "His", "Their", "Our", "My", "Your", "Its", "Yet", "Or", "Not", "No", "What", "Why", "How",
    "Who", "Where", "There", "Here", "These", "Those", "Some", "All", "Every", "Each", "Chapter", "Yes", "Oh", "Well", "Perhaps",
    "Maybe", "Today", "Tomorrow", "Yesterday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
    "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    "Mr", "Mrs", "Ms", "Dr", "Is", "Was", "Are", "Were", "Do", "Did", "Does", "Can", "Could", "Would", "Should", "Will", "Let",
    "According", "Hence", "Because", "Although", "Though", "Since", "Therefore", "Moreover", "Besides", "Instead", "Otherwise",
    "Meanwhile", "Finally", "Eventually", "Anyway", "Also", "Both", "Another", "Many", "Most", "More", "Such", "Only", "Until",
    "Unless", "Whether", "Whenever", "Nothing", "Everyone", "Someone", "Everything", "Something", "Please", "Thank", "Thanks", "Sorry", "Come", "Go", "Look", "See", "Listen", "Wait", "Stop", "Be", "Have", "Had", "Has",
];

/// Splits prose into sentences on `.`, `!`, `?` followed by whitespace, and on line breaks.
pub fn sentences(text: &str) -> Vec<&str> {
    let mut out = Vec::new();
    let mut start = 0;
    let bytes = text.as_bytes();
    let mut iter = text.char_indices().peekable();
    while let Some((i, c)) = iter.next() {
        let boundary = c == '\n'
            || (matches!(c, '.' | '!' | '?' | '…') && iter.peek().map_or(true, |(_, n)| n.is_whitespace() || matches!(n, '"' | '”' | '’' | '\'')));
        if boundary {
            let mut end = i + c.len_utf8();
            // swallow closing quotes that belong to this sentence
            while let Some(&(j, n)) = iter.peek() {
                if matches!(n, '"' | '”' | '’' | '\'' | '.' | '!' | '?') {
                    end = j + n.len_utf8();
                    iter.next();
                } else {
                    break;
                }
            }
            let s = text[start..end].trim();
            if !s.is_empty() {
                out.push(s);
            }
            start = end;
        }
    }
    let _ = bytes;
    let tail = text[start..].trim();
    if !tail.is_empty() {
        out.push(tail);
    }
    out
}

/// `(byte_start, byte_end)` of each word; letters plus inner `'`/`’`/`-`.
fn words(s: &str) -> Vec<(usize, usize)> {
    let chars: Vec<(usize, char)> = s.char_indices().collect();
    let mut out = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        if !chars[i].1.is_alphabetic() {
            i += 1;
            continue;
        }
        let mut j = i;
        while j + 1 < chars.len() && (chars[j + 1].1.is_alphabetic() || (matches!(chars[j + 1].1, '\'' | '’' | '-') && chars.get(j + 2).map_or(false, |c| c.1.is_alphabetic()))) {
            j += 1;
        }
        let (s0, e0) = (chars[i].0, chars[j].0 + chars[j].1.len_utf8());
        out.push((s0, e0));
        i = j + 1;
    }
    out
}

/// A word with a trailing possessive `'s` removed.
fn strip_possessive(w: &str) -> &str {
    w.strip_suffix("'s").or_else(|| w.strip_suffix("’s")).unwrap_or(w)
}

fn is_cap(w: &str) -> bool {
    w.chars().next().map_or(false, char::is_uppercase) && w.chars().any(char::is_lowercase)
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct NameInfo {
    pub count: usize,
    /// First sentence the name appears in (trimmed to 160 chars).
    pub snippet: String,
    /// Short description picked up from patterns like "Name, the old swordsman,".
    pub role: Option<String>,
}

fn clip(s: &str, max: usize) -> String {
    if s.chars().count() <= max {
        s.to_string()
    } else {
        format!("{}…", s.chars().take(max).collect::<String>().trim_end())
    }
}

fn role_after(sentence: &str, name_end: usize) -> Option<String> {
    let rest = &sentence[name_end..];
    // Appositives only: "Ning Yao, the sword cultivator from the north, arrived."
    for lead in [", the ", ", a ", ", an "] {
        if let Some(tail) = rest.strip_prefix(lead) {
            let (phrase, terminated) = match tail.find(|c| matches!(c, ',' | '.' | ';' | '!' | '?' | '"' | '”')) {
                Some(i) => (&tail[..i], tail[i..].starts_with(',')),
                None => (tail, false),
            };
            let words: Vec<&str> = phrase.split_whitespace().collect();
            if terminated && (1..=6).contains(&words.len()) && !words[0].chars().next().map_or(false, char::is_uppercase) {
                let article = if lead.trim() == ", the" { "the" } else { "a" };
                return Some(format!("{article} {}", words.join(" ")));
            }
        }
    }
    None
}

/// Proper names in `text`: runs of capitalised words, ignoring words that are
/// capitalised only because they open a sentence (stopwords, or words that also
/// occur in lowercase somewhere in the text).
pub fn names(text: &str) -> HashMap<String, NameInfo> {
    let lowercase: HashSet<String> = text
        .split(|c: char| !(c.is_alphabetic() || c == '\'' || c == '’'))
        .filter(|w| w.chars().next().map_or(false, char::is_lowercase))
        .map(str::to_string)
        .collect();
    let mut out: HashMap<String, NameInfo> = HashMap::new();
    for sentence in sentences(text) {
        let ws = words(sentence);
        let mut i = 0;
        while i < ws.len() {
            let w = strip_possessive(&sentence[ws[i].0..ws[i].1]);
            if !is_cap(w) {
                i += 1;
                continue;
            }
            let mut j = i;
            while j + 1 < ws.len() && &sentence[ws[j].1..ws[j + 1].0] == " " && is_cap(strip_possessive(&sentence[ws[j + 1].0..ws[j + 1].1])) && !sentence[ws[j].0..ws[j].1].ends_with("'s") {
                j += 1;
            }
            let mut first = i;
            while first <= j {
                let t = strip_possessive(&sentence[ws[first].0..ws[first].1]);
                let contraction = t.starts_with("I'") || t.starts_with("I’");
                let common_word = (first == 0 || first == j && j == i) && lowercase.contains(&t.to_lowercase());
                let weak = STOPWORDS.contains(&t) || contraction || common_word;
                if weak { first += 1 } else { break }
            }
            if first <= j {
                let start = ws[first].0;
                let end = ws[j].0 + strip_possessive(&sentence[ws[j].0..ws[j].1]).len();
                let name = sentence[start..end].to_string();
                let entry = out.entry(name).or_default();
                entry.count += 1;
                if entry.snippet.is_empty() {
                    entry.snippet = clip(sentence, 160);
                }
                if entry.role.is_none() {
                    entry.role = role_after(sentence, end);
                }
            }
            i = j + 1;
        }
    }
    out
}

/// Extractive summary: the `n` highest-scoring sentences (by content-word
/// frequency, mildly favouring early sentences), returned in reading order.
pub fn summarize(text: &str, n: usize) -> Vec<String> {
    let sents = sentences(text);
    let norm = |w: &str| w.to_lowercase();
    let stop: HashSet<String> = STOPWORDS.iter().map(|w| w.to_lowercase()).collect();
    let mut freq: HashMap<String, f64> = HashMap::new();
    for s in &sents {
        for (a, b) in words(s) {
            let w = norm(&s[a..b]);
            if w.chars().count() > 3 && !stop.contains(&w) {
                *freq.entry(w).or_default() += 1.0;
            }
        }
    }
    let mut scored: Vec<(usize, f64)> = sents
        .iter()
        .enumerate()
        .filter(|(_, s)| (40..=260).contains(&s.chars().count()) && !s.starts_with('"') && !s.starts_with('“'))
        .map(|(i, s)| {
            let ws = words(s);
            let sum: f64 = ws.iter().map(|&(a, b)| freq.get(&norm(&s[a..b])).copied().unwrap_or(0.0)).sum();
            (i, sum / (ws.len().max(1) as f64).sqrt() * (1.0 + 0.2 * (1.0 - i as f64 / sents.len().max(1) as f64)))
        })
        .collect();
    scored.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal).then(a.0.cmp(&b.0)));
    let mut picked: Vec<usize> = scored.into_iter().take(n).map(|(i, _)| i).collect();
    picked.sort_unstable();
    picked.into_iter().map(|i| sents[i].to_string()).collect()
}

/// Number of whitespace-separated words.
pub fn word_count(text: &str) -> usize {
    text.split_whitespace().count()
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = "The young boy's name was Chen Ping'an, and both his parents had passed away early. Chen Ping'an lived in Clay Vase Alley. Then Ning Yao, the sword cultivator from the north, arrived. Ning Yao smiled at Chen Ping'an. \"Wait,\" said Ning Yao. He waited.";

    #[test]
    fn extracts_names_roles_and_ignores_sentence_openers() {
        let n = names(SAMPLE);
        assert_eq!(n["Chen Ping'an"].count, 3);
        assert_eq!(n["Ning Yao"].count, 3);
        assert_eq!(n["Ning Yao"].role.as_deref(), Some("the sword cultivator from the north"));
        assert_eq!(n["Chen Ping'an"].role, None, "\"was Chen\" is not an appositive");
        assert!(n["Clay Vase Alley"].count == 1);
        for bad in ["The", "Then", "He", "Wait"] {
            assert!(!n.contains_key(bad), "{bad}");
        }
    }

    #[test]
    fn sentence_split_keeps_quotes() {
        assert_eq!(sentences("\"Go!\" he said. Fine.\nNext"), vec!["\"Go!\"", "he said.", "Fine.", "Next"]);
    }
}
