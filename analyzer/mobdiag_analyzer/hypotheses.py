"""Python port / extension of the in-mod hypothesis engine.

Operates on a loaded Session. Uses summary.json when present (richest) and
degrades gracefully to event-derived signals otherwise. Output is interpretation,
not fact — each hypothesis carries a confidence and stated alternatives.
"""
from __future__ import annotations

from typing import Optional

import numpy as np

from . import stats
from .session import Session


def _clamp(v, lo, hi):
    return max(lo, min(hi, v))


def _hist_stats(hist):
    """Return (max_x, mean_x, count) from a list of {start,end,count} bins."""
    max_x = 0.0
    w = 0.0
    c = 0.0
    for b in hist or []:
        if b.get("count", 0) > 0:
            max_x = max(max_x, b.get("end", 0.0))
            w += (b.get("start", 0.0) + b.get("end", 0.0)) / 2 * b["count"]
            c += b["count"]
    return max_x, (w / c if c else 0.0), c


def analyze(session: Session) -> dict:
    m = session.metrics()
    summary = session.summary or {}
    hs = session.hostile_series()
    n = hs.size
    peak = m["peak_hostile"]
    cv = m["cv_hostile"]
    mean = m["mean_hostile"]
    near = stats.near_peak_fraction(hs, peak)
    reach = stats.reach_fraction(hs, peak)
    arr = m["arrivals_per_min"]
    mean_life = m["mean_lifetime_s"]
    p95_life = m["p95_lifetime_s"]

    hyps = []
    recs = []
    limits = _limitations()

    n_arr = len(session.arrivals())
    if m["observed_s"] < 90 or n < 15 or n_arr < 8:
        hyps.append(_h("insufficient-data", "Not enough data for a confident diagnosis", 0.9,
                       "Session too short or too few mobs to separate spawn/cap/transport/tracking by shape.",
                       [f"Observed {m['observed_s']:.0f}s, {n_arr} arrivals, {n} samples."],
                       ["Record 15-30+ minutes AFK at the farm."]))
        recs.append("Record a longer session (15-60 min) AFK at the farm.")
        return {"hypotheses": hyps, "recommendations": recs, "limitations": limits}

    # delivery
    kc_arr_min = summary.get("killChamberArrivalsPerMinute")
    delivery = None
    if kc_arr_min is not None and arr > 0:
        delivery = kc_arr_min / arr
    regions = summary.get("regions", [])
    has_kill = any(r.get("category") == "KILL_CHAMBER" for r in regions)

    # gaps / bursts
    max_gap, mean_gap, gap_count = _hist_stats(summary.get("gapSecondsHistogram"))
    _, mean_burst, _ = _hist_stats(summary.get("burstSizeHistogram"))

    # cause fractions
    causes = summary.get("disappearanceCauses", {})
    tot_rem = max(1, sum(causes.values())) if causes else max(1, len(session.removals()))
    untracked = causes.get("UNTRACKED", 0) / tot_rem
    far = 0.0
    abr = summary.get("avgByRadius", {})
    if abr and m["mean_hostile"] >= 0:
        mean_total = stats.mean(session.total_series())
        if mean_total > 0:
            far = (abr.get("R96_128", 0.0) + abr.get("R128_PLUS", 0.0)) / mean_total

    hard_limiter = near >= 0.7 and cv < 0.12 and peak >= 1
    plateaued = near >= 0.4 and cv < 0.30 and reach < 0.35

    if hard_limiter:
        conf = _clamp(0.5 + near * 0.3 + (0.12 - cv), 0.5, 0.85)
        hyps.append(_h("plugin-limiter", "Unnaturally flat ceiling — possible plugin/limiter-style cap", conf,
                       "Live hostile count pins to one value with near-zero variance; a natural cap usually oscillates.",
                       [f"Peak {peak:.0f}; {near*100:.0f}% of samples within 1 of peak; CV {cv:.3f}."],
                       ["A genuine cap with rare despawns can look flat too — confirm against a local vanilla baseline."]))
        recs.append("Run the same farm locally on vanilla; compare ceiling flatness.")
    elif plateaued:
        conf = _clamp(0.45 + near * 0.4 - cv * 0.3, 0.35, 0.8)
        hyps.append(_h("effective-cap", f"Effective hostile ceiling around {peak:.0f}", conf,
                       "Hostile count rises quickly then holds near a stable maximum — the classic cap signature.",
                       [f"Reached 90% of peak in first {reach*100:.0f}% of session; peak {peak:.0f}, mean {mean:.1f}."],
                       ["A slow/gappy rise would point to spawn-rate limits instead — not seen here."]))
        recs.append("Increase kill speed; if arrivals rise with it, you were cap-limited.")

    slow_rise = reach > 0.5
    long_gaps = max_gap > 12 or mean_gap > 6
    if (slow_rise or long_gaps) and not hard_limiter:
        conf = _clamp(0.3 + (reach - 0.5) * 0.6 + min(0.3, max_gap / 60.0), 0.3, 0.8)
        facts = [f"Arrivals {arr:.1f}/min; reached 90% of peak after {reach*100:.0f}% of session."]
        if gap_count > 0:
            facts.append(f"Longest gap {max_gap:.0f}s, mean gap {mean_gap:.1f}s, mean burst {mean_burst:.1f}.")
        hyps.append(_h("rare-spawns", "Spawn attempts look infrequent", conf,
                       "Slow growth and/or long empty gaps rather than a fast climb to a ceiling.",
                       facts,
                       ["A low cap reached quickly looks the opposite (fast rise, flat top)."]))
        recs.append("Check spawnable area/lighting; widen platforms or adjust AFK so more chunks are spawnable.")

    if has_kill and delivery is not None and n_arr >= 12:
        reached = summary.get("reachedKillChamberAtRemoval", 0)
        lost = summary.get("lostBeforeKillChamber", 0)
        if delivery < 0.5 or lost > reached * 1.5:
            conf = _clamp(0.4 + (0.5 - delivery), 0.35, 0.8)
            hyps.append(_h("bad-transport", "The bottleneck is delivery, not spawning", conf,
                           "Mobs appear at a reasonable rate but few reach the kill chamber — loss is in transport.",
                           [f"Arrivals {arr:.1f}/min, kill-chamber {kc_arr_min:.1f}/min ({delivery*100:.0f}% delivered).",
                            f"Reached chamber {reached}, lost before it {lost}."],
                           ["If spawns are also low, cap/spawn-rate may dominate over transport."]))
            recs.append("Trace the spawn->kill path for ledges/gaps where mobs are lost.")

    # sticking
    pipeline = [r for r in regions if r.get("category") in ("PATHING", "CHUTE", "SPAWN_PLATFORM")]
    bottleneck = max(pipeline, key=lambda r: r.get("meanDwellSeconds", 0), default=None)
    if bottleneck and bottleneck.get("meanDwellSeconds", 0) > 15 and bottleneck.get("avgOccupancy", 0) > 1 and mean_life > 30:
        conf = _clamp(0.35 + min(0.4, bottleneck["meanDwellSeconds"] / 120.0), 0.35, 0.8)
        hyps.append(_h("sticking", f"Mobs are accumulating in '{bottleneck['name']}'", conf,
                       "One zone holds mobs far longer than a smooth pipeline would; overall lifetimes are high.",
                       [f"'{bottleneck['name']}': mean dwell {bottleneck['meanDwellSeconds']:.0f}s, avg occ {bottleneck['avgOccupancy']:.1f}.",
                        f"Overall mean lifetime {mean_life:.0f}s, p95 {p95_life:.0f}s."],
                       ["High lifetimes can also come from slow killing rather than physical sticking."]))
        recs.append(f"Inspect '{bottleneck['name']}' for spots where mobs stall instead of flowing on.")

    if untracked > 0.35 or far > 0.4:
        conf = _clamp(0.3 + max(untracked, far) * 0.6, 0.3, 0.8)
        hyps.append(_h("tracking-despawn", "Mobs are leaving the tracked area (AFK position / distance)", conf,
                       "Many mobs vanish near the tracking edge or sit far away — AFK point or view distance matters.",
                       [f"{untracked*100:.0f}% removals untracked/unloaded; {far*100:.0f}% of mobs beyond 96 blocks."],
                       ["Untracked vs despawn is hard to separate client-side; verify by changing AFK height/position."]))
        recs.append("Record two AFK positions/heights and compare; big changes implicate tracking/despawn.")

    if "multiplayer" == session.meta.get("connectionType") and (plateaued or arr < 4):
        hyps.append(_h("global-competition", "Result may depend on server population (global competition)", 0.3,
                       "On a shared server the global mob budget is split with other players.",
                       [f"Peak {peak:.0f} at {arr:.1f} arrivals/min on multiplayer."],
                       ["A much better local copy of the farm implicates competition or a server cap."]))
        recs.append("Record at low and high server population; compare arrivals/min and peak.")

    if not regions:
        recs.append("Define farm regions (spawn_platform, pathing, chute, kill_chamber) to unlock delivery/bottleneck diagnostics.")
    recs.append("Record a local vanilla baseline and run `fit` to estimate effective parameters.")

    if not hyps:
        hyps.append(_h("healthy", "No dominant bottleneck detected", 0.5,
                       "The shape doesn't strongly match a single failure pattern this session.",
                       [f"Peak {peak:.0f}, mean {mean:.1f}, arrivals {arr:.1f}/min."],
                       ["Subtle limits may remain; compare against a baseline to be sure."]))

    hyps.sort(key=lambda h: h["confidence"], reverse=True)
    return {"hypotheses": hyps, "recommendations": recs, "limitations": limits}


def _h(hid, title, conf, explanation, facts, alts):
    return {"id": hid, "title": title, "confidence": _clamp(conf, 0, 1),
            "explanation": explanation, "facts": facts, "alternatives": alts}


def confidence_label(c: float) -> str:
    if c >= 0.75:
        return "high"
    if c >= 0.5:
        return "medium"
    if c >= 0.3:
        return "low"
    return "very low"


def _limitations():
    return [
        "The client cannot see rejected spawn attempts, the true server mob-cap, or entities outside tracking range.",
        "'Arrivals' are mobs first seen by the client, conflating spawns with mobs entering tracking range (most reliable AFK).",
        "Disappearance causes are inferred heuristically and are not authoritative.",
        "A single session cannot isolate other players / population; use comparison sessions.",
        "These are hypotheses that best fit the observations, not statements about the server config.",
    ]
