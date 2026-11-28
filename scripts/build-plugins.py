#!/usr/bin/env python3
"""Builds every WASM plugin, verifies it, bundles it into the app and (optionally) publishes it.

  scripts/build-plugins.py                  build + test + write app assets + dist/
  scripts/build-plugins.py --publish        ... then scp dist/ to max-server:/srv/skald-plugins/

Each plugin lives in plugins/<crate>/ with a plugin.json template; the script fills in
`sha256` from the built module, writes app/src/main/assets/plugins/<id>/{plugin.json,plugin.wasm}
and plugins/dist/{index.json,<id>/...} (the layout served at the plugin repository URL).
"""
import argparse, hashlib, json, os, shutil, subprocess, sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PLUGINS = ROOT / "plugins"
ASSETS = ROOT / "app/src/main/assets/plugins"
DIST = PLUGINS / "dist"
HOST = os.environ.get("SKALD_PLUGIN_HOST", "max-server")
REMOTE_DIR = os.environ.get("SKALD_PLUGIN_DIR", "/srv/skald-plugins")
KINDS = ("source-", "filter-", "widget-")


def run(*cmd):
    print("+", " ".join(cmd), flush=True)
    subprocess.run(cmd, cwd=PLUGINS, check=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--publish", action="store_true", help="scp dist/ to the plugin server")
    ap.add_argument("--skip-tests", action="store_true")
    args = ap.parse_args()

    crates = sorted(p.name for p in PLUGINS.iterdir() if p.name.startswith(KINDS) and (p / "plugin.json").exists())
    run("cargo", "build", "--release", "--target", "wasm32-unknown-unknown", *[a for c in crates for a in ("-p", c)])
    if not args.skip_tests:
        run("cargo", "test", "--release", "--workspace")

    shutil.rmtree(DIST, ignore_errors=True)
    index = []
    for crate in crates:
        manifest = json.loads((PLUGINS / crate / "plugin.json").read_text())
        wasm = (PLUGINS / "target/wasm32-unknown-unknown/release" / f"{crate.replace('-', '_')}.wasm").read_bytes()
        manifest["sha256"] = hashlib.sha256(wasm).hexdigest()
        manifest["wasm"] = "plugin.wasm"
        for out in (ASSETS / manifest["id"], DIST / manifest["id"]):
            out.mkdir(parents=True, exist_ok=True)
            (out / "plugin.wasm").write_bytes(wasm)
            (out / "plugin.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n")
        index.append({k: manifest.get(k) for k in ("id", "name", "version", "kind", "description", "permissions", "allowedHosts", "sha256")}
                     | {"manifest": f"{manifest['id']}/plugin.json", "size": len(wasm)})
        print(f"  {manifest['id']:34} {len(wasm):>7} B  {manifest['sha256'][:12]}")
    (DIST / "index.json").write_text(json.dumps(
        {"abi": 1, "generated": datetime.now(timezone.utc).isoformat(timespec="seconds"), "plugins": index}, indent=2, ensure_ascii=False) + "\n")

    if args.publish:
        subprocess.run(["ssh", HOST, f"mkdir -p {REMOTE_DIR}"], check=True)
        subprocess.run(["scp", "-r", *(str(p) for p in DIST.iterdir()), f"{HOST}:{REMOTE_DIR}/"], check=True)
        print(f"published {len(index)} plugins to {HOST}:{REMOTE_DIR}")


if __name__ == "__main__":
    sys.exit(main())
