# Doom Utilities — Deep Delve Stats: implementation plan

Scope: from **delve 9 onward** (deep delves only), record per-delve statistics — phase-by-phase
timing, running averages, and damage taken broken down by source — and write them to a log.

Goal context: a 6-hour login cap means the record is set by whoever kills fastest *on average*
while surviving. So the numbers that matter are per-phase durations, their averages, and where
damage is coming from.

---

## 1. What the reference plugins give us

### Deep Delve Pacer (`DustinKieler/deep-delve-pacer`)

Small and directly relevant. Confirmed reusable facts:

| Fact | Value | Source |
|---|---|---|
| Deep delve region id | `14180` | `DEEP_DELVE_REGION_ID` |
| Delve completion message | `Delve level: 8 duration:` then `Delve level: 8+ (N) duration:` | `LEVEL_END_PATTERN` |
| 6-hour cap in ticks | `36000` | `MAX_LOGIN_TICKS` |
| Deep delves start at | 9 | `FIRST_DEEP_DELVE` |

Also worth copying: it tracks its own `ticksSinceLogin` rather than `client.getTickCount()`,
because the client's counter increments *after* events are posted. We need the same discipline —
every timing measurement here is tick-based, and off-by-one on phase boundaries is the whole game.

We already use the completion-message regex in `DelveTracker`.

### InfernoStats (`InfernoStats/InfernoStats`)

Not mechanically relevant to Doom, but the **shape** of the solution is exactly what we want:

- `Wave` model holding `start`, `duration`, `damageTaken`, `idleTicks`, `state`
- A `WaveHandler` that owns the list and serialises it
- Output to `RUNELITE_DIR/inferno-stats/<username>/<location>/<file>.csv`
- Split/pace comparison against configured target times
- Events (`WaveStartedEvent`, `WaveFinishedEvent`) posted on the event bus to decouple
  tracking from display

Its damage tracking is one line — `hitsplat.isMine()` and add to a total. **We need far more
than that**, which is the hard part of this project (§4).

Adopt: the model/handler/serialiser split, the events, and the file layout convention.

### ToA Mistake Tracker (`QuestingPet/ToaMistakeTracker`)

The most valuable reference of the three. It solves *exactly* our hard problem — attributing a
hitsplat to the specific mechanic that caused it — and its architecture is worth copying
closely.

Patterns to adopt:

- **`AppliedHitsplatsTracker`** — a per-tick count of hitsplats per player which detectors
  **consume**. Each detector "claims" a hitsplat; `popHitsplatForRaider` decrements it. This is
  precisely the reconciliation invariant proposed in §4: anything left unclaimed at end of tick
  is unattributed, and can be logged as such rather than silently lost.
- **Delayed hazard tiles** — `FALLING_BOULDER_GRAPHICS_IDS = {2250: 6, 2251: 4}` maps a
  graphics-object id to *how many ticks later* its hit lands. On spawn it registers the tile as
  dangerous at `tick + delay`; on that tick it checks whether the player is standing there.
  `InstantHitTilesTracker` / `DelayedHitTilesTracker` are the two variants. This is the right
  shape for the Doom's falling rocks.
- **Damage thresholds as a disambiguator** — where two mechanics share a signal, magnitude
  separates them (`PROJECTILE_BOULDER_DAMAGE_THRESHOLD = 15`, chosen because handled hits deal
  ~4 and failed ones ~40).
- **Per-mechanic detector classes** with a common base, registered in a manager.

Also worth heeding: the author's comment on the Ba-Ba room — *"By far the hardest to detect
mistakes for... Oh man what a nightmare."* Mechanic attribution genuinely is fiddly and
per-mechanic, which is why §4 is built on recorded data rather than inference.

---

## 2. Fight structure — resolved

Five segments per delve: **Start, Shield, Burrow, Post-Burrow, Downtime.** The volatile-earth /
shockwave phase is *not* its own segment; it falls inside whichever segment it occurs in.

**The order is not fixed, and the rotation can loop.** Two confirmed deviations from the happy
path, both rare for a max-gear player but real:

1. A volatile-earth phase can occur **before** the shield, if damage output failed to trigger
   the shield first. So Start does not always end at the shield.
2. The boss is almost always dead before the rotation loops back to shield after the
   post-burrow volatile-earth phase — but it **does** happen occasionally.

Therefore the tracker must be **event-driven, not a fixed sequence**. Segments are appended as
transitions are observed, and a delve holds a *list* of segments rather than five named slots.
A second shield in one delve appends a second Shield segment; averages are computed per segment
occurrence. This degrades correctly to the common one-cycle case while never mis-recording the
rare one.

