"""Generate charts for a session as PNG files (matplotlib, headless Agg backend).

Covers the project's key graphs: live mobs over time, mobs by type over time,
arrivals/removals per minute, lifetime histogram, zone occupancy over time,
radius distribution, burst/gap distributions and a spawn-location heatmap.
"""
from __future__ import annotations

import os

import numpy as np

from .session import Session


def _mpl():
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    return plt


def generate_all(session: Session, outdir: str) -> list:
    os.makedirs(outdir, exist_ok=True)
    written = []
    for fn in (live_over_time, by_type_over_time, arrivals_removals, lifetime_hist,
               zone_occupancy, radius_distribution, distribution_charts, spawn_heatmap):
        try:
            written.extend(fn(session, outdir))
        except Exception as e:  # one bad chart shouldn't kill the rest
            print(f"  ! {fn.__name__} failed: {e}")
    return written


def live_over_time(session, outdir):
    plt = _mpl()
    # Prefer the CSV columns: t_s, total and hostile there share one sampling
    # cadence, whereas summary.hostileSeries is sampled at a different interval and
    # would not align with the CSV time axis.
    t = session.agg.get("t_s")
    hostile = session.agg.get("hostile")
    total = session.agg.get("total")
    if t is None or t.size == 0 or hostile is None or hostile.size == 0:
        # Fall back to the summary series with a synthetic time axis.
        hostile = session.hostile_series()
        if hostile.size == 0:
            return []
        t = np.arange(hostile.size, dtype=float)
        total = session.total_series()
    fig, ax = plt.subplots(figsize=(9, 4))
    n = min(t.size, hostile.size)
    if total is not None and total.size >= n:
        ax.plot(t[:n], total[:n], label="total", color="#3a86ff")
    ax.plot(t[:n], hostile[:n], label="hostile", color="#e63946")
    ax.set_xlabel("time (s)")
    ax.set_ylabel("live mobs")
    ax.set_title(f"Live mobs over time — {session.name}")
    ax.legend()
    ax.grid(alpha=0.3)
    return _save(plt, fig, outdir, "live_over_time.png")


def by_type_over_time(session, outdir):
    plt = _mpl()
    ts, series = session.by_type_over_time()
    if not ts or not series:
        return []
    # Top 6 types by peak.
    top = sorted(series.items(), key=lambda kv: max(kv[1]) if kv[1] else 0, reverse=True)[:6]
    fig, ax = plt.subplots(figsize=(9, 4))
    for name, vals in top:
        ax.plot(ts, vals, label=name.split(":")[-1])
    ax.set_xlabel("time (s)")
    ax.set_ylabel("count")
    ax.set_title(f"Mobs by type over time — {session.name}")
    ax.legend(fontsize=8)
    ax.grid(alpha=0.3)
    return _save(plt, fig, outdir, "by_type_over_time.png")


def arrivals_removals(session, outdir):
    plt = _mpl()
    t = session.time_seconds()
    arr = session.agg.get("arrivals_per_min")
    rem = session.agg.get("removals_per_min")
    if t.size == 0 or arr is None:
        return []
    fig, ax = plt.subplots(figsize=(9, 4))
    ax.plot(t, arr, label="arrivals/min", color="#2a9d8f")
    if rem is not None:
        ax.plot(t, rem, label="removals/min", color="#e76f51")
    ax.set_xlabel("time (s)")
    ax.set_ylabel("per minute")
    ax.set_title(f"Arrivals / removals per minute — {session.name}")
    ax.legend()
    ax.grid(alpha=0.3)
    return _save(plt, fig, outdir, "arrivals_removals.png")


