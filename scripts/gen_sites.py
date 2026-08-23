import json, os, re, pathlib
ROOT = "/tmp/opencode/lnreference-plugins/plugins/multisrc"
OUT = "app/src/main/java/com/skald/data/source/html/SiteTables.kt"
SKIP_OPTS = {"down", "downSince", "customJs", "versionIncrements", "filters"}

def kstr(s):
    return '"' + s.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$') + '"'

def const(fam):
    return re.sub(r'(?<!^)(?=[A-Z])', '_', fam).upper() + "_SITES"

families = sorted(d for d in os.listdir(ROOT) if os.path.isfile(f"{ROOT}/{d}/sources.json"))
lines = ['''/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Site tables generated from lnreader-plugins 'multisrc/*/sources.json' (MIT).
// Regenerate rather than hand-edit: scripts/gen_sites.py.

package com.skald.data.source.html

import com.skald.data.source.SiteConfig
''']
total = 0
summary = []
for fam in families:
    sites = json.load(open(f"{ROOT}/{fam}/sources.json"))
    rows = []
    for s in sites:
        opts = s.get("options") or {}
        if opts.get("down"):
            continue
        kept = {k: ("true" if v is True else "false" if v is False else str(v))
                for k, v in opts.items() if k not in SKIP_OPTS and not isinstance(v, (dict, list))}
        lang = kept.pop("lang", "English")
        parts = [f'id = {kstr(s["id"])}', f'name = {kstr(s["sourceName"])}',
                 f'baseUrl = {kstr(s["sourceSite"])}', f'lang = {kstr(lang)}']
        if kept:
            inner = ", ".join(f'{kstr(k)} to {kstr(v)}' for k, v in sorted(kept.items()))
            parts.append(f'options = mapOf({inner})')
        rows.append("    SiteConfig(" + ", ".join(parts) + ")")
    total += len(rows)
    summary.append(f"{fam}: {len(rows)}")
    lines.append(f'/** {len(rows)} sites served by the `{fam}` template. */')
    lines.append(f'val {const(fam)}: List<SiteConfig> = listOf(')
    lines.append(",\n".join(rows))
    lines.append(')\n')

pathlib.Path(OUT).write_text("\n".join(lines))
print("total sites:", total)
print("\n".join(summary))