### Phase detection signals

Tracking is already keyed by NPC index, and `DoomData` already knows the three forms:

| Segment | Enter signal | Confidence |
|---|---|---|
| Start | First tick the player can act in the new depth | needs signal (Q3) |
| Shield | NPC id becomes `14708` (shielded) | **high** — already handled |
| Burrow | NPC id becomes `14709` (burrowed) | **high** — already handled |
| Post-Burrow | NPC id returns to `14707` from `14709` | **high** |
| Downtime | Boss death (`npcUtil.isDying()` / despawn) | **high** — already handled |

The form transitions are the reliable part: they arrive as `NpcChanged` events we already
subscribe to. Only the Start boundary needs new work.

### Downtime is load-bearing

Downtime runs from **boss death until the player can act at the next depth**, and deliberately
includes:

- the post-death orb mechanic (clearing the room)
- descending
- **time lost to not clicking the descent dialogue promptly**

That last point resolves the timer-start question: dialogue reaction time is a real cost and
belongs in Downtime, not excluded from the run. Start therefore begins on the first tick the
player is capable of acting. If that exact tick proves undetectable, the fallback is to let
Downtime end at the descent message and bundle the dialogue time into Start instead — the total
is unaffected either way, only the split between the two segments moves.

---

## 3. Architecture

New classes, alongside the existing predicted-death code:

```
com.doomutilities
  DoomUtilitiesPlugin        existing; add the new handlers
  DoomData                   existing; gains phase + damage-source id tables
  stats/
    DelveRecord              one delve: level, phase durations, damage breakdown, totals
    PhaseSegment             one phase: type, startTick, endTick
    DelvePhase               enum: DESCENT, SHIELD, BURROWED, POST_BURROW, DOWNTIME
    PhaseTracker             the state machine; consumes NpcChanged/ChatMessage/GameTick
    DamageAttributor         classifies each hitsplat on the player into a source
    DamageSource             enum: PROJECTILE_MAGIC/RANGED/MELEE, ROCKS, VENOM, POISON,
                             TRAMPLE, BEAM_CANNON, TONGUE, LARVA, SELF_DIVINE, UNATTRIBUTED
    DelveStatsWriter         CSV/JSON serialisation to disk
    DelveStatsAggregator     running averages across the session
```

`PhaseTracker` and `DamageAttributor` are the only genuinely hard pieces. Everything else is
bookkeeping.

Output path, following the InfernoStats convention:

```
<RUNELITE_DIR>/doom-utilities/<username>/<yyyy-MM-dd HH-mm-ss>-deep-delves.csv
```

---

## 3a. Empirical findings — discovery run 2026-08-08

Source: `discovery-2026-08-08_02-05-31.tsv`, 26,250 lines, 9 Doom spawns (delves 3 → 8+(10)),
including two back-to-back deep delves. Everything below is **observed**, not inferred.

### NPC ids — all confirmed

| Id | Name | Notes |
|---|---|---|
| 14707 | Doom of Mokhaiotl | standard form |
| 14708 | Doom of Mokhaiotl (Shielded) | shield phase |
| 14709 | Doom of Mokhaiotl (Burrowed) | car phase |
| 14711 | Demonic range larva | |
| 14712 | Demonic magic larva | |
| 14713 | Demonic melee larva | most common (25 spawns) |
| 14789 | Giant demonic magic larva | |
| 14714 | Volatile earth | 88 spawns — the shockwave hazard |
| 14715 | Earthen shield | spawns with the shield phase |

**Each delve spawns a Doom with a new NPC index** (55270, 57263, 59542, …). That is a clean
per-delve identity, better than trying to infer delve boundaries from the boss alone.

### Chat messages — richer than assumed

Three distinct messages, all `GAMEMESSAGE` except the box:

```
<col=ff3045>Delve level: 4</col>                                     <- new delve STARTS
<col=ff3045>Delve level: 8+ (9)</col>                                <- deep delve STARTS
Delve level: 4 duration: <col=ff3045>1:03.00</col>. Personal best: … <- delve COMPLETE
Delve level: 8+ (9) duration: <col=ff3045>1:28.20</col>. …           <- deep delve COMPLETE
You jump further into the burrow...                                  <- ChatMessageType.MESBOX
```

Two consequences:

1. **There is an explicit delve-start message**, not just a completion one. The Pacer only used
   completions because it only needed durations. We get exact delve boundaries for free.
2. **The game already reports each delve's duration and your personal best.** We should parse
   and record it — it is an independent check on our own tick counting, and any disagreement
   means our phase boundaries are wrong.