def lifetime_hist(session, outdir):
    plt = _mpl()
    life = session.lifetimes()
    if life.size == 0:
        return []
    fig, ax = plt.subplots(figsize=(8, 4))
    ax.hist(life, bins=30, color="#8338ec", alpha=0.85)
    ax.axvline(float(np.mean(life)), color="k", linestyle="--", label=f"mean {np.mean(life):.0f}s")
    ax.set_xlabel("lifetime (s)")
    ax.set_ylabel("count")
    ax.set_title(f"Entity lifetime distribution — {session.name}")
    ax.legend()
    ax.grid(alpha=0.3)
    return _save(plt, fig, outdir, "lifetime_hist.png")


def zone_occupancy(session, outdir):
    plt = _mpl()
    ts, series = session.by_region_over_time()
    if not ts or not series:
        return []
    fig, ax = plt.subplots(figsize=(9, 4))
    for name, vals in series.items():
        ax.plot(ts, vals, label=name)
    ax.set_xlabel("time (s)")
    ax.set_ylabel("occupancy")
    ax.set_title(f"Zone occupancy over time — {session.name}")
    ax.legend(fontsize=8)
    ax.grid(alpha=0.3)
    return _save(plt, fig, outdir, "zone_occupancy.png")


def radius_distribution(session, outdir):
    plt = _mpl()
    summary = session.summary or {}
    abr = summary.get("avgByRadius")
    if not abr:
        return []
    order = ["R0_24", "R24_32", "R32_48", "R48_64", "R64_96", "R96_128", "R128_PLUS"]
    labels = [k for k in order if k in abr]
    vals = [abr[k] for k in labels]
    fig, ax = plt.subplots(figsize=(8, 4))
    ax.bar([l.replace("R", "").replace("_", "-") for l in labels], vals, color="#ffb703")
    ax.set_xlabel("distance bucket (blocks)")
    ax.set_ylabel("avg mobs")
    ax.set_title(f"Mobs by distance from player — {session.name}")
    ax.grid(alpha=0.3, axis="y")
    return _save(plt, fig, outdir, "radius_distribution.png")


def distribution_charts(session, outdir):
    plt = _mpl()
    summary = session.summary or {}
    written = []
    for key, fname, xlabel, title, color in (
            ("burstSizeHistogram", "burst_size_dist.png", "mobs per wave", "Burst size distribution", "#06d6a0"),
            ("gapSecondsHistogram", "gap_dist.png", "seconds between waves", "Empty-gap distribution", "#ef476f")):
        hist = summary.get(key)
        if not hist:
            continue
        starts = [b["start"] for b in hist]
        counts = [b["count"] for b in hist]
        widths = [b["end"] - b["start"] for b in hist]
        fig, ax = plt.subplots(figsize=(8, 4))
        ax.bar(starts, counts, width=widths, align="edge", color=color, alpha=0.85)
        ax.set_xlabel(xlabel)
        ax.set_ylabel("count")
        ax.set_title(f"{title} — {session.name}")
        ax.grid(alpha=0.3, axis="y")
        written.extend(_save(plt, fig, outdir, fname))
    return written


def spawn_heatmap(session, outdir):
    plt = _mpl()
    xs, zs = session.arrival_locations()
    if xs.size < 5:
        return []
    cx = np.floor(xs / 16).astype(int)
    cz = np.floor(zs / 16).astype(int)
    fig, ax = plt.subplots(figsize=(6, 5))
    bins_x = int(max(1, np.ptp(cx) + 1))
    bins_z = int(max(1, np.ptp(cz) + 1))
    h = ax.hist2d(cx, cz, bins=[bins_x, bins_z], cmap="inferno")
    fig.colorbar(h[3], ax=ax, label="first-seen count")
    ax.set_xlabel("chunk X")
    ax.set_ylabel("chunk Z")
    ax.set_title(f"Spawn-location heatmap (by chunk) — {session.name}")
    return _save(plt, fig, outdir, "spawn_heatmap.png")


def _save(plt, fig, outdir, name):
    path = os.path.join(outdir, name)
    fig.tight_layout()
    fig.savefig(path, dpi=110)
    plt.close(fig)
    return [path]
