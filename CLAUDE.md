# CLAUDE.md

Guidance for working in this repository.

## What this is

A **client-only Fabric mod for Minecraft 1.21.8** ("Mob Diagnostics") plus a
**Python offline analyzer**. It records client-observable mob data and turns it
into reports and testable hypotheses. Principle: **observe, never interfere** — no
server side, no game-state changes, no hidden data, local-only output.

## Building (IMPORTANT)

Minecraft 1.21.8 **and Fabric Loom 1.11** both require **Java 21 to run Gradle**
(not just to compile — Loom's plugin classes are Java-21 bytecode). The dev
machine here only had JDK 17, so a JDK 21 was placed at
`C:\Users\creke\.jdks\jdk21\jdk-21.0.11+10`. Build with:

```powershell
$env:JAVA_HOME = "C:\Users\creke\.jdks\jdk21\jdk-21.0.11+10"
.\gradlew.bat build --no-daemon --console=plain
```

Jar → `build/libs/mob-diagnostics-<version>.jar`. Toolchain versions are pinned in
`gradle.properties` (loader 0.19.3, yarn 1.21.8+build.1, loom 1.11-SNAPSHOT,
Fabric API 0.136.1+1.21.8).

## API notes for 1.21.8 (verified against source)

- HUD lives in `net.fabricmc.fabric.api.client.rendering.v1.hud.*`
  (`HudElementRegistry.attachElementBefore(beforeThis, id, element)`,
  `HudElement.render(DrawContext, RenderTickCounter)`). `HudRenderCallback` is
  legacy — don't use it.
- Client commands: `fabric-command-api-v2` (`ClientCommandManager`,
  `FabricClientCommandSource`). Entity events: `ClientEntityEvents.ENTITY_LOAD/UNLOAD`.
- Avoid `Entity.getBlockPos()`; use `BlockPos.ofFloored(x,y,z)`.

## Architecture

- `dev.mobdiag.core.*` — **Minecraft-independent** domain: geometry, enums, stats,
  entity lifecycle + classifier, the `Aggregator` (all live/session stats),
  `SessionSummaryData`, and the `HypothesisEngine`. Unit-testable, mirrored by the
  Python analyzer.
- `dev.mobdiag.record.*` — JSONL/CSV/summary/report writers.
- `dev.mobdiag.report.ReportGenerator` — the 16-section Markdown report.
- `dev.mobdiag.region.*` — region persistence + selection.
- `dev.mobdiag.client.*` — the **Fabric edge**: `DiagnosticsService` (collector +
  session controller), HUD, commands, keybinds, config screen.
- `dev.mobdiag.MobDiagnosticsClient` — `ClientModInitializer` entrypoint.
- `analyzer/` — Python package `mobdiag_analyzer` (report/graphs/compare/fit/anonymize)
  + `tools/make_sample_session.py` for synthetic data.

Keep `core` free of Minecraft imports — the Fabric layer converts MC entities into
`EntitySnapshot`s at the edge.

## Testing the analyzer

```bash
python analyzer/tools/make_sample_session.py exports/s --scenario capped --minutes 25
PYTHONPATH=analyzer python -m mobdiag_analyzer report exports/s
```
(numpy + matplotlib required; `exports/` is gitignored.)
