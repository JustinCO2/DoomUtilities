# Doom Utilities

Tooling for the Doom of Mokhaiotl. Personal-use RuneLite plugin, not a hub submission.

## Features

### Predicted death highlight

Recolours the boss the instant your XP drop shows the hit you just landed will kill it —
before the death animation starts and before the health bar moves.

How it works:

1. The boss gets its own HP model (`TrackedNpc`), seeded from the delve-aware max HP table.
2. Each XP drop is inverted back into damage (`DamageEstimator`). Melee and ranged XP divide
   exactly, so those resolve immediately. Magic XP is contaminated by the spell's base XP, so
   magic falls back to Hitpoints XP — a flat 4/3 per damage for every damage type in the game.
   That is why there is no per-weapon item list to maintain.
3. That damage is queued against the model. The instant `queuedDamage >= hp`, the boss flips
   to the dead colour.
4. Reality always wins. Real hitsplats correct the HP and clear the queue, and a prediction
   that has not produced a death within two ticks is rolled back from the real health bar.

Three properties of this boss break a naive implementation. All are handled in
[`DoomData`](src/main/java/com/doomutilities/DoomData.java):

- **+62.5% bonus combat XP.** Combat XP is `damage x 4 x modifier`, so ignoring this overstates
  every hit and fires the prediction early. This was the single biggest source of error.
- **HP scales with delve level** (525 at delve 1 up to 675 at delve 8, then a reduced 625 for
  deep delves). The client's static NPC health data is wrong for almost every delve, so the
  level is read from the delve-completion game message.
- **Three NPC ids** — 14707 standard, 14708 shielded, 14709 burrowed. Tracking is keyed by NPC
  *index*, so a form change never resets the model. The shielded form is excluded from damage
  accounting entirely, because its shield is a separate 500 HP pool and counting that XP against
  the boss's real health would desync the estimate by up to 500.

## Setup

