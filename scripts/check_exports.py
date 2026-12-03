#!/usr/bin/env python3
"""Checks every Discord export the ported Venus code uses against a bundle.
Usage: python3 scripts/check_exports.py <index.android.bundle> vendor/venus-bootstrap.js scripts/venus-map.json"""
import sys, re, json
sys.path.insert(0, __import__('os').path.join(__import__('os').path.dirname(__import__('os').path.abspath(__file__)), 'hbc'))
from hbc import Bundle
B = Bundle(sys.argv[1])
src = open(sys.argv[2]).read()
vmap = json.load(open(sys.argv[3]))
uses = set()
for m in re.finditer(r'(?:inspectedExport|venusIcon|rowIcon|x)\((\d+),\s*"(\w+)"\)', src): uses.add((int(m.group(1)), m.group(2)))
for line in src.splitlines():
    c = re.match(r'\s*case (\d+):', line)
    if not c: continue
    vid = int(c.group(1))
    for k in re.findall(r'hookExport\((?:exports|exports\.default|[\w.]+)\s*,\s*"(\w+)"', line): uses.add((vid, k))
    for k in re.findall(r'exports\.(\w+)', line):
        if k not in ("default",): uses.add((vid, k))
missing = {}
strs_cache = {}
for vid, key in sorted(uses):
    e = vmap.get(str(vid))
    if not e or e[0] is None: missing.setdefault(vid, []).append(key + " (no module)"); continue
    cur = e[0]
    exps = set(B.exports(cur) or [])
    if key in exps: continue
    if cur not in strs_cache:
        try: strs_cache[cur] = set(B.strs(cur, deep=True))
        except Exception: strs_cache[cur] = set()
    if key in strs_cache[cur]: continue
    missing.setdefault(vid, []).append(key)
print("uses:", len(uses), "modules:", len({u[0] for u in uses}), "missing keys:", sum(len(v) for v in missing.values()))
for vid, keys in sorted(missing.items()):
    e = vmap.get(str(vid)); print(vid, e[1] if e else None, "->", e[0] if e else None, keys)