The descent prompt is `ChatMessageType.MESBOX`, which resolves the Start-boundary question
without needing a widget id. Note it appears **twice** (e.g. ticks 106 and 109), so it must be
debounced.

Observed delve durations: 1:04.80, 1:03.00, 1:03.00, 1:11.40, 1:16.80, 1:21.00, 1:28.20, 1:18.60.

### Hitsplat types on the player — only three occur

| Type | Constant | Count | Meaning |
|---|---|---|---|
| 12 | `BLOCK_ME` | 121 | zero-damage / blocked; ignore entirely |
| 16 | `DAMAGE_ME` | 12 | **all real damage**, 279 total |
| 5 | `VENOM` | 7 | 41 total, max 7 per tick — matches the wiki |

**This kills the hope that hitsplat colour distinguishes mechanics.** Every non-venom damage
source arrives as plain `DAMAGE_ME`. Same-tick correlation is mandatory.

### Divine potion self-damage — solved

Rule: **a chat message starting `You drink some of your divine` marks that tick; any damage on
it is self-inflicted and excluded from the run total.**

Verified against every occurrence — the drink message lands on exactly the same tick as the
10-damage hitsplat, all three times (788, 791, 1865):

```
[788] CHAT  You drink some of your divine ranging potion.   +   10 damage, same tick
```

Spot-anim `560` and animation `829` also co-occur, and an earlier draft gated on all three.
**That was rejected deliberately**: extra conditions here add no discriminating power — nothing
else produces that chat line — while giving the rule three ways to break instead of one. The
chat message alone is both sufficient and the most stable of the signals.

Note the drink message also appears at ticks 265, 856 and 1358 with no matching hitsplat, because
those were outside the delve region where hitsplats are not recorded. Harmless: the rule only
ever *excludes* a hitsplat that actually exists.

### Projectiles aimed at the player

Six ids, in two clear triads: **2487, 2488, 2489** and **3378, 3379, 3380**. Each carries
`remainingCycles` in multiples of 30, giving landing tick directly (`remainingCycles / 30`),
and they arrive up to 3 ticks ahead — enough lead time to register a delayed hit like ToA does.

Triads of three strongly suggest the wiki's magic / ranged / melee colour split, but which id
maps to which style is **not yet established**.

### Player impact spot-anims on damage ticks

