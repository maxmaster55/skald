//! Web-novel / MTL cleanup: strips site boilerplate and repairs spacing.

/// Substrings (lowercase) that mark a whole line as advertising or a watermark.
const AD_MARKERS: &[&str] = &[
    "read latest chapters at",
    "read the latest chapters at",
    "read more chapters at",
    "visit for the best novel reading experience",
    "for the best novel reading experience",
    "if you find any errors ( broken links",
    "if you find any errors (broken links",
    "please let us know so we can fix it",
    "find authorized novels in webnovel",
    "please click www.webnovel.com",
    "support me on patreon",
    "patreon.com/",
    "ko-fi.com/",
    "translator:",
    "translated by",
    "editor:",
    "proofread by",
    "this chapter is brought to you by",
    "chapter updated by",
    "advertisement",
    "sponsored content",
    "the source of this content is",
    "stolen from",
    "if you are reading this on a site other than",
    "was originally published on",
];

/// Domains whose appearance in a short line marks it as a watermark.
const WATERMARK_DOMAINS: &[&str] = &[
    "novelfull", "freewebnovel", "lightnovelworld", "readlightnovel", "wuxiaworld", "boxnovel",
    "royalroad", "webnovel.com", "novelhall", "lnmtl", "wuxiaworld.site", "novelbuddy", "lightnovelpub",
];

fn is_ad_line(line: &str) -> bool {
    let l = line.to_lowercase();
    if l.starts_with('[') && l.ends_with(']') && ["ad", "ads", "advertisement"].contains(&l.trim_matches(&['[', ']'][..])) {
        return true;
    }
    if AD_MARKERS.iter().any(|m| l.contains(m)) && line.chars().count() < 400 {
        return true;
    }
    line.chars().count() < 120 && WATERMARK_DOMAINS.iter().any(|d| l.contains(d))
}

/// Fullwidth forms and mathematical alphanumerics: sites use them to hide
/// watermarks such as `𝚋𝚎ｄｎｏ𝚟𝚎𝚕．𝚌ｏｍ` from naive filters.
fn fold_confusable(c: char) -> Option<char> {
    let cp = c as u32;
    match cp {
        0xFF01..=0xFF5E => char::from_u32(cp - 0xFEE0),
        0x1D400..=0x1D7FF => {
            // Letters come in 26-wide styled blocks (A-Z, a-z interleaved); digits in 10-wide.
            if cp >= 0x1D7CE {
                char::from_u32('0' as u32 + (cp - 0x1D7CE) % 10)
            } else {
                let i = (cp - 0x1D400) % 52;
                char::from_u32(if i < 26 { 'A' as u32 + i } else { 'a' as u32 + i - 26 })
            }
        }
        _ => None,
    }
}

/// Removes runs of look-alike characters that spell out a web address.
fn strip_disguised_domains(line: &str) -> String {
    let mut out = String::with_capacity(line.len());
    let mut run = String::new();
    let mut folded = String::new();
    let flush = |out: &mut String, run: &mut String, folded: &mut String| {
        if run.is_empty() {
            return;
        }
        let f = folded.to_lowercase();
        let has_tld = [".com", ".net", ".org", ".cc", ".me", ".io"].iter().any(|t| f.contains(t));
        if !(has_tld && f.chars().count() >= 6) {
            out.push_str(run);
        }
        run.clear();
        folded.clear();
    };
    for c in line.chars() {
        match fold_confusable(c) {
            Some(f) => {
                run.push(c);
                folded.push(f);
            }
            None => {
                flush(&mut out, &mut run, &mut folded);
                out.push(c);
            }
        }
    }
    flush(&mut out, &mut run, &mut folded);
    out
}

fn is_zero_width(c: char) -> bool {
    matches!(c, '\u{200B}' | '\u{200C}' | '\u{200D}' | '\u{2060}' | '\u{FEFF}' | '\u{00AD}')
}

