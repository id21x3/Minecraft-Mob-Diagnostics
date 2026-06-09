"""Small statistical helpers, mirroring the mod's Java `Stats` for parity."""
from __future__ import annotations

import numpy as np


def mean(values) -> float:
    a = np.asarray(values, dtype=float)
    return float(a.mean()) if a.size else 0.0


def percentile(values, p: float) -> float:
    a = np.asarray(values, dtype=float)
    return float(np.percentile(a, p)) if a.size else 0.0


def std(values) -> float:
    a = np.asarray(values, dtype=float)
    return float(a.std(ddof=1)) if a.size > 1 else 0.0


def cv(values) -> float:
    a = np.asarray(values, dtype=float)
    m = a.mean() if a.size else 0.0
    return float(a.std(ddof=1) / m) if a.size > 1 and m > 0 else 0.0


def safe_div(a: float, b: float, default: float = 0.0) -> float:
    return a / b if b else default


def near_peak_fraction(values, peak: float) -> float:
    a = np.asarray(values, dtype=float)
    if a.size == 0 or peak <= 0:
        return 0.0
    return float(np.count_nonzero(a >= peak - 1) / a.size)


def reach_fraction(values, peak: float, frac_of_peak: float = 0.9) -> float:
    """Fraction of the series elapsed before first reaching `frac_of_peak` of peak."""
    a = np.asarray(values, dtype=float)
    if a.size == 0 or peak <= 0:
        return 1.0
    idx = np.argmax(a >= frac_of_peak * peak)
    # argmax returns 0 if condition never true; guard that.
    if a[idx] < frac_of_peak * peak:
        return 1.0
    return float(idx / a.size)
