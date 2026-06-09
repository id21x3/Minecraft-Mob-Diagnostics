"""Render a text report for a session (mirrors the in-mod 16-section report)."""
from __future__ import annotations

from . import hypotheses, stats
from .session import Session


def render(session: Session) -> str:
    m = session.metrics()
    summary = session.summary or {}
    diag = hypotheses.analyze(session)
    out = []
    p = out.append

    p(f"# Mob Diagnostics — offline report: {session.name}")
    p("")
    p("Sections 1-13 are observed facts; 14+ is interpretation.")
    p("")

    p("## 1. Session summary")
    p(f"- Observation: {_dur(m['observed_s'])}")
    p(f"- Hostile: mean {m['mean_hostile']:.1f}, p50 {m['p50_hostile']:.0f}, "
      f"p95 {m['p95_hostile']:.0f}, max {m['max_hostile']:.0f}")
    p(f"- Arrivals {m['arrivals_per_min']:.1f}/min, removals {m['removals_per_min']:.1f}/min")
    p(f"- Mean lifetime {m['mean_lifetime_s']:.0f}s (p95 {m['p95_lifetime_s']:.0f}s)")
    if diag["hypotheses"]:
        top = diag["hypotheses"][0]
        p(f"- Leading hypothesis: {top['title']} ({hypotheses.confidence_label(top['confidence'])})")
    p("")

    p("## 2. Farm / AFK")
    p(f"- World/server: {session.meta.get('serverDescriptor', '?')} ({session.meta.get('connectionType', '?')})")
    p(f"- Dimension: {session.meta.get('dimension', '?')}")
    if session.meta.get("farmMode"):
        p(f"- Farm mode: {session.meta['farmMode']}")
    if session.meta.get("notes"):
        p(f"- Notes: {session.meta['notes']}")
    p("")

    p("## 4-9. Rates and distributions (facts)")
    p(f"- First-seen rate: {m['arrivals_per_min']:.2f}/min")
    p(f"- Removal rate: {m['removals_per_min']:.2f}/min")
    if summary.get("killChamberArrivalsPerMinute") is not None:
        kc = summary["killChamberArrivalsPerMinute"]
        delivery = kc / m["arrivals_per_min"] if m["arrivals_per_min"] else 0
        p(f"- Kill-chamber arrivals: {kc:.2f}/min ({delivery*100:.0f}% delivered)")
    causes = summary.get("disappearanceCauses")
    if causes:
        p("- Probable removal causes: " + ", ".join(f"{k} {v}" for k, v in causes.items()))
    life = session.lifetimes()
    if life.size:
        p(f"- Lifetime: mean {stats.mean(life):.0f}s, p95 {stats.percentile(life, 95):.0f}s, max {life.max():.0f}s")
    p("")

    p("## 5. Live hostile curve")
    p("```")
    p(_sparkline(session.hostile_series()))
    p("```")
    p("")

    p("## 10. Chunk density")
    p(f"- Populated chunks: {summary.get('populatedChunks', '?')}, "
      f"mean occupancy {summary.get('meanChunkOccupancy', 0):.2f}")
    p(f"- Max in one chunk: {summary.get('sessionMaxChunk', '?')} "
      f"(hostile {summary.get('sessionMaxHostileChunk', '?')})")
    p("")

    regions = summary.get("regions", [])
    if regions:
        p("## 11. Zone occupancy")
        p(f"{'Region':<16}{'Role':<16}{'Avg':>7}{'Max':>6}{'Enter':>7}{'Exit':>6}{'Dwell(s)':>10}")
        for r in sorted(regions, key=lambda x: x.get("avgOccupancy", 0), reverse=True):
            p(f"{r['name']:<16}{r.get('category',''):<16}{r.get('avgOccupancy',0):>7.2f}"
              f"{r.get('maxOccupancy',0):>6}{r.get('enterCount',0):>7}{r.get('exitCount',0):>6}"
              f"{r.get('meanDwellSeconds',0):>10.0f}")
        p("")

    p("## 14. Hypotheses (interpretation)")
    for i, h in enumerate(diag["hypotheses"], 1):
        p(f"{i}. {h['title']}  ({hypotheses.confidence_label(h['confidence'])}, {h['confidence']*100:.0f}%)")
        p(f"   {h['explanation']}")
        for f in h["facts"]:
            p(f"     - {f}")
        for a in h["alternatives"]:
            p(f"     alt: {a}")
    p("")

    p("## 15. Recommended next experiments")
    for r in diag["recommendations"]:
        p(f"- {r}")
    p("")

    p("## 16. Limitations")
    for l in diag["limitations"]:
        p(f"- {l}")
    return "\n".join(out)


_SPARK = "▁▂▃▄▅▆▇█"


def _sparkline(series, width: int = 70) -> str:
    if series.size == 0:
        return "(no data)"
    import numpy as np
    xs = np.linspace(0, 1, series.size)
    xt = np.linspace(0, 1, min(width, series.size))
    s = np.interp(xt, xs, series)
    lo, hi = float(s.min()), float(s.max())
    rng = hi - lo
    chars = []
    for v in s:
        lvl = 0 if rng <= 0 else int(round((v - lo) / rng * (len(_SPARK) - 1)))
        chars.append(_SPARK[max(0, min(len(_SPARK) - 1, lvl))])
    return "".join(chars) + f"   (min {lo:.0f}, max {hi:.0f})"


def _dur(seconds: float) -> str:
    s = int(seconds)
    h, m, sec = s // 3600, (s % 3600) // 60, s % 60
    if h:
        return f"{h}h {m}m {sec}s"
    if m:
        return f"{m}m {sec}s"
    return f"{sec}s"
