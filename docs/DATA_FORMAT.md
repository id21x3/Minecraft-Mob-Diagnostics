# Data format

Everything is written locally under `.minecraft/mobdiag/`. A session folder
(`sessions/<timestamp>_<name>/`) contains the files below. The format is stable and
documented so anyone can analyse it with their own tools — transparency is a
project goal.

## `meta.json`

Session description (also used by reports and the analyzer):

| Field | Meaning |
|---|---|
| `sessionId`, `name` | identifiers |
| `serverDescriptor` | `"singleplayer"` or the server address (redacted when anonymized) |
| `connectionType` | `singleplayer` / `multiplayer` |
| `dimension` | e.g. `minecraft:overworld` |
| `afkX/Y/Z`, `afkPointSet` | observation point |
| `startEpochMs`, `stopEpochMs` | wall-clock bounds |
| `farmMode`, `notes` | free-form user labels |
| `minecraftVersion`, `modVersion` | versions |
| `renderDistanceChunks`, `simulationDistanceChunks` | client view settings |
| `anonymized` | whether coordinates/server were redacted |

## `events.jsonl`

One JSON object per line. Every object has `type` and `t` (epoch ms).

| `type` | Key fields |
|---|---|
| `session_start` | `name`, `dimension` |
| `arrival` | `id`, `uuid`, `entity` (type id), `category`, `x`,`y`,`z`, `dim`, `dist` |
| `removal` | `id`, `entity`, `category`, `lifetime_s`, `observed_ticks`, `last_x/y/z`, `last_dist`, `max_speed`, `cause`, `confidence`, `reason`, `reached_kill_chamber`, `zones[]` |
| `region_enter` / `region_exit` | `id`, `entity`, `category`, `region`, `region_category` |
| `aggregate` | `t_s`, `total`, `hostile`, `passive`, `water`, `ambient`, `misc`, `other`, `max_chunk`, `distinct_tracked`, `arrivals_per_min`, `removals_per_min`, `by_type{}`, `by_region{}`, `by_radius{}` |
| `note` | `text` |
| `session_stop` | `duration_s` |

`arrival` = the first tick the client saw the entity (a spawn **or** a mob entering
tracking range — most reliable while AFK). `cause` is a heuristic
(`KILLED` / `DIED_ELSEWHERE` / `DESPAWNED` / `UNTRACKED` / `UNKNOWN`) with a
`confidence` in 0–1.

## `aggregates.csv`

The periodic live time series (default every 5 s). Header:

```
t_ms,t_s,total,hostile,passive,water,ambient,misc,other,max_chunk,distinct_tracked,arrivals_per_min,removals_per_min
```

## `summary.json`

The full session roll-up (also the input to the in-game report and the analyzer).
Notable keys: `observedSeconds`, `arrivalsPerMinute`, `removalsPerMinute`,
`sessionPeakHostile`, `killChamberArrivals(+PerMinute)`,
`reachedKillChamberAtRemoval`, `lostBeforeKillChamber`, `avgByType`/`maxByType`,
`avgByCategory`/`maxByCategory`, `avgByRadius`/`maxByRadius`, `disappearanceCauses`,
`regions[]` (per-zone `avgOccupancy`, `maxOccupancy`, `enterCount`, `exitCount`,
`distinctVisitors`, `meanDwellSeconds`), `lifetimeSamples[]`, `lifetimeHistogram[]`,
`burstSizeHistogram[]`, `gapSecondsHistogram[]`, `hostileSeries[]`, `totalSeries[]`.

Histogram bins are objects: `{ "start": n, "end": n, "count": n }`.

## `report.md`

The generated 16-section human report. Sections 1–13 are observed facts; section 14
onward is interpretation (hypotheses, recommended experiments, limitations).

## `regions.json` (in `mobdiag/`, not per-session)

```json
{ "regions": [ { "name": "killchamber", "category": "KILL_CHAMBER",
                 "boxes": [[x1,y1,z1,x2,y2,z2]] } ] }
```
