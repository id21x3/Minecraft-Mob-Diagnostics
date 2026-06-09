"""Command-line interface: report | graphs | compare | fit | anonymize."""
from __future__ import annotations

import argparse
import os
import sys

from . import __version__


def main(argv=None) -> int:
    # Unicode (sparklines, histograms) must survive a legacy Windows console.
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8")
        except Exception:
            pass

    parser = argparse.ArgumentParser(
        prog="mobdiag-analyze",
        description="Offline analyzer for Mob Diagnostics sessions.")
    parser.add_argument("--version", action="version", version=f"%(prog)s {__version__}")
    sub = parser.add_subparsers(dest="cmd", required=True)

    pr = sub.add_parser("report", help="Print a text report for a session")
    pr.add_argument("session")
    pr.add_argument("-o", "--out", help="Write the report to a file instead of stdout")

    pg = sub.add_parser("graphs", help="Render charts (PNG) for a session")
    pg.add_argument("session")
    pg.add_argument("-o", "--out", default=None, help="Output directory (default: <session>/graphs)")

    pc = sub.add_parser("compare", help="Compare two sessions")
    pc.add_argument("session_a")
    pc.add_argument("session_b")

    pf = sub.add_parser("fit", help="Fit an effective model to a session")
    pf.add_argument("session")
    pf.add_argument("--runs", type=int, default=3, help="Sim runs averaged per grid point")
    pf.add_argument("--quick", action="store_true", help="Coarser grid (faster)")

    pa = sub.add_parser("anonymize", help="Write an anonymized copy of a session")
    pa.add_argument("session")
    pa.add_argument("-o", "--out", required=True, help="Destination directory")

    args = parser.parse_args(argv)

    if args.cmd == "report":
        return _cmd_report(args)
    if args.cmd == "graphs":
        return _cmd_graphs(args)
    if args.cmd == "compare":
        return _cmd_compare(args)
    if args.cmd == "fit":
        return _cmd_fit(args)
    if args.cmd == "anonymize":
        return _cmd_anonymize(args)
    return 2


def _load(path):
    from .session import Session
    if not os.path.isdir(path):
        print(f"error: not a session directory: {path}", file=sys.stderr)
        sys.exit(2)
    return Session.load(path)


def _cmd_report(args) -> int:
    from . import report
    text = report.render(_load(args.session))
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            f.write(text)
        print(f"Wrote {args.out}")
    else:
        print(text)
    return 0


def _cmd_graphs(args) -> int:
    from . import graphs
    session = _load(args.session)
    outdir = args.out or os.path.join(args.session, "graphs")
    written = graphs.generate_all(session, outdir)
    print(f"Wrote {len(written)} chart(s) to {outdir}:")
    for w in written:
        print(f"  - {os.path.basename(w)}")
    return 0


def _cmd_compare(args) -> int:
    from . import compare
    a = _load(args.session_a)
    b = _load(args.session_b)
    res = compare.compare(a, b)
    print(f"Comparison: A='{res['name_a']}'  vs  B='{res['name_b']}'\n")
    print(f"{'Metric':<20}{'A':>12}{'B':>12}{'B/A':>10}")
    print("-" * 54)
    for r in res["rows"]:
        ratio = "n/a" if r["ratio"] != r["ratio"] else f"{r['ratio']:.2f}x"
        print(f"{r['label']:<20}{r['a']:>12.2f}{r['b']:>12.2f}{ratio:>10}")
    print("-" * 54)
    print(f"Scale similarity:   {res['scale_similarity']*100:5.1f}%")
    print(f"Shape similarity:   {res['shape_similarity']*100:5.1f}%")
    print(f"Overall similarity: {res['overall_similarity']*100:5.1f}%")
    return 0


def _cmd_fit(args) -> int:
    from . import model
    session = _load(args.session)
    print(f"Fitting effective model to '{session.name}' (this runs many simulations)...")
    res = model.fit(session, runs=args.runs, quick=args.quick)
    if not res["ok"]:
        print(res["reason"])
        return 1
    b = res["best"]
    o = res["observed"]
    print(f"\nObserved: mean {o['mean_hostile']:.1f}, p95 {o['p95_hostile']:.0f}, "
          f"max {o['max_hostile']:.0f}, arrivals {o['arrivals_per_min']:.1f}/min, "
          f"removals {o['removals_per_min']:.1f}/min\n")
    print("Best-fit effective model:")
    print(f"  effective cap            ~ {b['cap']:.0f}")
    print(f"  effective spawn interval ~ {b['spawn_interval_s']:.0f} s")
    print(f"  effective pack/area      ~ {b['pack_size']:.0f} mobs/attempt")
    print(f"  effective removal latency~ {b['removal_latency_s']:.0f} s")
    print(f"  fit score                  {b['score']*100:.1f}%")
    print("\nTop candidates (cap / interval / pack / latency / score):")
    for c in res["candidates"]:
        print(f"  cap {c['cap']:>4.0f} | int {c['spawn_interval_s']:>4.0f}s | "
              f"pack {c['pack_size']:>3.0f} | lat {c['removal_latency_s']:>5.0f}s | {c['score']*100:5.1f}%")
    print("\nInterpretation: the observed behaviour is best explained by the parameters above. "
          "This is an effective model, not the server's real config; treat close-scoring "
          "alternatives as equally plausible.")
    return 0


def _cmd_anonymize(args) -> int:
    from . import anonymize
    dst = anonymize.anonymize(args.session, args.out)
    print(f"Wrote anonymized session to {dst}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
