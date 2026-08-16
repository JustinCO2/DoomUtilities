# Doom Utilities — panel design

Supersedes `PRESENTATION.md`. Written after design decisions taken 2026-08-11.

**The organising principle: projected pace is the headline, and every other number earns its place
by explaining how it got there.** If a metric can't be traced to a node on the tree in §2, it
doesn't go in the panel.

---

## 1. The two headline metrics

### Projected final delve

The established model (`deep-delve-pacer`):

```
projected = current_level + (MAX_LOGIN_TICKS - elapsed) / avg_ticks_per_delve
MAX_LOGIN_TICKS = 36000   (6 hours)
```

Two inputs, and only one of them is yours to move:

- `time remaining` — given, not improvable
- `avg_ticks_per_delve` — **the only lever, and therefore the thing the whole panel decomposes**

### Progress toward projected pace

A speedrun split model applied to delves. Given a budget of `median_delve_ticks` per delve, your
budgeted cumulative time at delve *N* is known; the delta against actual is whether you're ahead or
behind.

```
pace delta at delve N = actual_elapsed - (N - 8) x budget_ticks
```

Budget comes from **this run's own median** (the chosen baseline), so the panel measures whether
you're holding the pace you've actually been setting rather than an abstract target.

### A caveat about the projection that should be visible in the UI

A flat running mean assumes delve time is level-independent. Fitting run 2 (delves 9–33) gives a
slope of **+0.61 ticks/level, r=0.23** — too weak to trust, but the projection is violently
sensitive to it. From delve 33 with 3 hours left:

| estimator | projection |
|---|---|
| flat mean (current pacer) | **delve 172** |
| trend-aware linear fit | **delve 145** |

27 levels apart, from an assumption the current data cannot settle. Two consequences:

1. **Show a range, not a point.** `proj 145–172` is honest; `proj 172` is not.
2. **Weight recent delves.** The current pacer averages every delve since 8, so a slow warm-up
   drags the estimate for the rest of the run. A trailing-window median (last 5–10) tracks current
   form and is what "progress toward pace" should budget against.

This is a statement about our estimator, not about how the fight is played.

---

## 2. The metric tree

Everything the panel shows hangs off this. Indentation is "explains".

```
PROJECTED FINAL DELVE                             headline
│
├── time remaining          = 36000 - elapsed     (given)
│
└── EXPECTED TICKS / DELVE                        the lever
    │
    ├── phase durations                           where the time physically goes
    │   ├── start
    │   ├── shield
    │   ├── burrow
    │   ├── post-burrow
    │   └── downtime
    │       └── 3t bow ticks saved                explains why a phase was fast
    │
    └── time lost to damage                       how damage reaches the projection
        ├── recovery ticks (eating / drinking)    [NOT YET RECORDED - see §5]
        └── death                                 terminates the run; projection -> 0

PROGRESS TOWARD PACE                              headline
│
└── cumulative actual - cumulative budget
    ├── which delves lost time                    per-delve delta vs run median
    └── which phases inside them                  per-phase delta vs run median
```

**Damage only reaches the projection through two channels: ticks spent recovering, and ending the
run.** That's the honest causal statement, and it has a sharp consequence — we currently record
damage taken but *not* the ticks spent recovering from it, so the bridge from the damage half of
the panel to the pace half is missing. See §5b.

### What this frame promotes and demotes

- **3t bow gets promoted.** 86 ticks saved this session is a direct reduction in ticks/delve. It
  stops being a separate training stat and becomes a sub-explanation of why a phase was fast.
- **Max hit per source gets cut.** It's a tail statistic that explains nothing on the tree.
- **Raw damage totals get demoted** to context. Damage matters here as tick-cost and death-risk,
  not as a score.
- **Source taxonomy becomes your data, not my inference.** Each `DamageSource` carries a category
  you assign (boss attack / environmental / self-inflicted). Aggregations group by category, so
  reclassifying something — venom as an acid-pool positional cost rather than an incoming attack —
  is a data edit, not a code change.

---

## 3. The panel

### Shared components, three shells

All three layout variants are built from the same four components, so "try everything" costs one
build plus three thin containers, not three panels:

| component | what it is |
|---|---|
| `HeaderBlock` | depth + run elapsed, total damage + hit count |
| `PaceWidget` | projected range, pace delta. Click → timeline switches to time lens |
| `DamageWidget` | damage + hits this run. Click → timeline switches to damage lens |
| `DelveTimeline` | scrolling per-delve rows, rendered in whichever lens is active |

The widgets aren't just links — **clicking one changes what the timeline renders.** The timeline is
the persistent spine; the widgets choose the lens. That keeps everything in one scroll at 225px
(`PluginPanel` is fixed-width; ToA and InfernoStats both live inside it) with no tab-switching cost.

### The timeline, time lens (default)

```
+---------------------------------+
| depth 33  ·  1:47:12            |
| dmg 746   ·  70 hits            |
+---------------------------------+
| [ PACE     proj 145-172    ]    |
| [          -0:24 vs budget ]    |
| [ DAMAGE   746  ·  70 hits ]    |
+---------------------------------+
| d33  1:07.8  -8.4  ▓▓░░▒▒█ [v]  |
| d32  1:17.4  +1.2  ▓▓░░░▒▒█     |
| d31  1:31.2 +15.0  ▓▓▓▓░░▒█ [v] |
+---------------------------------+
| expanded d31:                   |
|   start     0:27.0  +10.2  ███  |
|   shield    0:33.6   +8.4  ██   |
|   burrow    0:23.4   +0.0       |
|   downtime  0:07.2   -3.6       |
|   3t: 2 attempts, 4t saved      |
+---------------------------------+
```

