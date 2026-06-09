# Usage guide

A practical walkthrough, organised around the project's typical scenarios.

## 0. The basic loop

1. Stand at the AFK spot you want to test.
2. `/mobdiag start wither-skeletons` (the name is optional).
3. Stay AFK for 15–60 minutes. Watch the HUD if you like.
4. `/mobdiag stop`.
5. Read the chat summary; open the printed `report.md` for the full picture.
6. (Optional) Run the offline analyzer for charts, comparison and parameter fitting.

The longer the session, the more stable the rates and percentiles. Under ~90 s or
fewer than ~8 mobs the analysis will say *"not enough data"*.

## 1. Check a farm (e.g. wither-skeleton)

Just run the basic loop. The report tells you the average and peak hostile count,
how many mobs appeared, how many reached the kill chamber, how many were lost, the
lifetime distribution, and the most likely bottleneck — with a leading hypothesis.

To measure delivery and bottlenecks, define regions first (section 5).

## 2. Compare local vs public server

1. Build the same farm locally; record a session on Vanilla/Paper defaults.
2. Record a session on the public server, same AFK spot and duration.
3. `python -m mobdiag_analyzer compare <local_dir> <server_dir>`.

You'll get ratios like *"the local default gives 5× the arrivals/min"* plus a shape
similarity. Then `fit` each session to see, e.g., *"the public server looks like an
effective cap ≈ 10."*

## 3. Test AFK position / height

Record several sessions at different AFK heights or positions (use `/mobdiag afk`
to mark the spot, or just stand there at `start`). Compare them: the best point is
the one with the highest *sustained* arrival rate to the kill chamber, not the one
that looks busiest. A big change between positions points to tracking/despawn
sensitivity.

## 4. Diagnose mob transport ("spawns fine, drops low")

Define regions for the spawn platforms and the kill chamber (section 5). If
arrivals are healthy but the **delivery ratio** is low and hostiles are *lost
before the kill chamber*, the bottleneck is transport, not spawning — and the
report will say so and point at the zone with the highest dwell time.

## 5. Defining regions

Two ways to set the two selection corners:

- **By looking:** point at a block and `/mobdiag region pos1`, point at the
  opposite corner and `/mobdiag region pos2`. (Or bind the keys in Controls.)
- **By coordinates:** `/mobdiag region pos1 10 64 -30`.

Then commit the box to a named region with a category:

```
/mobdiag region add spawn_platform platforms
/mobdiag region add kill_chamber  killchamber
/mobdiag region add pathing       chute-top
```

A region can have multiple boxes — repeat `add` with the same name. Manage with
`/mobdiag region list | remove <name> | clear`. Categories: `spawn_platform`,
`pathing`, `chute`, `kill_chamber`, `storage`, `ignored`, `test`.

Defining a `kill_chamber` unlocks the delivery-ratio and "lost before kill chamber"
metrics; pipeline regions (`pathing`, `chute`, `spawn_platform`) unlock dwell-time
bottleneck detection.

## 6. Reading the report

- **Sections 1–13 are facts.** Counts, rates, distributions, zone occupancy.
- **Section 14 is interpretation:** ranked hypotheses, each with a confidence, the
  observations that support it, and the alternatives it competes with.
- **Section 15** suggests the next experiment to run.
- **Section 16** lists the limits that bound every conclusion.

Common shapes (from the hypotheses): a **fast rise to a flat top** = a cap; a
**slow rise or long empty gaps** = rare spawns; **good spawns but low kill-chamber
arrivals** = transport; **high lifetime + zone accumulation** = sticking; an
**unnaturally flat ceiling** = a plugin-style limiter.

## 7. Sharing results

`python -m mobdiag_analyzer anonymize <session_dir> -o <out>` produces a copy with
the server redacted and coordinates recentred on the AFK point, so you can share
the shape of the data without revealing where (or on which server) it was recorded.
