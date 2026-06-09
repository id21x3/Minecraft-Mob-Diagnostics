"""Effective-model simulator and grid-search parameter fitting (project section 8).

The goal is NOT to reproduce Minecraft's exact spawn algorithm, but to find a
small *effective* model whose observable statistics best match a recording:
an effective cap, an effective spawn interval, an effective pack/area factor and
an effective removal latency. The output is a hypothesis ("behaviour is best
explained by cap≈N, interval≈T..."), with alternatives and a fit score — never a
claim about the real server config.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np


@dataclass(frozen=True)
class ModelParams:
    cap: float                 # effective entity ceiling for the tracked category
    spawn_interval_s: float    # seconds between spawn attempts
    pack_size: float           # mobs added per successful attempt (pack x area factor)
    removal_latency_s: float   # mean time a mob stays before being removed


def simulate(params: ModelParams, duration_s: float, dt: float = 1.0, seed: int = 0):
    """Run the effective model; return (hostile_series, arrivals_per_min, removals_per_min)."""
    rng = np.random.default_rng(seed)
    steps = max(1, int(duration_s / dt))
    death_times: list[float] = []
    arrivals = 0
    removals = 0
    series = np.zeros(steps)
    next_spawn = 0.0
    for i in range(steps):
        t = i * dt
        before = len(death_times)
        death_times = [d for d in death_times if d > t]
        removals += before - len(death_times)
        if t >= next_spawn:
            headroom = params.cap - len(death_times)
            if headroom > 0 and params.pack_size > 0:
                n = int(min(headroom, rng.poisson(params.pack_size)))
                for _ in range(n):
                    death_times.append(t + rng.exponential(max(0.5, params.removal_latency_s)))
                arrivals += n
            next_spawn = t + max(dt, params.spawn_interval_s)
        series[i] = len(death_times)
    # Rates over the actual simulated span (steps * dt), not the requested duration.
    per_min = (steps * dt) / 60.0 if steps > 0 else 1.0
    return series, arrivals / per_min, removals / per_min


def summarize(series: np.ndarray, arr_min: float, rem_min: float) -> dict:
    return {
        "mean_hostile": float(series.mean()) if series.size else 0.0,
        "p50_hostile": float(np.percentile(series, 50)) if series.size else 0.0,
        "p95_hostile": float(np.percentile(series, 95)) if series.size else 0.0,
        "max_hostile": float(series.max()) if series.size else 0.0,
        "cv_hostile": float(series.std(ddof=1) / series.mean()) if series.size > 1 and series.mean() > 0 else 0.0,
        "arrivals_per_min": float(arr_min),
        "removals_per_min": float(rem_min),
    }


_WEIGHTS = {
    "mean_hostile": 1.0,
    "p95_hostile": 1.0,
    "max_hostile": 0.7,
    "arrivals_per_min": 1.2,
    "removals_per_min": 0.8,
    "cv_hostile": 0.6,
}


def score(observed: dict, sim: dict) -> float:
    """0..1 similarity; 1.0 = identical key metrics."""
    err = 0.0
    wsum = 0.0
    for k, w in _WEIGHTS.items():
        o = observed.get(k, 0.0)
        s = sim.get(k, 0.0)
        denom = max(1.0, abs(o))
        err += w * abs(o - s) / denom
        wsum += w
    return 1.0 / (1.0 + err / wsum)


def _grids(observed: dict):
    peak = max(1.0, observed["peak_hostile"])
    life = observed["mean_lifetime_s"]
    caps = sorted({round(peak * f) for f in (0.8, 1.0, 1.1, 1.25, 1.5, 2.0)} | {round(peak)})
    caps = [c for c in caps if c >= 1]
    intervals = [1.0, 2.0, 3.0, 5.0, 8.0, 13.0]
    packs = [1.0, 2.0, 4.0, 8.0]
    if life > 0:
        latencies = sorted({round(life * f, 1) for f in (0.5, 0.75, 1.0, 1.5, 2.0)})
    else:
        latencies = [10.0, 20.0, 40.0, 80.0]
    return caps, intervals, packs, latencies


def grid_search(observed: dict, duration_s: float, runs: int = 3, dt: float = 1.0, quick: bool = False):
    caps, intervals, packs, latencies = _grids(observed)
    if quick:
        intervals = intervals[::2]
        packs = packs[::2]
    results = []
    for cap in caps:
        for interval in intervals:
            for pack in packs:
                for lat in latencies:
                    p = ModelParams(cap, interval, pack, lat)
                    sims = [summarize(*simulate(p, duration_s, dt=dt, seed=r)) for r in range(runs)]
                    avg = {k: float(np.mean([s[k] for s in sims])) for k in sims[0]}
                    results.append((p, score(observed, avg), avg))
    results.sort(key=lambda r: r[1], reverse=True)
    return results


def fit(session, max_duration_s: float = 1800.0, runs: int = 3, quick: bool = False) -> dict:
    observed = session.metrics()
    duration = min(observed["observed_s"], max_duration_s)
    if duration < 60:
        return {"ok": False, "reason": "Session too short to fit (need >= 60s).", "observed": observed}
    results = grid_search(observed, duration, runs=runs, quick=quick)
    top = results[:5]
    best_p, best_score, best_sim = top[0]
    return {
        "ok": True,
        "observed": observed,
        "duration_s": duration,
        "best": {
            "cap": best_p.cap,
            "spawn_interval_s": best_p.spawn_interval_s,
            "pack_size": best_p.pack_size,
            "removal_latency_s": best_p.removal_latency_s,
            "score": best_score,
            "sim": best_sim,
        },
        "candidates": [
            {
                "cap": p.cap, "spawn_interval_s": p.spawn_interval_s,
                "pack_size": p.pack_size, "removal_latency_s": p.removal_latency_s, "score": sc,
            }
            for (p, sc, _sim) in top
        ],
    }