The inline bar is the delve's phase composition — proportions, not absolute width, so rows align.
Deltas are against **this run's median** for that phase.

### The timeline, damage lens

Same rows, same order, re-rendered:

```
| d33  40 dmg  5 hits  ●  · · ·   |
| d32   0 dmg  0 hits             |
| d31  17 dmg  3 hits  ●  ·       |
+---------------------------------+
| expanded d31:                   |
|   shield  unattributed   5      |
|   shield  venom          5      |
|   shield  venom          7      |
|   ---                           |
|   recovery: 0 ticks             |
+---------------------------------+
```

Marks sized by amount and placed by where in the delve they landed, so the row reads as "when did
this hurt" rather than a bare total. The `recovery` line is the bridge back to pace — it is the
number that makes damage matter to the projection.

### Three shells, config-toggled

`DoomUtilitiesConfig` gets a `panelLayout` enum:

- **`TIMELINE`** — the above. Widgets switch the lens, one scroll.
- **`TABS`** — `[RUN] [DAMAGE] [HISTORY]`. History lists every recorded run as summary rows; tap
  one to load it. Cross-run comparison gets dedicated space instead of a dropdown.
- **`FLAT`** — no lens switching. Each expanded delve row shows phase splits *and* that delve's
  hits together. Fewest clicks, longest scroll.

### Cross-run comparison

A run selector in the header loads any past run into the same components. Because the baseline is
*this run's own median*, each run is self-contained and internally consistent; the History shell
compares them on the metrics that survive depth differences:

| run | depth | median delve | pace delta | dmg/delve |
|---|---|---|---|---|

Deliberately **not** mean total time across a run — a run that stopped at delve 15 posts a better
mean than one that reached 33 purely for being shallower.

---

## 4. What must change in the stored data

### 4a. The three files cannot currently be joined — blocking

`delves-*.csv` has **two rows each** for levels 9–15, because one file holds two runs.
`damage-*.csv` keys on delve level. With no run identifier and no delve start tick anywhere, there
is no correct way to attach a damage instance to its delve. Every per-delve view above is blocked
on this.

Add `run_id` (run start timestamp) and `delve_index` (ordinal within run). A run boundary is a
delve level that does not increase.

### 4b. Recovery ticks — the missing bridge

Per §2, damage reaches the projection through ticks spent eating/drinking and through death. We
record the damage and neither consequence. Without recovery ticks the damage half of the panel
cannot connect to the pace half, and the `recovery:` line above has nothing behind it.

Record consumption events (eat/drink animation or inventory delta) with tick and phase. This is now
the highest-value new field, because it's the one the metric tree explicitly demands.

### 4c. Segment absolute start/end ticks

`PhaseSegment` already knows its start tick; it just isn't written out. Persisting it gives every
damage instance a `phase_tick` (offset into its phase), which is what the damage-lens marks are
positioned against.

### 4d. Source category

A `category` on `DamageSource`, set by you. Drives all grouping (§2).

### 4e. Session elapsed + wall clock

Per delve, for locating a moment in a VOD.

### 4f. Store instances, derive aggregates

The delves CSV carries 27 pre-computed damage columns (`dmg_x` / `hits_x` / `max_x` × 9 sources),
**13 of which are permanently zero** — `poison`, `rocks`, `beam`, `larva`, `larva_leaks` never
fire. `DelveRecord` already derives all of them from `damageInstances` at read time, so storing
them is duplication that must be kept in sync, and identifying a new source means adding three
columns and breaking every reader.

Recommend **NDJSON as the canonical store**, one line per delve with segments, damage instances,
consumption events and 3t attempts nested inside:

```json
{"run_id":"2026-08-11_18-58-57","delve_index":24,"level":33,"outcome":"KILLED",
 "start_tick":11196,"session_elapsed":11196,
 "segments":[{"phase":"start","start":11196,"end":11218},
             {"phase":"shield","start":11218,"end":11260}],
 "damage":[{"tick":11232,"phase":"shield","phase_tick":14,
            "source":"projectile","amount":19,"hitsplat":16}],
 "recovery":[{"tick":11240,"phase":"shield","ticks":3,"item":"shark"}]}
```

Nested data is nested — segments, instances and consumption all belong to a delve, and three
parallel CSVs joined on an ambiguous key is exactly what produced 4a. It stays append-safe per
line, so it keeps the crash-resilience CSV has, and no column explosion when a source is
identified. Keep a flat CSV **export** for spreadsheet work; it just stops being the source of
truth.

---

## 5. Build order

1. **Schema (§4a–4f).** 4a blocks everything; 4b is what makes the damage half mean anything under
   this frame.
2. **Pace model.** Trailing-window median, projection range, budget/delta. This is the spine — both
   headline metrics and the tree in §2 come from one class.
3. **Shared components.** `HeaderBlock`, `PaceWidget`, `DamageWidget`, `DelveTimeline` with both
   lenses.
4. **Three shells + `panelLayout` config.** Thin containers over step 3.
5. **Run selector + History.** Cross-run comparison once single-run works.

---

## 6. Open questions for you

- **Recovery ticks:** is eating usually a dedicated tick, or tick-eaten alongside an attack? It
  changes whether recovery is a real time cost or nearly free, and therefore how much weight the
  damage half of the tree deserves.
- **Source categories:** confirm the mapping for §4d — which sources are boss attacks, which are
  environmental/positional, which are self-inflicted.
- **Budget basis:** trailing-window median (tracks current form, moves under you) or whole-run
  median (stable, but a slow start suppresses it all session)? I lean trailing 5–10.
- **Death:** should a run that ended in death be excluded from cross-run baselines, or marked and
  kept?
