"""Compare two sessions: side-by-side metrics, ratios, and similarity scores.

Reports both a *scale* similarity (do the magnitudes match?) and a *shape*
similarity (does the curve behave the same way once normalised?), because the
project explicitly wants to compare behaviour shape, not just final rate.
"""
from __future__ import annotations

import numpy as np

from . import model
from .session import Session

_METRICS = [
    ("mean_hostile", "Mean hostile"),
    ("p95_hostile", "p95 hostile"),
    ("max_hostile", "Max hostile"),
    ("cv_hostile", "CV hostile"),
    ("arrivals_per_min", "Arrivals/min"),
    ("removals_per_min", "Removals/min"),
    ("mean_lifetime_s", "Mean lifetime (s)"),
    ("p95_lifetime_s", "p95 lifetime (s)"),
]


def _resample(series: np.ndarray, length: int = 100) -> np.ndarray:
    if series.size == 0:
        return np.zeros(length)
    xs = np.linspace(0, 1, series.size)
    xt = np.linspace(0, 1, length)
    return np.interp(xt, xs, series)


def shape_similarity(a: np.ndarray, b: np.ndarray) -> float:
    ra, rb = _resample(a), _resample(b)
    # Normalise each curve by its own max so we compare shape, not scale.
    na = ra / ra.max() if ra.max() > 0 else ra
    nb = rb / rb.max() if rb.max() > 0 else rb
    rmse = float(np.sqrt(np.mean((na - nb) ** 2)))
    if np.std(na) > 0 and np.std(nb) > 0:
        corr = float(np.corrcoef(na, nb)[0, 1])
    else:
        corr = 1.0 if rmse < 1e-9 else 0.0
    corr01 = (corr + 1) / 2
    return float(max(0.0, min(1.0, 0.5 * corr01 + 0.5 * (1 - rmse))))


def compare(a: Session, b: Session) -> dict:
    ma, mb = a.metrics(), b.metrics()
    rows = []
    for key, label in _METRICS:
        va, vb = ma.get(key, 0.0), mb.get(key, 0.0)
        ratio = vb / va if va else float("nan")
        rows.append({"label": label, "a": va, "b": vb, "ratio": ratio})
    scale_sim = (model.score(ma, mb) + model.score(mb, ma)) / 2
    shape_sim = shape_similarity(a.hostile_series(), b.hostile_series())
    return {
        "name_a": a.name,
        "name_b": b.name,
        "rows": rows,
        "scale_similarity": scale_sim,
        "shape_similarity": shape_sim,
        "overall_similarity": 0.5 * scale_sim + 0.5 * shape_sim,
    }
