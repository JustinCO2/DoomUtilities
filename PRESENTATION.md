# Presenting delve stats — proposals

The CSV is a good substrate and a poor deliverable. This is how to turn it into something a
player can act on.

**Primary metric is `total_ticks`** — the full delve including downtime. Downtime is a real,
variable, controllable cost, so `fight_ticks` alone would flatter a good pre-setup and is only
useful as a breakdown component, never as the headline.

Four things the presentation has to answer:

1. Where am I taking damage, how much, and **how often**
2. What are my per-segment averages
3. How does this run compare to previous runs
4. Which delves were slow, and where do I find them in my footage

---

## Gap in the data we collect today

Two of those four cannot be answered by the current CSV, regardless of how it is displayed.

**Frequency is not recorded.** We store summed damage per source, so `trample=56` could be one
catastrophic hit or four small ones — completely different problems with completely different
fixes. Requirement 1 explicitly asks "how often". *Fix: record a hit count alongside the total
for every source, and the max single hit.*

**There is no way back to the footage.** Requirement 4 needs a timestamp to scrub to. *Fix:
record `session_elapsed` per delve — ticks since the run started — and its wall-clock
equivalent. Scrubbing a VOD to "1:47:12" is the whole feature.*

**No run identity.** Cross-run comparison needs each row to know which session it belongs to.
*Fix: a `run_id` (session start timestamp) column.*

These are cheap and they gate everything below, so they come first regardless of which
presentation is chosen.

---

## Proposal A — RuneLite side panel (live)

Modelled on InfernoStats' `WaveStatsPanel` / `WaveListPanel`: a scrolling list of delves, each
expandable into detail, with a session header on top.

```
+-------------------------------------+
| DOOM UTILITIES          run 14:32   |
| 11 delves - avg 2:04.8 - best 1:58  |
| projected final delve: 47           |
+-------------------------------------+
| d11  2:11.4   +6.6   dmg 23   [v]   |   <- red, slower than average
| d10  2:01.2   -3.6   dmg  0         |   <- green
| d09  1:58.0   -6.8   dmg  8   PB    |
+-------------------------------------+
| expanded d11:                       |
|   start      0:21.6                 |
|   shield     0:29.4                 |
|   burrow     0:27.0                 |
|   post       0:03.6                 |
|   downtime   0:21.0   <- worst      |
|   ---------------------             |
|   trample   15  (1 hit, max 15)     |
|   venom      8  (4 hits, max 3)     |
+-------------------------------------+
```

**Strengths** — live, zero friction, the familiar RuneLite idiom, and the per-delve delta makes
slow delves obvious the moment they happen.
**Weaknesses** — Swing work; a ~230px column is cramped for cross-run comparison; awkward for
anything chart-shaped.

## Proposal B — Chat splits (live, footage-native)

On each delve completion, print one line, the way InfernoStats' `ChatHandler` does:

```
Delve 11: 2:11.4 (+6.6)  fight 1:50.4 | down 0:21.0  dmg 23  [trample 15, venom 8]
```

**Strengths** — trivially cheap, and it solves requirement 4 almost by accident: **the split is
burned into the footage at the exact moment it happened**, so a VOD becomes self-indexing with
no scrubbing maths at all. Works with any recording setup.
**Weaknesses** — ephemeral, no aggregation, adds chat noise. Complements rather than replaces.

## Proposal C — Self-contained HTML report

Generated on demand (or at session end) from the CSVs, written next to them and opened in a
browser. Reads every `delves-*.csv` in the folder, so cross-run comparison is free.

```
  total time per delve, stacked by segment
  ┌───────────────────────────────────────────┐
  │ ▓▓▓░░░▒▒▒██   d09  1:58                   │
  │ ▓▓▓▓░░░▒▒██   d10  2:01                   │
  │ ▓▓▓▓░░░░▒▒▒███ d11 2:11  <- downtime spike│
  └───────────────────────────────────────────┘
    ▓ start  ░ shield  ▒ burrow  █ downtime

  damage by source (this run)      run comparison
  trample  56  ████████            run 14:32  avg 2:04.8  n=11
  venom    68  ██████████          run 11:07  avg 2:12.1  n=23
  proj     24  ███                 run 09:41  avg 2:19.6  n=31
```

**Strengths** — by far the best for requirements 1–3. No layout constraints, real charts,
trivially shareable, and it can highlight outliers automatically ("delve 11 downtime was 3.4σ
above your average").
**Weaknesses** — post-hoc, not live. More code than the others.

## Proposal D — In-game overlay (live pace only)

Extends what Deep Delve Pacer already does with its infobox: current segment and elapsed, pace
against your rolling average, projected final delve at the 6-hour cap.

```
   d12   1:24.6      shield 0:18.2
   pace  -2.4 vs avg     proj: 47
```

**Strengths** — the only option that is actionable *during* a delve.
**Weaknesses** — answers none of requirements 1–4; it is a pacing aid, not analysis.

---

## Recommendation

Build in this order, because each stage is useful on its own and feeds the next:

1. **Data fixes** (hit counts, `session_elapsed`, `run_id`) — everything else depends on them,
   and they are a small change to `DelveRecord` and the writer.
2. **Proposal B, chat splits** — hours of work at most, and it is the only option that makes the
   footage requirement essentially free.
3. **Proposal C, HTML report** — the real analysis surface, and where requirements 1–3 actually
   get answered properly.
4. **Proposal A or D** later, if live feedback turns out to matter. A is the better of the two
   for this use case; D largely duplicates a plugin already installed.

The pairing that matters is **B + C**: B captures the moment in the footage, C explains it
afterwards. A side panel is nice but is the most work for the least unique benefit, since C
covers analysis better and B covers liveness cheaper.
