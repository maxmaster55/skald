//! Skald plugin SDK: plain-Rust building blocks shared by every plugin.
//!
//! Plugin logic is written against [`Http`] and `&str` so it can be tested on
//! the host with real sample text; the ABI glue (`abi` module) is the only
//! part that talks to the Skald host.

pub mod abi;
pub mod dates;
pub mod html;
pub mod mock;
pub mod story;
pub mod terms;
pub mod text;

pub use abi::Host;
pub use serde_json::{json, Value};

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Book {
    pub id: String,
    pub title: String,
    pub url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub cover_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub author: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Chapter {
    pub index: usize,
    pub title: String,
    pub url: String,
}

/// Percent-encodes a query-string component.
pub fn url_encode(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(b as char),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// GETs `url` through the host and parses the body as JSON.
pub fn get_json<H: Host>(host: &H, url: &str) -> Result<Value, String> {
    let body = host.http_get(url, &[("Accept", "application/json")])?;
    serde_json::from_str(&body).map_err(|e| format!("invalid JSON from {url}: {e}"))
}

/// String field of a JSON object (numbers are stringified), or "".
pub fn field(v: &Value, key: &str) -> String {
    match &v[key] {
        Value::String(s) => s.clone(),
        Value::Number(n) => n.to_string(),
        _ => String::new(),
    }
}

/// Serialises `value` as a JSON `ok` payload.
pub fn to_value<T: Serialize>(value: &T) -> Result<Value, String> {
    serde_json::to_value(value).map_err(|e| e.to_string())
}

/// Reads `args[key]` as a deserialisable value.
pub fn arg<T: for<'de> Deserialize<'de>>(args: &Value, key: &str) -> Result<T, String> {
    serde_json::from_value(args[key].clone()).map_err(|e| format!("bad argument \"{key}\": {e}"))
}
