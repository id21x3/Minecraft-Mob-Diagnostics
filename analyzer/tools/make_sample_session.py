"""Generate a synthetic Mob Diagnostics session for trying the analyzer without
running the mod. Produces meta.json / summary.json / events.jsonl / aggregates.csv
that match the mod's on-disk format.

Usage:
    python -m analyzer.tools.make_sample_session OUTDIR [--scenario capped|fast] [--minutes 30]
"""
from __future__ import annotations

import argparse
import json
import math
import os
import sys

import numpy as np

# Allow running as a script (python analyzer/tools/make_sample_session.py ...).
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", ""))
from mobdiag_analyzer import model  # noqa: E402

SCENARIOS = {
    # name: (cap, spawn_interval_s, pack, removal_latency_s, connection)
    "capped": (10, 2.0, 3, 35.0, "multiplayer"),   # public server: low flat cap
    "fast": (70, 1.0, 8, 18.0, "singleplayer"),    # local vanilla: high throughput
}


def build(outdir: str, scenario: str, minutes: int, seed: int = 7):
    cap, interval, pack, latency, conn = SCENARIOS[scenario]
    duration = minutes * 60
    params = model.ModelParams(cap, interval, pack, latency)
    series, arr_min, rem_min = model.simulate(params, duration, dt=1.0, seed=seed)
    rng = np.random.default_rng(seed)

    os.makedirs(outdir, exist_ok=True)
    start_ms = 1_700_000_000_000

    # ---- aggregates.csv + aggregate JSONL (every 5 s) ----------------------
    sample_every = 5
    agg_rows = []
    agg_events = []
    types = ["minecraft:zombie", "minecraft:skeleton", "minecraft:creeper", "minecraft:spider"]
    region_names = {"platforms": "SPAWN_PLATFORM", "chute": "CHUTE", "killchamber": "KILL_CHAMBER"}
    for i in range(0, duration, sample_every):
        h = int(series[i])
        total = int(round(h * 1.25))
        t_ms = start_ms + i * 1000
        by_type = {}
        remaining = h
        for ti, tname in enumerate(types):
            share = max(0, int(round(h * [0.45, 0.3, 0.15, 0.1][ti])))
            by_type[tname] = min(remaining, share)
            remaining -= by_type[tname]
        by_region = {"platforms": max(0, int(h * 0.5)), "chute": max(0, int(h * 0.2)),
                     "killchamber": max(0, int(h * 0.1))}
        by_radius = {"0-24": int(h * 0.1), "24-32": int(h * 0.5), "32-48": int(h * 0.3),
                     "48-64": int(h * 0.1), "64-96": 0, "96-128": 0, "128+": 0}
        agg_rows.append((t_ms, float(i), total, h, total - h, 0, 0, 0, 0,
                         max(by_radius.values(), default=0), h + 2, arr_min, rem_min))
        agg_events.append({"type": "aggregate", "t": t_ms, "t_s": float(i), "total": total,
                           "hostile": h, "passive": total - h, "water": 0, "ambient": 0,
                           "misc": 0, "other": 0, "max_chunk": max(by_radius.values(), default=0),
                           "distinct_tracked": h + 2, "arrivals_per_min": arr_min,
                           "removals_per_min": rem_min, "by_type": by_type,
                           "by_region": by_region, "by_radius": by_radius})

    header = "t_ms,t_s,total,hostile,passive,water,ambient,misc,other,max_chunk,distinct_tracked,arrivals_per_min,removals_per_min"
    with open(os.path.join(outdir, "aggregates.csv"), "w", encoding="utf-8") as f:
        f.write(header + "\n")
        for r in agg_rows:
            f.write(",".join(f"{v:.4f}" if isinstance(v, float) else str(v) for v in r) + "\n")

    # ---- synthesize arrivals / removals ------------------------------------
    n_arr = int(arr_min * minutes)
    lifetimes = rng.exponential(latency, size=n_arr)
    events = [{"type": "session_start", "t": start_ms, "name": scenario, "dimension": "minecraft:overworld"}]
    for k in range(n_arr):
        at = start_ms + int(rng.uniform(0, duration) * 1000)
        # spawn near origin platform
        x = rng.normal(0, 8)
        z = rng.normal(0, 8)
        y = 64 + rng.normal(0, 2)
        life = float(lifetimes[k])
        reached = rng.random() < (0.6 if scenario == "fast" else 0.4)
        cause = "KILLED" if reached else rng.choice(["DESPAWNED", "UNTRACKED", "DIED_ELSEWHERE"])
        tname = str(rng.choice(types))
        events.append({"type": "arrival", "t": at, "id": k, "uuid": f"u{k}",
                       "entity": tname, "category": "HOSTILE",
                       "x": round(x, 2), "y": round(y, 2), "z": round(z, 2),
                       "dim": "minecraft:overworld", "dist": round(math.hypot(x, z), 2)})
        events.append({"type": "removal", "t": at + int(life * 1000), "id": k, "uuid": f"u{k}",
                       "entity": tname, "category": "HOSTILE", "lifetime_s": round(life, 2),
                       "observed_ticks": int(life * 20), "last_dist": round(abs(rng.normal(28, 6)), 2),
                       "cause": cause, "confidence": 0.6, "reason": "synthetic",
                       "reached_kill_chamber": bool(reached), "zones": ["platforms"]})
    events.extend(agg_events)
    events.append({"type": "session_stop", "t": start_ms + duration * 1000, "duration_s": float(duration)})
    events.sort(key=lambda e: e["t"])
    with open(os.path.join(outdir, "events.jsonl"), "w", encoding="utf-8") as f:
        for e in events:
            f.write(json.dumps(e, ensure_ascii=False) + "\n")

    # ---- summary.json ------------------------------------------------------
    hist_life = _hist(lifetimes, 5)
    reached_n = sum(1 for e in events if e.get("type") == "removal" and e.get("reached_kill_chamber"))
    lost_n = sum(1 for e in events if e.get("type") == "removal" and not e.get("reached_kill_chamber"))
    causes = {}
    for e in events:
        if e.get("type") == "removal":
            causes[e["cause"]] = causes.get(e["cause"], 0) + 1
    summary = {
        "observedSeconds": float(duration), "totalTicks": duration * 20,
        "sampleIntervalSeconds": 0.05,
        "totalArrivals": n_arr, "totalRemovals": n_arr,
        "arrivalsPerMinute": arr_min, "removalsPerMinute": rem_min,
        "sessionPeakTotal": int(series.max() * 1.25), "sessionPeakHostile": int(series.max()),
        "sessionMaxChunk": int(series.max() * 0.5), "sessionMaxHostileChunk": int(series.max() * 0.5),
        "sessionMaxSingleTypeInChunk": int(series.max() * 0.25),
        "populatedChunks": 9, "meanChunkOccupancy": float(series.mean() / 9),
        "killChamberArrivals": reached_n, "killChamberArrivalsPerMinute": reached_n / minutes,
        "reachedKillChamberAtRemoval": reached_n, "lostBeforeKillChamber": lost_n,
        "avgByType": {t: float(series.mean() * s) for t, s in zip(types, [0.45, 0.3, 0.15, 0.1])},
        "maxByType": {t: int(series.max() * s) for t, s in zip(types, [0.45, 0.3, 0.15, 0.1])},
        "avgByCategory": {"HOSTILE": float(series.mean()), "PASSIVE": float(series.mean() * 0.25)},
        "maxByCategory": {"HOSTILE": int(series.max()), "PASSIVE": int(series.max() * 0.25)},
        "avgByRadius": {"R0_24": float(series.mean() * 0.1), "R24_32": float(series.mean() * 0.5),
                        "R32_48": float(series.mean() * 0.3), "R48_64": float(series.mean() * 0.1),
                        "R64_96": 0.0, "R96_128": 0.0, "R128_PLUS": 0.0},
        "maxByRadius": {"R24_32": int(series.max() * 0.5)},
        "arrivalsByCategory": {"HOSTILE": n_arr},
        "disappearanceCauses": causes,
        "regions": [
            {"name": "platforms", "category": "SPAWN_PLATFORM", "avgOccupancy": float(series.mean() * 0.5),
             "maxOccupancy": int(series.max() * 0.5), "enterCount": n_arr, "exitCount": int(n_arr * 0.9),
             "distinctVisitors": n_arr, "totalOccupantSeconds": float(series.mean() * 0.5 * duration),
             "meanDwellSeconds": 8.0},
            {"name": "chute", "category": "CHUTE", "avgOccupancy": float(series.mean() * 0.2),
             "maxOccupancy": int(series.max() * 0.2), "enterCount": int(n_arr * 0.7), "exitCount": int(n_arr * 0.6),
             "distinctVisitors": int(n_arr * 0.7), "totalOccupantSeconds": float(series.mean() * 0.2 * duration),
             "meanDwellSeconds": 5.0},
            {"name": "killchamber", "category": "KILL_CHAMBER", "avgOccupancy": float(series.mean() * 0.1),
             "maxOccupancy": int(series.max() * 0.1), "enterCount": reached_n, "exitCount": reached_n,
             "distinctVisitors": reached_n, "totalOccupantSeconds": float(series.mean() * 0.1 * duration),
             "meanDwellSeconds": 3.0},
        ],
        "lifetimeSamples": [round(float(x), 2) for x in lifetimes],
        "lifetimeHistogram": hist_life,
        "burstSizeHistogram": _hist(rng.poisson(pack, size=max(1, n_arr // 4)).astype(float), 1),
        "gapSecondsHistogram": _hist(rng.exponential(interval, size=max(1, n_arr // 4)), 1),
        # Like the real mod, the summary series is sampled denser (1 s) than the
        # CSV aggregates (5 s), so the two intentionally differ in length.
        "hostileSeries": [float(series[i]) for i in range(0, duration, 1)],
        "totalSeries": [float(round(series[i] * 1.25)) for i in range(0, duration, 1)],
    }
    with open(os.path.join(outdir, "summary.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, indent=2)

    # ---- meta.json ---------------------------------------------------------
    meta = {
        "sessionId": f"sample-{scenario}", "name": f"{scenario} sample",
        "serverDescriptor": "play.example.net" if conn == "multiplayer" else "singleplayer",
        "connectionType": conn, "dimension": "minecraft:overworld",
        "afkX": 100.0, "afkY": 64.0, "afkZ": -200.0, "afkPointSet": True,
        "startEpochMs": start_ms, "stopEpochMs": start_ms + duration * 1000,
        "farmMode": "general hostile farm", "notes": "synthetic sample",
        "minecraftVersion": "1.21.8", "modVersion": "0.1.0",
        "renderDistanceChunks": 12, "simulationDistanceChunks": 8, "anonymized": False,
    }
    with open(os.path.join(outdir, "meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, indent=2)
    print(f"Wrote sample session '{scenario}' ({minutes} min) to {outdir}")


def _hist(values, width):
    values = np.asarray(values, dtype=float)
    if values.size == 0:
        return []
    idx = np.floor(values / width).astype(int)
    lo, hi = int(idx.min()), int(idx.max())
    counts = {i: 0 for i in range(lo, hi + 1)}
    for i in idx:
        counts[int(i)] += 1
    return [{"start": i * width, "end": (i + 1) * width, "count": counts[i]} for i in range(lo, hi + 1)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("outdir")
    ap.add_argument("--scenario", choices=list(SCENARIOS), default="capped")
    ap.add_argument("--minutes", type=int, default=30)
    args = ap.parse_args()
    build(args.outdir, args.scenario, args.minutes)


if __name__ == "__main__":
    main()
