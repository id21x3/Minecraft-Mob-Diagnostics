"""Load a recorded session from disk and expose derived series / metrics."""
from __future__ import annotations

import json
import os
from collections import defaultdict
from dataclasses import dataclass, field
from typing import Any, Optional

import numpy as np


@dataclass
class Session:
    path: str
    meta: dict = field(default_factory=dict)
    summary: Optional[dict] = None
    # Time series from aggregates.csv (numpy arrays, aligned by row).
    agg: dict = field(default_factory=dict)
    # Raw events (small-to-medium; loaded fully).
    events: list = field(default_factory=list)

    # ---- loading -----------------------------------------------------------

    @classmethod
    def load(cls, path: str) -> "Session":
        s = cls(path=path)
        s.meta = _read_json(os.path.join(path, "meta.json")) or {}
        s.summary = _read_json(os.path.join(path, "summary.json"))
        s.agg = _read_csv(os.path.join(path, "aggregates.csv"))
        s.events = _read_jsonl(os.path.join(path, "events.jsonl"))
        return s

    @property
    def name(self) -> str:
        return self.meta.get("name", os.path.basename(self.path.rstrip("/\\")))

    # ---- series ------------------------------------------------------------

    def hostile_series(self) -> np.ndarray:
        if self.summary and self.summary.get("hostileSeries"):
            return np.asarray(self.summary["hostileSeries"], dtype=float)
        return self.agg.get("hostile", np.array([], dtype=float))

    def total_series(self) -> np.ndarray:
        if self.summary and self.summary.get("totalSeries"):
            return np.asarray(self.summary["totalSeries"], dtype=float)
        return self.agg.get("total", np.array([], dtype=float))

    def time_seconds(self) -> np.ndarray:
        return self.agg.get("t_s", np.array([], dtype=float))

    def lifetimes(self) -> np.ndarray:
        if self.summary and self.summary.get("lifetimeSamples") is not None:
            arr = self.summary["lifetimeSamples"]
            if len(arr):
                return np.asarray(arr, dtype=float)
        vals = [e["lifetime_s"] for e in self.events
                if e.get("type") == "removal" and "lifetime_s" in e]
        return np.asarray(vals, dtype=float)

    def arrivals(self) -> list:
        return [e for e in self.events if e.get("type") == "arrival"]

    def removals(self) -> list:
        return [e for e in self.events if e.get("type") == "removal"]

    def aggregate_events(self) -> list:
        return [e for e in self.events if e.get("type") == "aggregate"]

    def by_type_over_time(self):
        """Return (t_seconds[list], {type: counts[list]}) from aggregate events."""
        aggs = self.aggregate_events()
        ts = [a.get("t_s", 0.0) for a in aggs]
        types = sorted({k for a in aggs for k in a.get("by_type", {}).keys()})
        series = {t: [a.get("by_type", {}).get(t, 0) for a in aggs] for t in types}
        return ts, series

    def by_region_over_time(self):
        aggs = self.aggregate_events()
        ts = [a.get("t_s", 0.0) for a in aggs]
        regions = sorted({k for a in aggs for k in a.get("by_region", {}).keys()})
        series = {r: [a.get("by_region", {}).get(r, 0) for a in aggs] for r in regions}
        return ts, series

    def arrival_locations(self):
        xs = [e["x"] for e in self.arrivals() if "x" in e]
        zs = [e["z"] for e in self.arrivals() if "z" in e]
        return np.asarray(xs, dtype=float), np.asarray(zs, dtype=float)

    # ---- scalar metrics ----------------------------------------------------

    def observed_seconds(self) -> float:
        if self.summary and self.summary.get("observedSeconds"):
            return float(self.summary["observedSeconds"])
        t = self.time_seconds()
        return float(t[-1] - t[0]) if t.size > 1 else 0.0

    def metrics(self) -> dict:
        """Key scalar metrics used by comparison and fitting."""
        hs = self.hostile_series()
        life = self.lifetimes()
        obs = max(1e-9, self.observed_seconds())
        n_arr = len(self.arrivals())
        n_rem = len(self.removals())
        if self.summary:
            arr_min = self.summary.get("arrivalsPerMinute", n_arr / (obs / 60))
            rem_min = self.summary.get("removalsPerMinute", n_rem / (obs / 60))
            peak = self.summary.get("sessionPeakHostile", float(hs.max()) if hs.size else 0)
        else:
            arr_min = n_arr / (obs / 60)
            rem_min = n_rem / (obs / 60)
            peak = float(hs.max()) if hs.size else 0
        return {
            "observed_s": obs,
            "mean_hostile": float(hs.mean()) if hs.size else 0.0,
            "p50_hostile": float(np.percentile(hs, 50)) if hs.size else 0.0,
            "p95_hostile": float(np.percentile(hs, 95)) if hs.size else 0.0,
            "max_hostile": float(hs.max()) if hs.size else 0.0,
            "peak_hostile": float(peak),
            "cv_hostile": float(hs.std(ddof=1) / hs.mean()) if hs.size > 1 and hs.mean() > 0 else 0.0,
            "arrivals_per_min": float(arr_min),
            "removals_per_min": float(rem_min),
            "mean_lifetime_s": float(life.mean()) if life.size else 0.0,
            "p95_lifetime_s": float(np.percentile(life, 95)) if life.size else 0.0,
        }


def _read_json(p: str) -> Optional[dict]:
    if not os.path.exists(p):
        return None
    try:
        with open(p, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return None


def _read_jsonl(p: str) -> list:
    out = []
    if not os.path.exists(p):
        return out
    with open(p, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                out.append(json.loads(line))
            except json.JSONDecodeError:
                continue
    return out


def _read_csv(p: str) -> dict:
    if not os.path.exists(p):
        return {}
    with open(p, "r", encoding="utf-8") as f:
        header = f.readline().strip().split(",")
        cols = defaultdict(list)
        for line in f:
            parts = line.strip().split(",")
            if len(parts) != len(header):
                continue
            for h, v in zip(header, parts):
                try:
                    cols[h].append(float(v))
                except ValueError:
                    cols[h].append(np.nan)
    return {h: np.asarray(cols[h], dtype=float) for h in header}
