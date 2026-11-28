//! Skald ABI v1 glue (see docs/plugins.md): request/response envelopes, the
//! `skald_alloc`/`skald_invoke` exports and the host-import wrappers.
//!
//! Plugin code only sees the [`Host`] trait and a [`Handler`] function, so the
//! very same logic runs natively in tests against [`crate::mock::MockHost`].

use serde_json::{json, Value};

pub type Handler<H> = fn(&H, &str, &Value) -> Result<Value, String>;

/// Everything a plugin may ask of the host. Each method needs the matching
/// manifest permission (`http`, `storage`, `book`).
pub trait Host {
    fn log(&self, level: i32, msg: &str);
    /// `http` — GET a URL; returns the body of a 2xx response.
    fn http_get(&self, url: &str, headers: &[(&str, &str)]) -> Result<String, String>;
    /// `storage` — per-plugin key/value store.
    fn kv_get(&self, key: &str) -> Result<Option<String>, String>;
    fn kv_put(&self, key: &str, value: Option<&str>) -> Result<(), String>;
    /// `book` — `{id,title,author,chapters:[{index,title}]}`.
    fn book_info(&self, book_id: i64) -> Result<Value, String>;
    fn chapter_text(&self, book_id: i64, chapter: i64) -> Result<String, String>;
}

/// Runs one request envelope through `handler`, returning the response
/// envelope as JSON text. Never panics on malformed input.
pub fn dispatch<H: Host>(host: &H, handler: Handler<H>, request: &[u8]) -> String {
    let result = serde_json::from_slice::<Value>(request)
        .map_err(|e| format!("bad request envelope: {e}"))
        .and_then(|req| {
            let name = req["fn"].as_str().ok_or("request has no \"fn\"")?.to_string();
            handler(host, &name, &req["args"])
        });
    match result {
        Ok(v) => json!({ "ok": v }),
        Err(e) => json!({ "err": e }),
    }
    .to_string()
}

#[cfg(target_arch = "wasm32")]
mod wasm {
    use super::*;

    #[link(wasm_import_module = "skald")]
    extern "C" {
        fn log(level: i32, ptr: *const u8, len: usize);
        fn http_get(ptr: *const u8, len: usize) -> u64;
        fn kv_get(ptr: *const u8, len: usize) -> u64;
        fn kv_put(ptr: *const u8, len: usize) -> u64;
        fn book_info(ptr: *const u8, len: usize) -> u64;
        fn chapter_text(ptr: *const u8, len: usize) -> u64;
    }

    pub fn pack(s: String) -> u64 {
        let bytes = s.into_bytes().leak();
        ((bytes.as_ptr() as u64) << 32) | bytes.len() as u64
    }

    /// Calls a `(ptr,len)->packed` import with a JSON request, unwraps the envelope.
    fn call(import: unsafe extern "C" fn(*const u8, usize) -> u64, req: Value) -> Result<Value, String> {
        let body = req.to_string();
        let packed = unsafe { import(body.as_ptr(), body.len()) };
        if packed == 0 {
            return Ok(Value::Null);
        }
        let (ptr, len) = ((packed >> 32) as usize, (packed & 0xffff_ffff) as usize);
        let bytes = unsafe { std::slice::from_raw_parts(ptr as *const u8, len) };
        let mut env: Value = serde_json::from_slice(bytes).map_err(|e| e.to_string())?;
        match env.get("err").and_then(Value::as_str) {
            Some(e) => Err(e.to_string()),
            None => Ok(env["ok"].take()),
        }
    }

    pub struct WasmHost;

    impl Host for WasmHost {
        fn log(&self, level: i32, msg: &str) {
            unsafe { log(level, msg.as_ptr(), msg.len()) }
        }
        fn http_get(&self, url: &str, headers: &[(&str, &str)]) -> Result<String, String> {
            let headers: serde_json::Map<String, Value> = headers.iter().map(|(k, v)| (k.to_string(), json!(v))).collect();
            let r = call(http_get, json!({ "url": url, "headers": headers }))?;
            match r["status"].as_i64() {
                Some(200..=299) => Ok(r["body"].as_str().unwrap_or_default().to_string()),
                s => Err(format!("HTTP {} for {url}", s.unwrap_or(0))),
            }
        }
        fn kv_get(&self, key: &str) -> Result<Option<String>, String> {
            Ok(call(kv_get, json!({ "key": key }))?.as_str().map(str::to_string))
        }
        fn kv_put(&self, key: &str, value: Option<&str>) -> Result<(), String> {
            call(kv_put, json!({ "key": key, "value": value })).map(|_| ())
        }
        fn book_info(&self, book_id: i64) -> Result<Value, String> {
            call(book_info, json!({ "bookId": book_id }))
        }
        fn chapter_text(&self, book_id: i64, chapter: i64) -> Result<String, String> {
            Ok(call(chapter_text, json!({ "bookId": book_id, "chapter": chapter }))?.as_str().unwrap_or_default().to_string())
        }
    }

    pub fn alloc(len: usize) -> *mut u8 {
        let mut buf = Vec::<u8>::with_capacity(len);
        let ptr = buf.as_mut_ptr();
        std::mem::forget(buf); // the instance is discarded after each call
        ptr
    }
}

#[cfg(target_arch = "wasm32")]
#[doc(hidden)]
pub use wasm::{alloc, pack, WasmHost};

/// Exports `skald_alloc` + `skald_invoke` for a plugin whose logic is
/// `fn handle<H: Host>(&H, fn_name: &str, args: &Value) -> Result<Value, String>`.
#[macro_export]
macro_rules! skald_plugin {
    ($handler:path) => {
        #[cfg(target_arch = "wasm32")]
        #[no_mangle]
        pub extern "C" fn skald_alloc(len: usize) -> *mut u8 {
            $crate::abi::alloc(len)
        }

        #[cfg(target_arch = "wasm32")]
        #[no_mangle]
        pub unsafe extern "C" fn skald_invoke(ptr: *const u8, len: usize) -> u64 {
            let request = std::slice::from_raw_parts(ptr, len);
            let host = $crate::abi::WasmHost;
            $crate::abi::pack($crate::abi::dispatch(&host, $handler, request))
        }
    };
}
