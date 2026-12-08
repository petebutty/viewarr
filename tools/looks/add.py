#!/usr/bin/env python3
"""Adds a shared look to looks/index.json (Community looks) from its code, e.g.
    tools/looks/add.py VLT-aB12c --by Sam --about "Dark blue glass, gold highlight" [--name "Blue gold"]
The code's file is read from the same free host the app uploaded it to (the host's letter after VL). Only the look's
own keys are kept (the app ignores any other key anyway). Review the diff, then commit and push."""
import argparse, json, re, sys, urllib.request
from pathlib import Path

# The app's file hosts (ReportSender.HOSTS): letter -> where an uploaded file is read back (keep in step).
HOSTS = {
    "T": {"url": "https://temp.sh/{id}/{name}", "post": True},
    "X": {"url": "https://x0.at/{id}.txt"},
    "C": {"url": "https://files.catbox.moe/{id}.txt"},
    "R": {"url": "https://litter.catbox.moe/{id}.txt"},
}

def main():
    a = argparse.ArgumentParser()
    a.add_argument("code"); a.add_argument("--by", default=""); a.add_argument("--about", default=""); a.add_argument("--name", default="")
    o = a.parse_args()
    m = re.fullmatch(r"(?i)vl([a-z])-([A-Za-z0-9]{3,16})", o.code.strip())
    if not m: sys.exit("Not a look code (VLx-...)")
    tpl = HOSTS.get(m.group(1).upper()) or sys.exit(f"Unknown host letter {m.group(1)}: add it to HOSTS")
    url = tpl["url"].format(id=m.group(2), name="look.txt")
    req = urllib.request.Request(url, method="POST" if tpl.get("post") else "GET", headers={"User-Agent": "Viewarr-report/1"})
    body = json.loads(urllib.request.urlopen(req, timeout=20).read(512 * 1024))
    if body.get("kind") != "look" or not isinstance(body.get("look"), dict): sys.exit("That code isn't a Viewarr look")
    look = {k: v for k, v in body["look"].items() if isinstance(v, (int, float, bool)) and re.fullmatch(r"opt_[a-z0-9_]+|main|highlight|menu_transparency|guide_transparency|square_corners|wallpaper|wallpaper_style|wallpaper_dim", k)}
    name = (o.name or body.get("name") or "Shared look").strip()[:40]
    idx_path = Path(__file__).resolve().parents[2] / "looks" / "index.json"
    idx = json.loads(idx_path.read_text())
    idx["looks"] = [l for l in idx["looks"] if l["name"].lower() != name.lower()] + [{"name": name, "by": o.by.strip()[:40], "about": o.about.strip()[:120], "look": look}]
    idx_path.write_text(json.dumps(idx, indent=2, ensure_ascii=False) + "\n")
    print(f"Added '{name}' ({len(look)} settings). {len(idx['looks'])} looks in the gallery.")

if __name__ == "__main__":
    main()
