"""Produce a shareable, anonymized copy of a session.

Strategy: translate every coordinate so the AFK point sits at the origin (this
preserves relative structure — heatmaps and region shapes still work — while
hiding the absolute world location), and redact the server descriptor and notes.
Supports the project's "anonymized report format without server coordinates".
"""
from __future__ import annotations

import json
import os
import shutil

from .session import Session


_COORD_KEYS = ("x", "y", "z", "last_x", "last_y", "last_z")


def anonymize(src_dir: str, dst_dir: str) -> str:
    session = Session.load(src_dir)
    os.makedirs(dst_dir, exist_ok=True)

    ox = float(session.meta.get("afkX", 0.0))
    oy = float(session.meta.get("afkY", 0.0))
    oz = float(session.meta.get("afkZ", 0.0))
    offset = {"x": ox, "y": oy, "z": oz, "last_x": ox, "last_y": oy, "last_z": oz}

    # Meta: redact + recentre AFK to origin.
    meta = dict(session.meta)
    meta["serverDescriptor"] = "[redacted]"
    meta["notes"] = "[redacted]" if meta.get("notes") else ""
    meta["afkX"] = meta["afkY"] = meta["afkZ"] = 0.0
    meta["anonymized"] = True
    _write_json(os.path.join(dst_dir, "meta.json"), meta)

    # Events: translate coordinates by the AFK offset.
    src_events = os.path.join(src_dir, "events.jsonl")
    if os.path.exists(src_events):
        with open(src_events, "r", encoding="utf-8") as fin, \
                open(os.path.join(dst_dir, "events.jsonl"), "w", encoding="utf-8") as fout:
            for line in fin:
                line = line.strip()
                if not line:
                    continue
                try:
                    e = json.loads(line)
                except json.JSONDecodeError:
                    continue
                for k in _COORD_KEYS:
                    if k in e and isinstance(e[k], (int, float)):
                        e[k] = round(e[k] - offset[k], 3)
                if "text" in e:  # note text
                    e["text"] = "[redacted]"
                fout.write(json.dumps(e, ensure_ascii=False) + "\n")

    # CSV + summary carry no absolute coordinates — copy verbatim if present.
    for name in ("aggregates.csv", "summary.json"):
        src = os.path.join(src_dir, name)
        if os.path.exists(src):
            shutil.copyfile(src, os.path.join(dst_dir, name))

    # Regenerate the report from the anonymized session.
    from . import report
    anon = Session.load(dst_dir)
    with open(os.path.join(dst_dir, "report.md"), "w", encoding="utf-8") as f:
        f.write(report.render(anon))
    return dst_dir


def _write_json(path: str, obj: dict):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, indent=2, ensure_ascii=False)
