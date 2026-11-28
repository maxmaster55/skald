//! ABI v1 conformance harness: loads a built `.wasm` in the wasmi interpreter,
//! links only the host imports its manifest permits (like the app's Chicory
//! host does), runs one `skald_invoke` on a fresh instance and reports the
//! response plus the instructions it burned.

use serde_json::{json, Value};
use skald_sdk::{mock::MockHost, Host};
use std::path::PathBuf;
use wasmi::{Caller, Config, Engine, Linker, Memory, Module, Store};

/// Test-only: the closures wasmi wants are `Send + Sync`; the mock host is
/// only ever touched from the test's own thread.
struct HostPtr(*const MockHost);
unsafe impl Send for HostPtr {}
unsafe impl Sync for HostPtr {}

pub struct Outcome {
    pub response: Value,
    pub fuel_used: u64,
    pub imports: Vec<String>,
}

pub fn plugins_dir() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("..")
}

pub fn manifest(crate_dir: &str) -> Value {
    serde_json::from_slice(&std::fs::read(plugins_dir().join(crate_dir).join("plugin.json")).expect("plugin.json")).expect("valid manifest")
}

pub fn wasm_bytes(crate_dir: &str) -> Vec<u8> {
    let path = plugins_dir().join("target/wasm32-unknown-unknown/release").join(format!("{}.wasm", crate_dir.replace('-', "_")));
    std::fs::read(&path).unwrap_or_else(|e| panic!("{} missing ({e}); run scripts/build-plugins.py first", path.display()))
}

fn permission_for(import: &str) -> Option<&'static str> {
    match import {
        "log" => None,
        "http_get" => Some("http"),
        "kv_get" | "kv_put" => Some("storage"),
        "book_info" | "chapter_text" => Some("book"),
        _ => Some("<unknown>"),
    }
}

fn read(caller: &Caller<'_, HostPtr>, mem: Memory, ptr: i32, len: i32) -> Vec<u8> {
    let mut buf = vec![0u8; len as usize];
    mem.read(caller, ptr as usize, &mut buf).expect("guest memory read");
    buf
}

/// Writes `value` into guest memory via `skald_alloc`, returns the packed i64.
fn reply(caller: &mut Caller<'_, HostPtr>, value: Value) -> i64 {
    let bytes = value.to_string().into_bytes();
    let alloc = caller.get_export("skald_alloc").and_then(|e| e.into_func()).expect("skald_alloc").typed::<i32, i32>(&mut *caller).expect("alloc sig");
    let ptr = alloc.call(&mut *caller, bytes.len() as i32).expect("alloc");
    let mem = caller.get_export("memory").and_then(|e| e.into_memory()).expect("memory");
    mem.write(&mut *caller, ptr as usize, &bytes).expect("guest memory write");
    ((ptr as u32 as i64) << 32) | bytes.len() as i64
}

fn envelope<T: Into<Value>>(r: Result<T, String>) -> Value {
    match r {
        Ok(v) => json!({ "ok": v.into() }),
        Err(e) => json!({ "err": e }),
    }
}

