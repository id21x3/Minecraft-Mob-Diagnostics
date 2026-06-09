# Minecraft Mob Diagnostics

**Client-side observational diagnostics for Minecraft mob systems.**

Mob Diagnostics is a **client-only** Fabric mod for Minecraft **1.21.8** that turns
the vague feeling of *"my farm runs badly"* into a measured, reproducible dataset
and a set of testable hypotheses. It records the mobs your client already sees —
their types, positions, lifecycles, regions, chunk density and distance bands —
and reports rates, distributions, bottlenecks and likely causes. An offline
analyzer then builds charts, compares sessions and estimates an *effective* model
of the server's behaviour.

Its guiding principle is **"observe, never interfere."** It does not require a
server plugin, does not read server config, does not use admin commands, sends no
unusual packets, and changes nothing about how the game plays. Because it only
looks at what the normal client receives, it works the same on Vanilla, Paper,
Purpur, Spigot, Fabric and Forge servers — single-player or public.

> It is **not** a "server config revealer". It cannot see rejected spawn
> attempts, the true mob-cap, or anything outside the client's tracking range.
> Its output is *"the observed behaviour is best explained by hypothesis X (with
> these limits and alternatives)"* — never *"the server config is X"*.

---

## What it measures

**Per entity:** type, id/UUID, position, dimension, chunk, distance to player,
first-seen and last-seen, lifetime, regions visited, whether it reached the kill
chamber, and a *probable* disappearance cause (killed / despawned / untracked).

**Per group / session:** live counts by type and by category (hostile, passive,
water, ambient), mobs per chunk (max & average), distribution by distance bucket
(0–24, 24–32, 32–48, 48–64, 64–96, 96–128, 128+), arrival & removal rates, wave
(burst) sizes, empty-gap distribution between waves, and the lifetime distribution.

**Per farm (with regions defined):** how many mobs spawn on the platforms, how
many reach the kill chamber, how many are lost on the way, where mobs accumulate
(dwell time per zone), and a delivery ratio.

**Indirectly inferred:** a probable effective ceiling, whether the ceiling looks
like a natural cap or a plugin-style limiter, whether spawns or transport are the
bottleneck, and whether AFK position / tracking range is hurting you.

## Working modes

- **Live HUD** — a compact overlay: recording state, duration, visible/hostile
  counts, per-type and per-region counts, arrivals & removals per minute, session
  peak and a plateau hint.
- **Recording** — writes a raw `events.jsonl`, an `aggregates.csv` time series, a
  `summary.json`, and a human-readable `report.md` to disk (local only).
- **Regions** — define farm zones (spawn platform, pathing, chute, kill chamber,
  storage, ignored, test) as one or more boxes; the mod tracks occupancy, flow and
  dwell time per zone.
- **Offline analysis** (the `analyzer/` Python tool) — charts, session comparison,
  similarity scoring, effective-parameter fitting, and anonymized exports.

---

## Requirements

- Minecraft **1.21.8**
- **Fabric Loader** ≥ 0.16 and the **Fabric API** (`0.136.1+1.21.8` or compatible)
- **Java 21** (Minecraft 1.21.8's runtime)

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for 1.21.8.
2. Put the [Fabric API](https://modrinth.com/mod/fabric-api) jar in your `mods/` folder.
3. Put `mob-diagnostics-<version>.jar` (from `build/libs/`, see below) in `mods/`.
4. Launch. The mod is client-side — it never needs to be on the server.

## In-game usage

A typical session: stand at your AFK spot, `/mobdiag start`, wait 15–60 minutes,
`/mobdiag stop`, then read the printed summary and the generated `report.md`.

### Commands (`/mobdiag …`)

| Command | What it does |
|---|---|
| `/mobdiag` or `/mobdiag status` | Show live status |
| `/mobdiag start [name]` | Begin recording (AFK point = your current position) |
| `/mobdiag stop` | Stop, write the report, print a summary |
| `/mobdiag afk` | Reset the AFK point to your current position |
| `/mobdiag note <text>` | Add a timestamped note to the session |
| `/mobdiag hud` | Toggle the HUD |
| `/mobdiag config` | Open the options/control screen |
| `/mobdiag region pos1` / `pos2` | Set a selection corner (block you look at, or your feet) |
| `/mobdiag region pos1 <x> <y> <z>` | Set a corner explicitly |
| `/mobdiag region add <category> <name>` | Add the selection as a box to a region |
| `/mobdiag region addbox <category> <name> <x1 y1 z1 x2 y2 z2>` | Add a box by coordinates |
| `/mobdiag region list` / `remove <name>` / `clear` | Manage regions |

Region categories: `spawn_platform`, `pathing`, `chute`, `kill_chamber`,
`storage`, `ignored`, `test`.

### Keybinds

All shortcuts are **unbound by default** (so the mod never steals a key). Bind them
in *Options → Controls → Mob Diagnostics*: toggle recording, toggle HUD, open the
screen, and set region corners 1 / 2.

### Where data goes

`.minecraft/mobdiag/`:
- `regions.json` — your saved regions
- `sessions/<timestamp>_<name>/` — one folder per recording, containing
  `meta.json`, `events.jsonl`, `aggregates.csv`, `summary.json`, `report.md`

Config lives in `.minecraft/config/mobdiag.json`.

See [docs/DATA_FORMAT.md](docs/DATA_FORMAT.md) for the exact schema and
[docs/USAGE.md](docs/USAGE.md) for a deeper walkthrough.

---

## Offline analyzer

A Python tool that reads a recorded session folder. See
[analyzer/README.md](analyzer/README.md).

```bash
cd analyzer
pip install -r requirements.txt

python -m mobdiag_analyzer report   <session_dir>          # text report + hypotheses
python -m mobdiag_analyzer graphs   <session_dir>          # PNG charts
python -m mobdiag_analyzer compare  <session_a> <session_b># side-by-side + similarity
python -m mobdiag_analyzer fit      <session_dir>          # estimate effective parameters
python -m mobdiag_analyzer anonymize <session_dir> -o <out># shareable, redacted copy
```

No real session yet? Generate a synthetic one:

```bash
python tools/make_sample_session.py /tmp/sample --scenario capped --minutes 25
```

---

## Building from source

Minecraft 1.21.8 and the Loom build plugin both require **Java 21 to run Gradle**
(not just to compile). Point `JAVA_HOME` at a JDK 21 before building:

```bash
# Windows (PowerShell)
$env:JAVA_HOME = "C:\path\to\jdk-21"
./gradlew.bat build

# Linux / macOS
JAVA_HOME=/path/to/jdk-21 ./gradlew build
```

The mod jar is written to `build/libs/mob-diagnostics-<version>.jar`. The toolchain
versions are pinned in [`gradle.properties`](gradle.properties).

---

## Privacy & safety

- All logs are **local by default**. The mod sends no telemetry.
- Reports and exports can be **anonymized** (server descriptor redacted, notes
  removed, coordinates recentred on the AFK point) for sharing.
- Reports clearly separate **facts** (sections 1–13) from **interpretation**
  (hypotheses, suggestions, limits).

Use this only where client-side diagnostic/radar-style mods are allowed. It does
not hide its behaviour, automate gameplay, or provide a PvP advantage.

## Non-goals

Not a PvP radar, xray, anti-cheat bypass, auto-farm bot, kill aura, server
exploit, hidden data-extraction tool, or "magic server-config revealer". It is a
measurement and research instrument.

## License

MIT — see [LICENSE](LICENSE).

## Disclaimer

Not affiliated with, endorsed by, or approved by Mojang Studios or Microsoft.
Minecraft is a trademark of Microsoft Corporation.