/// Fixes spacing inside one line: collapse runs of spaces, drop space before
/// closing punctuation, add the missing space after `.`/`!`/`?`/`,` that MTL
/// output often omits (`end.Next`), and normalise ellipses.
fn fix_spacing(line: &str) -> String {
    let chars: Vec<char> = line.chars().map(|c| if c == '\u{00A0}' || c == '\u{3000}' { ' ' } else { c }).collect();
    let mut out = String::with_capacity(line.len() + 8);
    for (i, &c) in chars.iter().enumerate() {
        let prev = out.chars().last();
        if c == ' ' {
            if prev.is_some() && prev != Some(' ') {
                out.push(' ');
            }
            continue;
        }
        let starts_ellipsis = c == '.' && chars.get(i + 1) == Some(&'.');
        if matches!(c, '.' | ',' | '!' | '?' | ';' | ':') && prev == Some(' ') && !starts_ellipsis {
            out.pop();
        }
        if let Some(p) = out.chars().last() {
            if matches!(p, '.' | '!' | '?' | ',' | ';') && c.is_alphabetic() && needs_space_after(&out, p, c) {
                out.push(' ');
            }
        }
        out.push(c);
    }
    out.replace("....", "...").replace(". . .", "...").replace('…', "...").trim().to_string()
}

/// True when `p` (the last char of `out`) is sentence punctuation glued to the
/// word `c` that follows it.
fn needs_space_after(out: &str, p: char, c: char) -> bool {
    if is_inside_url(out) {
        return false;
    }
    let word_before: usize = out[..out.len() - p.len_utf8()].chars().rev().take_while(|ch| ch.is_alphabetic()).count();
    match p {
        '.' => c.is_uppercase() && word_before >= 2,
        '!' | '?' => word_before >= 1 || out.ends_with("?!") || out.ends_with("!?"),
        ',' | ';' => word_before >= 1,
        _ => false,
    }
}

fn is_inside_url(s: &str) -> bool {
    s.rsplit(' ').next().map_or(false, |w| w.contains("://") || w.starts_with("www."))
}

/// Cleans a whole chapter. Paragraph structure (blank-line separated) is kept;
/// hard-wrapped lines inside a paragraph are joined.
pub fn clean(text: &str) -> String {
    let text: String = strip_disguised_domains(text).chars().filter(|c| !is_zero_width(*c)).collect();
    let text = text.replace("\r\n", "\n").replace('\r', "\n");
    let mut paras: Vec<String> = Vec::new();
    let mut cur: Vec<String> = Vec::new();
    let flush = |cur: &mut Vec<String>, paras: &mut Vec<String>| {
        if !cur.is_empty() {
            paras.push(fix_spacing(&cur.join(" ")));
            cur.clear();
        }
    };
    let lines: Vec<&str> = text.lines().collect();
    // A text where every line is its own paragraph (no blank lines) is
    // already one-paragraph-per-line; only join when blank lines exist.
    let blank_separated = lines.iter().any(|l| l.trim().is_empty());
    for line in lines {
        let t = line.trim();
        if t.is_empty() {
            flush(&mut cur, &mut paras);
        } else if is_ad_line(t) {
            if !blank_separated {
                continue;
            }
            flush(&mut cur, &mut paras);
        } else if blank_separated {
            cur.push(t.to_string());
        } else {
            paras.push(fix_spacing(t));
        }
    }
    flush(&mut cur, &mut paras);
    paras.retain(|p| !p.is_empty());
    paras.dedup();
    paras.join("\n\n")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_disguised_domain_watermark_from_real_chapter() {
        let real = "leaving Chen Ping'an to look on with furrowed brows.𝚋𝚎ｄｎｏ𝚟𝚎𝚕．𝚌ｏｍ";
        assert_eq!(clean(real), "leaving Chen Ping'an to look on with furrowed brows.");
        assert_eq!(clean("Costs ＄５ in ｆｕｌｌｗｉｄｔｈ"), "Costs ＄５ in ｆｕｌｌｗｉｄｔｈ");
    }

    #[test]
    fn spacing_repairs() {
        assert_eq!(fix_spacing("He ran.She  followed , quietly !Then stopped..."), "He ran. She followed, quietly! Then stopped...");
        assert_eq!(fix_spacing("Mr.Smith paid 1,000 gold at www.site.com/a.Bc, e.g. U.S.A rules"), "Mr. Smith paid 1,000 gold at www.site.com/a.Bc, e.g. U.S.A rules");
        assert_eq!(fix_spacing("Wait . . . what…?"), "Wait... what...?");
    }
}
