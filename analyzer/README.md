# Mob Diagnostics — offline analyzer

The "Research Mode" of the project. It reads a session folder written by the mod
(`meta.json`, `events.jsonl`, `aggregates.csv`, `summary.json`) and never touches
a server — it only reasons about what the client already recorded.

## Install

```bash
cd analyzer
pip install -r requirements.txt   # numpy + matplotlib
```

Requires Python 3.9+.

## Commands

Run as a module (`-m`) from the `analyzer/` directory, or set
`PYTHONPATH=analyzer`:

```bash
python -m mobdiag_analyzer report    <session_dir> [-o report.txt]
python -m mobdiag_analyzer graphs    <session_dir> [-o out_dir]
python -m mobdiag_analyzer compare   <session_a> <session_b>
python -m mobdiag_analyzer fit       <session_dir> [--runs N] [--quick]
python -m mobdiag_analyzer anonymize <session_dir> -o <out_dir>
```

- **report** — the 16-section text report plus ranked hypotheses (a superset of
  the in-game `report.md`).
- **graphs** — PNG charts: live mobs over time, mobs by type over time,
  arrivals/removals per minute, lifetime histogram, zone occupancy over time,
  radius distribution, burst-size & empty-gap distributions, and a spawn-location
  heatmap. Written to `<session_dir>/graphs/` by default.
- **compare** — two sessions side by side, with `B/A` ratios and two similarity
  scores: **scale** (do the magnitudes match?) and **shape** (does the curve
  behave the same once normalised?). Use it for local-vs-server, AFK-A-vs-B,
  solo-vs-populated, etc.
- **fit** — grid-searches an *effective* model (effective cap, spawn interval,
  pack/area factor, removal latency) whose statistics best match the recording,
  and prints the best fit plus close alternatives with a fit score. This is an
  effective model, **not** the server's real config.
- **anonymize** — writes a shareable copy: server descriptor redacted, notes
  removed, all coordinates recentred so the AFK point is the origin (shape and
  heatmaps still work, absolute location is hidden).

## Try it without the mod

Generate a synthetic session (uses the same effective model the fitter searches):

```bash
python tools/make_sample_session.py /tmp/capped --scenario capped --minutes 25
python tools/make_sample_session.py /tmp/fast   --scenario fast   --minutes 25
python -m mobdiag_analyzer report  /tmp/capped
python -m mobdiag_analyzer compare /tmp/capped /tmp/fast
python -m mobdiag_analyzer fit     /tmp/capped --quick
```

## The effective model

`model.py` simulates a minimal system: every `spawn_interval` seconds it adds up to
`pack_size` mobs while below `cap`, and each mob is removed after an exponential
delay with mean `removal_latency`. This reproduces the *shapes* the project cares
about — fast rise to a flat top (cap), slow rise / long gaps (rare spawns), etc.
The fitter scores candidates on mean / p95 / max live count and arrival & removal
rates. Treat close-scoring candidates as equally plausible.
