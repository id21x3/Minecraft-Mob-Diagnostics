# Repository setup plan

Recommended repository metadata:

- Owner: `id21x3`
- Repository name: `minecraft-mob-diagnostics`
- Display title: `Minecraft Mob Diagnostics`
- Description: `Client-side observational diagnostics for Minecraft mob systems, farms, spawn behavior, and mobcap hypotheses.`
- Visibility: public
- Default branch: `main`
- License: MIT
- Wiki: disabled
- Projects: disabled initially
- Issues: enabled
- Discussions: optional, enable after the first public planning thread

Recommended topics:

```text
minecraft
minecraft-mod
client-side
technical-minecraft
mob-farms
spawn-rates
mobcap
diagnostics
telemetry
jsonl
```

## Why MIT

MIT is recommended for the initial public release because it is simple, familiar in the Minecraft modding ecosystem, and permissive enough for Fabric/Forge/NeoForge ports, offline analyzers, and community tools. A copyleft license would not reliably prevent misuse as a cheat, so the safety boundary should be enforced through project scope, review policy, documentation, and distribution choices rather than license text alone.

## Create and publish with GitHub CLI

From this folder:

```bash
git init -b main
git add .
git commit -m "Initialize repository metadata"

gh repo create id21x3/minecraft-mob-diagnostics \
  --public \
  --description "Client-side observational diagnostics for Minecraft mob systems, farms, spawn behavior, and mobcap hypotheses." \
  --source=. \
  --remote=origin \
  --push

gh repo edit id21x3/minecraft-mob-diagnostics \
  --enable-issues=true \
  --enable-wiki=false \
  --enable-projects=false \
  --add-topic minecraft \
  --add-topic minecraft-mod \
  --add-topic client-side \
  --add-topic technical-minecraft \
  --add-topic mob-farms \
  --add-topic spawn-rates \
  --add-topic mobcap \
  --add-topic diagnostics \
  --add-topic telemetry \
  --add-topic jsonl
```

If GitHub CLI does not support topic editing in your installed version, add topics manually in the repository About panel.

## Suggested labels

Create these labels after publishing:

```bash
gh label create "type: bug" --color "D73A4A" --description "Something is broken"
gh label create "type: feature" --color "A2EEEF" --description "New feature or capability"
gh label create "type: research" --color "5319E7" --description "Diagnostic logic, modeling, calibration, or experiments"
gh label create "type: docs" --color "0075CA" --description "Documentation improvements"
gh label create "area: collector" --color "C5DEF5" --description "Client-side entity observation"
gh label create "area: recorder" --color "C5DEF5" --description "Session files, JSONL, CSV, metadata"
gh label create "area: hud" --color "C5DEF5" --description "Live overlay and in-game UX"
gh label create "area: analyzer" --color "C5DEF5" --description "Offline analysis and reports"
gh label create "safety" --color "B60205" --description "Privacy, anti-cheat, server-policy, or abuse-risk concern"
gh label create "good first issue" --color "7057FF" --description "Small, well-scoped starter task"
```

## Suggested first milestones

- `MVP`: start/stop recording, visible mob counts, hostile totals, radius buckets, chunk counts, lifecycle first/last seen, JSONL export, simple HUD, basic report.
- `v2`: user regions, kill chamber tracking, lifecycle classification, session comparison, graphs, report export, simple hypothesis diagnostics.
- `v3`: local Paper calibration, parameter grid search, similarity score, experiment templates, anonymized report format.

## Branch protection recommendation

After the first implementation commit, enable branch protection for `main`:

- require pull request before merge;
- require at least one approval;
- require status checks once CI exists;
- disallow force pushes;
- allow squash merge as the default merge strategy.

## First public issue draft

Title:

```text
Define MVP data model and session event schema
```

Body:

```markdown
The MVP needs a minimal event model before implementation starts.

Scope:
- session metadata;
- entity first-seen event;
- entity tick/update sample;
- entity last-seen event;
- aggregate snapshot event;
- radius bucket counts;
- chunk density counts.

Constraints:
- use only client-visible data;
- keep logs local by default;
- avoid server-identifying data unless explicitly configured;
- distinguish observed facts from inferred causes.
```