| Graphic | Seen with | Hypothesis |
|---|---|---|
| 2490 | 9 dmg | one attack style |
| 2491 | 35, 21, 40, 29 dmg | another style, or trample (40 matches the wiki's deep-delve trample) |
| 2492 | 59, 23 dmg | another style |
| 1116 | 20, 23, 29 dmg | appears *alongside* 2491/2492 — possibly a secondary effect |
| 3366 | 9 dmg | co-occurs with 2490 |
| 560 | 10 dmg ×3 | **divine potion — confirmed** |

Boss-side spot-anims seen: 3414, 3371, 3373 (all during burrowed), 3412 (standard form).

### Phase delineation — use `NpcChanged`, never Volatile earth

The burrowed → unburrowed transition is directly observable and needs no proxy:

```
NpcChanged   oldId = 14709 (Burrowed)   ->   new id = 14707 (standard)
```

Full observed lifecycle, identical across all 8 completed delves:

```
NPC_SPAWN(14707) -> 14708 shield -> 14709 burrow -> [14709 -> 14707 unburrow] -> ACTOR_DEATH
```

**The unburrow step is optional.** In 4 of 8 delves the boss died while still burrowed
(deaths at ticks 471, 1502, 2034, 2339 were all on id 14709). So Post-Burrow is a segment that
sometimes has zero occurrences, which the event-driven segment list in §2 already handles.

**Volatile earth (14714) is confirmed unsuitable as a delineator**, for two independent reasons
visible in the data:

| Boss death | Volatile earth spawned in prior 40t | Despawned within 30t *after* death |
|---|---|---|
| 471 (burrowed) | 0 | 0 |
| 615 (unburrowed) | 22 | 21 |
| 764 (unburrowed) | 22 | 21 |
| 1502 (burrowed) | 0 | 0 |
| 1879 (unburrowed) | 23 | 23 |
| 2034 (burrowed) | 0 | 0 |
| 2194 (unburrowed) | 21 | 20 |
| 2339 (burrowed) | 0 | 0 |

1. **It outlives the boss.** ~21 volatile earth NPCs are alive at the moment of death and
   despawn *after* it, so its presence straddles the delve boundary — it cannot mark one.
2. **It is a consequence, not a boundary.** Volatile earth appears in exactly the 4 delves
   where the boss unburrowed, and in none of the 4 where it died burrowed. It accompanies the
   post-burrow phase rather than delimiting it.

Use it as *context* if useful (e.g. counting hazards per delve), never as a segment edge.

### Player death is a delve-ending event

Observed at tick 840 on delve 8+(9): `Oh dear, you are dead!`, followed by `GAMESTATE LOADING`
with `inDelveRegion=false` and a Death's Coffer charge. The run then resumed at tick 1391.

The tracker must treat this as a distinct terminal state — a delve that ended **without** a kill
must not be averaged in with successful kills, and the ~550-tick recovery must not be counted as
Downtime. Record it as an outcome field (`KILLED` / `PLAYER_DIED` / `ABANDONED`).

Incidentally this also confirms the potion in use: `You drink some of your divine ranging
potion.` at tick 856, consistent with the anim 829 + spot-anim 560 + 10 damage rule.

### Sample-size caveat

Only **12** damaging hits across 9 delves — the run was played too well to exercise every
mechanic. Falling rocks and the special beam cannon appear **never to have connected**, so
neither has a confirmed signal yet. This is the main gap remaining.

### Larvae

55 despawned `dead=true` (killed) versus 5 `dead=false` (ticks 455, 716, 722, 1485, 1841).
`dead=false` is the candidate signal for "reached the Doom", but **the correlation is not
clean**: only tick 455 is followed by player damage (at 456). The other four produced no
hitsplat. So either `dead=false` also covers end-of-delve cleanup, or the larva penalty is not
a player hitsplat at all. Unresolved — see §8.

---

## 4. Damage attribution — the hard problem

`HitsplatApplied` gives us **amount** and **hitsplat type**, and nothing about the cause. Only
two sources are directly identifiable from the event itself. Everything else has to be inferred
by correlating other events landing on the same tick.

Status after the 2026-08-08 discovery run (§3a):

| Source | Signal | Status |
|---|---|---|
| Venom | `getHitsplatType() == VENOM (5)` | **confirmed** |
| Divine potion (excluded) | player `anim=829` + `spotanim=560`, same tick | **confirmed** |
| Blocked / zero hits | `BLOCK_ME (12)` — ignore | **confirmed** |
| Projectile attacks | `ProjectileMoved` at player, ids 2487/2488/2489 and 3378/3379/3380; landing tick = `remainingCycles / 30` | **ids confirmed**, style mapping unknown |
| Trample / car slam | `DAMAGE_ME` while boss form is `14709`; spot-anim 2491 at 40 dmg matches the wiki | probable |
| Melee tongue | `DAMAGE_ME`, adjacent to boss, no projectile landing that tick | plausible |
| Larva reaching the Doom | larva despawn `dead=false` | **contradicted** — 5 occurrences, only 1 followed by damage |
| Falling rocks | — | **never observed** |
| Special beam cannon | — | **never observed** |
| Poison | — | never observed (venom only) |

### Why guessing the remaining ids is not acceptable

Each unknown is a specific integer that cannot be obtained reliably from the wiki. Writing
plausible-looking constants would produce a plugin that silently mis-attributes damage — worse
than not attributing it, because the log would look authoritative while being wrong.

### Discovery mode — built, and to stay

Implemented in `DiscoveryLogger`, toggled under **Advanced → Discovery logging**, writing to
`.runelite/doom-utilities/<username>/discovery-<timestamp>.tsv` as `tick <TAB> EVENT <TAB> k=v`.

It has already paid for itself: it confirmed every NPC id, the full chat grammar, the hitsplat
type set, and the divine-potion rule. It should be kept as a permanent diagnostic — the same
approach that found the `+62.5%` XP modifier from data rather than inference.

**It needs at least one more run to finish the job** (§8): a delve where rocks and the beam
cannon actually connect, which means deliberately taking hits rather than playing well.

### Reconciliation invariant

`sum(attributed damage) + unattributed == total damage taken`, always. `UNATTRIBUTED` is a
first-class bucket that gets logged, never silently dropped. If it is nonzero, the attribution
table is incomplete and the log says so. Without this, the stats look trustworthy when they
are not.

---

## 5. Logging format

Per-delve row, one line per deep delve:

```csv
delve,total_ticks,total_time,descent_ticks,shield_ticks,burrowed_ticks,post_burrow_ticks,
downtime_ticks,dmg_total,dmg_projectile,dmg_rocks,dmg_venom,dmg_poison,dmg_trample,
dmg_beam,dmg_tongue,dmg_larva,dmg_unattributed,larva_leaks
```

Plus a summary block appended at session end: per-phase mean/median/best, total delves, session
duration, and projected final delve at current pace (reusing the Pacer's arithmetic).

Ticks are the source of truth; human-readable time is derived at write time (`ticks * 0.6s`).

---

## 6. Build order

1. **Discovery mode** — pure logging, no behaviour. Unblocks everything else. *Ship first.*
2. **Phase state machine** — `PhaseTracker` on the confirmed form transitions, with the descent
   signal stubbed behind whatever Q1/Q3 resolve to.
3. **Delve records + CSV writer** — timing only, no damage breakdown. Immediately useful.
4. **Damage attribution** — once discovery mode has produced the id table.
5. **Aggregates + overlay** — running averages, per-phase display.
6. **Descent dialog handling** — the UI intervention (Q3), last because it is cosmetic and
   touches widgets.

---

## 7. Decisions made

| Question | Decision |
|---|---|
| Phase repetition | Event-driven segment **list**; loops are rare but real, so never assume a fixed order |
| Volatile earth | Not its own segment — folded into whichever segment contains it |
| Segments | Start, Shield, Burrow, Post-Burrow, Downtime |
| Timer start | First tick the player can act; dialogue reaction time counts as **Downtime** |
| Log format | CSV |

## 8. Remaining open questions

**Answered by the discovery run** (§3a): every NPC id, the chat grammar, delve-start and
completion signals, the descent prompt type, the hitsplat type set, projectile ids, and the
divine-potion exclusion rule. The Start-boundary question is resolved — the `MESBOX`
"You jump further into the burrow..." message plus the `Delve level: N` start message bracket it
precisely, so no widget inspection is needed.

**Still open — needs a second, deliberately sloppier run:**

- **Q1 — Falling rocks.** Never connected in the recorded session, so no graphic id and no
  landing delay. Needs a run where a rock is deliberately eaten. The ToA `DelayedHitTilesTracker`
  pattern (graphic id → tick delay → check player tile) is ready for it once the id is known.
- **Q2 — Special beam cannon.** Also never connected. The wiki says 99 damage at delve 6+, which
  is distinctive enough that magnitude alone may suffice, but a confirmed signal is better.
- **Q3 — Larva reaching the Doom. RESOLVED (2026-08-11).** Signal is player spot-anim **3426**,
  same tick as the hitsplat. Confirmed from six hits auto-captured by `DiscoveryLogger`'s
  passive-burst mechanism (see §9): every occurrence of 3426 on the player coincided with an
  otherwise-unattributed hit, and every one of those hits carried 3426 -- zero exceptions in
  either direction. The `dead=false` despawn theory from the original session was a red herring;
  it does not reliably correlate. Also independently corroborated: each capture shows a
  `HITSPLAT` type 17 (heal) landing on the Doom in the same window, matching the wiki's "heals it
  and damages the player." Wired up in `DelveStatsTracker` as `DamageSource.LARVA`, checked ahead
  of the projectile claim since it is the more specific signal.
- **Q4 — Attack-style mapping.** Six projectile ids in two triads (2487/2488/2489,
  3378/3379/3380) but no mapping to magic / ranged / melee. Recording which prayer was active,
  or which impact spot-anim followed, should settle it.
- **Q5 — Which impact spot-anim means what.** 2490 / 2491 / 2492 / 1116 / 3366 all appear on
  damage ticks. Only 12 damaging hits total is too small a sample to separate them.
- **Q6 — The post-death orb mechanic.** No obvious signal was identified, so Downtime cannot yet
  be sub-split into "orb / room clear" versus "descend + dialogue". Low priority.

---

## 9. What I need from you

1. **A second discovery run, played badly on purpose.** The first run was too clean — 12
   damaging hits across 9 delves, with rocks and the beam cannon never connecting. To finish the
   attribution table I need a delve where you deliberately: stand in falling rocks, eat a beam
   cannon, and let several larvae reach the Doom. One such delve resolves Q1–Q3.
2. **Confirmation of the log destination** — `RUNELITE_DIR/doom-utilities/<username>/` by
   default, or somewhere you would rather have it.
3. **Later, not now:** the descent-dialogue intervention (auto-collapse, or an added continue
   option). Deferred since it is cosmetic. Note it interacts with timing: auto-dismissing the
   dialogue removes the reaction-time cost that Downtime is meant to measure, so it should be
   opt-in and flagged in the log when active.

### Not blocked

Timing, phase segmentation, delve records and the CSV writer (build steps 1–3 in §6) depend on
**none** of the above — every signal they need is confirmed. Damage attribution can land
incrementally afterwards, with unresolved sources falling into `UNATTRIBUTED` until their ids
are known.