/// Runs `request` against the plugin, with host calls served by `host`.
pub fn invoke(crate_dir: &str, host: &MockHost, request: &Value) -> Outcome {
    let manifest = manifest(crate_dir);
    let granted: Vec<&str> = manifest["permissions"].as_array().map(|a| a.iter().filter_map(Value::as_str).collect()).unwrap_or_default();
    let fuel = manifest["limits"]["fuel"].as_u64().unwrap_or(50_000_000);

    let mut config = Config::default();
    config.consume_fuel(true);
    let engine = Engine::new(&config);
    let module = Module::new(&engine, &wasm_bytes(crate_dir)[..]).expect("valid wasm");

    let mut imports = Vec::new();
    for imp in module.imports() {
        assert_eq!(imp.module(), "skald", "{crate_dir}: only the skald module may be imported (got {}.{})", imp.module(), imp.name());
        let perm = permission_for(imp.name());
        assert_ne!(perm, Some("<unknown>"), "{crate_dir}: unknown import {}", imp.name());
        if let Some(p) = perm {
            assert!(granted.contains(&p), "{crate_dir}: imports {} but manifest lacks permission {p}", imp.name());
        }
        imports.push(imp.name().to_string());
    }

    let mut linker: Linker<HostPtr> = Linker::new(&engine);
    let h = |c: &Caller<'_, HostPtr>| unsafe { &*c.data().0 };
    let mem_of = |c: &mut Caller<'_, HostPtr>| c.get_export("memory").and_then(|e| e.into_memory()).expect("memory export");

    linker.func_wrap("skald", "log", |_: i32, _: i32, _: i32| {}).unwrap();
    linker
        .func_wrap("skald", "http_get", move |mut c: Caller<'_, HostPtr>, ptr: i32, len: i32| -> i64 {
            let mem = mem_of(&mut c);
            let req: Value = serde_json::from_slice(&read(&c, mem, ptr, len)).unwrap();
            let url = req["url"].as_str().unwrap().to_string();
            let r = h(&c).http_get(&url, &[]).map(|body| json!({ "status": 200, "url": url, "body": body }));
            reply(&mut c, envelope(r))
        })
        .unwrap();
    linker
        .func_wrap("skald", "kv_get", move |mut c: Caller<'_, HostPtr>, ptr: i32, len: i32| -> i64 {
            let mem = mem_of(&mut c);
            let req: Value = serde_json::from_slice(&read(&c, mem, ptr, len)).unwrap();
            let r = h(&c).kv_get(req["key"].as_str().unwrap()).map(|v| v.map_or(Value::Null, Value::from));
            reply(&mut c, envelope(r))
        })
        .unwrap();
    linker
        .func_wrap("skald", "kv_put", move |mut c: Caller<'_, HostPtr>, ptr: i32, len: i32| -> i64 {
            let mem = mem_of(&mut c);
            let req: Value = serde_json::from_slice(&read(&c, mem, ptr, len)).unwrap();
            let r = h(&c).kv_put(req["key"].as_str().unwrap(), req["value"].as_str()).map(|_| Value::Null);
            reply(&mut c, envelope(r))
        })
        .unwrap();
    linker
        .func_wrap("skald", "book_info", move |mut c: Caller<'_, HostPtr>, ptr: i32, len: i32| -> i64 {
            let mem = mem_of(&mut c);
            let req: Value = serde_json::from_slice(&read(&c, mem, ptr, len)).unwrap();
            let r = h(&c).book_info(req["bookId"].as_i64().unwrap());
            reply(&mut c, envelope(r))
        })
        .unwrap();
    linker
        .func_wrap("skald", "chapter_text", move |mut c: Caller<'_, HostPtr>, ptr: i32, len: i32| -> i64 {
            let mem = mem_of(&mut c);
            let req: Value = serde_json::from_slice(&read(&c, mem, ptr, len)).unwrap();
            let r = h(&c).chapter_text(req["bookId"].as_i64().unwrap(), req["chapter"].as_i64().unwrap());
            reply(&mut c, envelope(r))
        })
        .unwrap();

    let mut store = Store::new(&engine, HostPtr(host as *const MockHost));
    store.set_fuel(fuel).unwrap();
    let instance = linker.instantiate_and_start(&mut store, &module).expect("link/instantiate");

    let body = request.to_string().into_bytes();
    let alloc = instance.get_typed_func::<i32, i32>(&store, "skald_alloc").expect("skald_alloc export");
    let invoke = instance.get_typed_func::<(i32, i32), i64>(&store, "skald_invoke").expect("skald_invoke export");
    let mem = instance.get_memory(&store, "memory").expect("memory export");
    let ptr = alloc.call(&mut store, body.len() as i32).expect("alloc");
    mem.write(&mut store, ptr as usize, &body).unwrap();
    let packed = invoke.call(&mut store, (ptr, body.len() as i32)).unwrap_or_else(|e| panic!("{crate_dir}: skald_invoke trapped: {e} (fuel limit {fuel})"));
    assert_ne!(packed, 0, "empty response");
    let (rptr, rlen) = (((packed as u64) >> 32) as usize, (packed as u64 & 0xffff_ffff) as usize);
    let mut out = vec![0u8; rlen];
    mem.read(&store, rptr, &mut out).unwrap();
    Outcome {
        response: serde_json::from_slice(&out).expect("response is JSON"),
        fuel_used: fuel - store.get_fuel().unwrap(),
        imports,
    }
}