**1. Install a JDK.** You need **JDK 11 or newer** — a JRE will not work. JDK 17 is the safe
choice: the Gradle wrapper here is 7.4, which supports Java up to 17, so **21+ will fail**.
[Temurin](https://adoptium.net/) 17 is fine.

**2. Point the build at it.**

```bash
cp gradle.properties.example gradle.properties
```

Edit it and set `org.gradle.java.home` to your JDK. If `JAVA_HOME` already points at a suitable
JDK you can leave the file empty instead. It is gitignored because the path is machine-specific.

**3. Run it.**

```bash
./gradlew runClient        # macOS / Linux
gradlew.bat runClient      # Windows
```

That compiles and launches RuneLite with the plugin loaded. From IntelliJ: open this folder
(not its parent), then run `runClient` under Gradle → Tasks → application, or the `main` method
in [`DoomUtilitiesPluginTest`](src/test/java/com/doomutilities/DoomUtilitiesPluginTest.java).

### Launch shortcut

`launch.sh` (macOS / Linux) and `launch.bat` (Windows) run the same `runClient` task with a
RuneLite profile:

```bash
./launch.sh "Doom"        # macOS / Linux
launch.bat Doom           # Windows
```

With no name they use the `RUNELITE_PROFILE` environment variable, or RuneLite's last profile.
On Windows, right-click `launch.bat` → Send to → Desktop (create shortcut), then add the profile
name after `launch.bat` in the shortcut's Target box.

### Jagex accounts

The dev client cannot use the normal login, so credentials have to be handed to it:

1. Start menu → RuneLite → **RuneLite (configure)**
2. Add `--insecure-write-credentials` to **Client arguments**, save
3. Launch RuneLite **through the Jagex Launcher** with the character you want selected, and log
   in. This writes `.runelite/credentials.properties`
4. `gradlew runClient` now picks it up automatically
5. **Remove the flag afterwards**, or every future launcher login rewrites the file

That file logs into the account bypassing the password — do not share it, and delete it when you
are done. Revoke via "End sessions" at runescape.com if it is ever exposed.

### Making changes

Toggling the plugin off and on in RuneLite does **not** reload code — Java loads classes once at
JVM start. The loop is: edit → close the client → `runClient` again.

### Delve stats

From **delve 9 onward** (deep delves only — below that the boss has a different phase profile),
every delve is recorded and written to `.runelite/doom-utilities/<username>/`:

| File | Contents |
|---|---|
| `splits-<ts>.txt` | one aligned row per delve: total and every phase, with ± vs the running average |
| `summary-<ts>.txt` | mean/median per phase and total, per-delve vs the *final* average, 3t stats, mean/median damage taken, and every hit |
| `delves-<ts>.csv` | machine-readable per-delve aggregates |
| `damage-<ts>.csv` | one row per hitsplat taken |
| `unknown-damage-<ts>.txt` | quick human-readable context for any hit the attributor could not classify |
| `auto-discovery-<ts>.tsv` | full raw event dump around that same hit — see below |

`summary-<ts>.txt` is rewritten in full after every delve, so the median and mean are always
current for the whole run, not just what has happened so far.

**Auto-capture.** A rolling ~15 tick memory of every event (projectiles, graphics, animations,
sounds, varbits, hitsplats) is kept in memory the whole time delve stats are on, at effectively
no cost since nothing is written to disk. The moment a hit cannot be classified, that buffer is
flushed to `auto-discovery-<ts>.tsv` and live capture continues for another ~10 ticks. This is
how falling rocks, the beam cannon and larva leaks will eventually get identified, without
leaving full discovery logging (and its line-per-tick files) on for an entire session. Turn it
off under **Advanced → Auto-capture unknown damage** if you don't want it.

Phases are **Start, Shield, Burrow, Post-burrow, Downtime**, appended as transitions are
observed rather than assumed in a fixed order — the rotation can loop, and the boss frequently
dies while still burrowed. A phase that never happened shows `-/-`, and does not contribute to
its own average, so "mean post-burrow" means *when I get there, how long it takes*.

Total time is the headline metric, not fight time: downtime is a real and controllable cost.

### 3t bow tracking

Detects the blowpipe-swap trick (`opener → blowpipe → bow`, closing within 5 ticks) and scores
it against the opener's own speed — a 3t off a 5t twisted bow or scythe banks two ticks, off a
4t scorching bow only one. Optional sound cues for a clean 3t and for a mistimed one.

### Blert sync

Your Doom runs on [Blert](https://blert.io) are far more complete than what this plugin records
on its own, so the plugin can keep a local copy of them:

- After you leave the delve, it waits (2 minutes by default, so Blert can finish the run) and
  then downloads any new runs into `.runelite/doom-utilities/blert/`. Only deep delves (9+) and
  finished runs are saved, and nothing is downloaded twice.
- `::doomsync` syncs now. `::doomsync pool` also downloads public solo runs that reached
  delve 40 (configurable) to compare against. The first pool sync can take a while.
- If **doom-pace folder** is set, each sync then runs
  [doom-pace](https://github.com/JustinCO2/doom-pace) on the same folder, which writes
  `summaries/index.json`, `summaries/runs/<run>.json`, `summaries/targets.json` and
  `summaries/report.md`. Its output goes to `blert/doompace.log`.

The folder layout is the same as doom-pace's own cache, so you can also run doom-pace by hand
with `--cache <that folder>`. Your runs need to be recorded with the Blert plugin under the
username set in **Blert username** (or your character's name if that is empty).

## Config

**Predicted death highlight** — feature toggle, alive/dead colour, border width, fill opacity,
hull/tile/both, optional tracked-HP readout, optional menu recolouring.

**Delve stats** — logging toggle, chat splits, 3t sounds and their sound ids. Type a sound id
to hear it immediately, or use `::doomsound <id>` to audition one without saving it.

**Advanced** (collapsed) — *Log damage estimates* writes a paired line per hit:

```
[predict] RANGED est=41 hp=310 queued=41 -> alive
[actual]  hitsplat=41 est=41 est/actual=1.000 hp 310 -> 269
```

`est/actual` should sit at 1.000; any consistent deviation is a wrong XP modifier, and the ratio
gives the correction directly. *Discovery logging* records every event in the delve to a file —
only needed when hunting an unidentified signal, since it writes a line per tick.

## Known limits

- **Magic is ±1 damage.** Hitpoints XP is 4/3 per damage, which does not divide evenly, so
  fractional accumulation can be off by one — exactly at the 1-HP boundary where it matters.
  Melee and ranged are exact.
- **Single target.** No AoE clump or bounce handling.
- **Other players' damage is not predicted.** Their hitsplats still correct the model after the
  fact. Irrelevant for a solo boss.
- **One hit resolved per tick.**
- **Falling rocks, the beam cannon and larva leaks are not yet attributed.** Their signals have
  not been identified, so those hits land in `UNATTRIBUTED` rather than being guessed at. The
  totals always reconcile: attributed + unattributed = total taken.
- **3t detection keys on the generic bow animation** plus the equipped item id. An unrecognised
  weapon is assumed to be 5t.

## Credit

`AttackStyle` and `WeaponType` are from RuneLite's Attack Styles plugin
(Copyright (c) 2017, honeyhoney), BSD-2-Clause. The XP-inversion and health-bar resync approach
follows Buchus's Tzhaar HP Tracker and RuneLite's Opponent Info, both BSD-2-Clause.