package com.doomutilities.stats;

import com.doomutilities.DiscoveryLogger;
import com.doomutilities.DoomData;
import com.doomutilities.DoomUtilitiesConfig;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.GameState;
import net.runelite.api.HitsplatID;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Projectile;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GraphicChanged;
import net.runelite.api.events.GraphicsObjectCreated;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.NpcSpawned;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.util.Text;

/**
 * Builds a {@link DelveRecord} per delve from observed events.
 *
 * The phase model is deliberately event-driven rather than a fixed sequence: the rotation can
 * loop, volatile earth sometimes precedes the shield, and the boss frequently dies while still
 * burrowed. Segments are appended as transitions actually happen.
 *
 * Every signal used here was confirmed from a recorded session -- see PLAN.md section 3a.
 */
@Slf4j
@Singleton
public class DelveStatsTracker
{
	/** "Delve level: 4" or "Delve level: 8+ (9)" -- announces a delve STARTING. */
	private static final Pattern DELVE_START =
		Pattern.compile("^Delve level: (\\d+)(?:\\+ \\((\\d+)\\))?$");

	/**
	 * "Delve level: 8+ (9) duration: 1:28.20. Personal best: ..." -- announces completion.
	 * The duration group is anchored to m:ss.ff so it does not swallow the sentence's full stop.
	 */
	private static final Pattern DELVE_COMPLETE =
		Pattern.compile("^Delve level: (\\d+)(?:\\+ \\((\\d+)\\))? duration: (\\d+:\\d{2}\\.\\d{2})");

	private static final String PLAYER_DEATH_MESSAGE = "Oh dear, you are dead!";

	private static final DateTimeFormatter RUN_ID_FORMAT =
		DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	/** If the boss spawn is somehow missed, start anyway rather than dropping the delve. */
	private static final int PENDING_START_TIMEOUT_TICKS = 25;

	private final Client client;
	private final DoomUtilitiesConfig config;
	private final DiscoveryLogger discoveryLogger;

	@Getter
	private final List<DelveRecord> completed = new ArrayList<>();

	@Getter
	private DelveRecord current;

	/**
	 * Landing tick -> ids of the projectiles arriving at the player then, consumed on claim.
	 *
	 * Ids rather than a bare count, so a hit can record which projectile caused it. The boss has
	 * several and they are not interchangeable -- collapsing them into one bucket is what makes a
	 * 99 from the beam indistinguishable from an ordinary shot rolling high.
	 */
	private final Map<Integer, Deque<Integer>> incomingProjectiles = new HashMap<>();

	/** Id claimed by the hit currently being classified, or -1. Read straight after classify(). */
	private int claimedProjectileId = -1;

	/** Set on the tick a divine potion is drunk; its self-damage lands the same tick. */
	private int divineDrinkTick = -1;

	/** A delve has been announced but the player cannot act yet -- still downtime. */
	private int pendingLevel = -1;
	private int pendingLevelTick = -1;

	/**
	 * Run identity.
	 *
	 * A session file routinely holds several runs, and every one of them starts counting from
	 * delve 1 again -- so the delve level is not an identifier and a boundary has to be detected
	 * rather than assumed. The rule is simply that a level which does not increase begins a new
	 * run, which handles both a death sending you back to 1 and a fresh descent mid-session.
	 */
	@Getter
	private String runId = "";

	private int runStartTick = -1;

	private int delveIndexInRun;

	private int lastLevel = -1;

	/**
	 * Last tick an attack animation was seen, used to judge whether a consume was tick-eaten.
	 *
	 * A lower bound rather than a certainty: tick-eating suppresses the attack animation in favour
	 * of the consume one, so an attack that happened alongside a consume can go unseen here. That
	 * is why {@link RecoveryEvent} stores the observation and derives the cost, instead of storing
	 * a cost that would be quietly wrong.
	 */
	private int lastAttackAnimTick = -1;

	/**
	 * Ticks since login, counted here rather than read from the client.
	 *
	 * {@code Client::getTickCount} counts from client start, not from login, and the six-hour
	 * logout the projection is bounded by counts from login. Tracked with our own counter for the
	 * same reason the established pacer does: it is the only way to get the number the game's
	 * logout timer actually uses.
	 *
	 * Stays -1 until a login is observed. Enabling the plugin mid-session means we genuinely do
	 * not know when login was, and a guess here becomes a confidently wrong projection.
	 */
	private int ticksSinceLogin = -1;

	/**
	 * Ticks since login when the previous delve completed -- delve 8's completion for the first
	 * deep delve. The baseline each deep delve's pace cost is measured from.
	 */
	private int previousCompletionTick = -1;

	/**
	 * Ticks since login when this run's first deep wave started, or -1.
	 *
	 * Captured once per run and stamped on every delve in it, so any single stored line is enough
	 * to know what the run cost to reach.
	 */
	private int rampUpLoginTick = -1;

	/** How far back the sniffer looks when describing an unidentified hit. */
	private static final int CONTEXT_WINDOW_TICKS = 5;

	/** Ground hazards telegraph well before they land, so graphics need a longer memory. */
	private static final int GFX_CONTEXT_WINDOW_TICKS = 12;

	/**
	 * How far out graphics objects are still worth recording.
	 *
	 * Was 3, which is why every unknown-damage report so far has an empty {@code gfxNearMe} list
	 * and falling rocks remain unidentified. A hazard that lands on you spawns its graphic on your
	 * tile, but one that telegraphs may place it slightly off, and the distance is logged anyway --
	 * so a wider net costs a few extra lines and is the difference between having the signature and
	 * not.
	 */
	private static final int GFX_CONTEXT_RADIUS = 10;

	/**
	 * Damage worth capturing full context for even when it was successfully classified.
	 *
	 * Set above anything venom or a larva can do, so it fires only for the boss's own big hits.
	 */
	private static final int HEAVY_HIT_THRESHOLD = 40;

	/** Player spot-anim when a larva reaches the Doom's centre; see {@link DamageSource#LARVA}. */
	private static final int LARVA_REACH_GRAPHIC = 3426;

	/** Tick the larva-reach graphic was last seen on the player. */
	private int larvaGraphicTick = -1;

	/** Attack-animation state for 3t bow detection. */
	private int lastOpenerTick = -1;
	private ThreeTickWeapon lastOpenerWeapon = ThreeTickWeapon.OTHER;
	private int lastBlowpipeTick = -1;

	/** Rolling context, kept only long enough to describe an unattributed hit. */
	private final List<int[]> recentProjectiles = new ArrayList<>();
	private final List<int[]> recentGraphics = new ArrayList<>();

	/**
	 * Context lines for hits we could not classify, drained by the writer.
	 *
	 * This is the ambient half of discovery logging: rather than recording every event all the
	 * time, it records everything around the handful of hits we cannot explain. That is exactly
	 * the data needed to identify rocks, the beam cannon and larva leaks, at effectively no cost
	 * when nothing unknown happens.
	 */
	@Getter
	private final List<String> unknownDamageReports = new ArrayList<>();

	@Inject
	DelveStatsTracker(Client client, DoomUtilitiesConfig config, DiscoveryLogger discoveryLogger)
	{
		this.client = client;
		this.config = config;
		this.discoveryLogger = discoveryLogger;
	}

	public void reset()
	{
		completed.clear();
		current = null;
		incomingProjectiles.clear();
		divineDrinkTick = -1;
		pendingLevel = -1;
		pendingLevelTick = -1;
		larvaGraphicTick = -1;
		lastOpenerTick = -1;
		lastOpenerWeapon = ThreeTickWeapon.OTHER;
		lastBlowpipeTick = -1;
		lastAttackAnimTick = -1;
		runId = "";
		runStartTick = -1;
		delveIndexInRun = 0;
		lastLevel = -1;
		recentProjectiles.clear();
		recentGraphics.clear();
		unknownDamageReports.clear();
	}

	private int tick()
	{
		return client.getTickCount();
	}

	// --------------------------------------------------------------------- chat

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		String message = Text.removeTags(event.getMessage()).trim();

		if (message.startsWith("You drink some of your divine"))
		{
			divineDrinkTick = tick();
			return;
		}

		if (message.equals(PLAYER_DEATH_MESSAGE))
		{
			if (current != null)
			{
				current.setOutcome(DelveOutcome.PLAYER_DIED);
				finishCurrent();
			}
			return;
		}

		Matcher complete = DELVE_COMPLETE.matcher(message);
		if (complete.find())
		{
			onDelveCompleted(complete);
			return;
		}

		Matcher start = DELVE_START.matcher(message);
		if (start.matches())
		{
			// Announced, but the descent dialog is still up and the player cannot act. Downtime
			// keeps running until it closes.
			pendingLevel = levelOf(start.group(1), start.group(2));
			pendingLevelTick = tick();
		}
	}

	/**
	 * A delve finished, which is where the pace clock ticks over.
	 *
	 * Every deep delve's pace cost is the gap between its completion message and the previous one,
	 * with delve 8's completion anchoring the first. That boundary is not the same as the one the
	 * phase timings use -- those run boss-spawn to boss-spawn -- and the difference is deliberate:
	 * this reproduces the established pacer's arithmetic exactly so the two projections agree,
	 * while the phase model keeps the boundary that makes segment durations meaningful.
	 */
	private void onDelveCompleted(Matcher complete)
	{
		boolean deep = complete.group(2) != null;

		if (!deep)
		{
			// Delve 8 is the anchor the first deep delve is measured from. Shallower completions
			// carry no pace meaning, but they do keep the baseline current.
			previousCompletionTick = ticksSinceLogin;
			return;
		}

		if (current != null)
		{
			// The game reports its own duration; keep it as an independent check on our ticks.
			current.setReportedDuration(complete.group(3));
			current.setLoginCompletionTick(ticksSinceLogin);
			if (ticksSinceLogin >= 0 && previousCompletionTick >= 0)
			{
				current.setPacerTicks(ticksSinceLogin - previousCompletionTick);
			}
		}

		previousCompletionTick = ticksSinceLogin;
	}

	/**
	 * Login resets the pace clock, because the six-hour logout does.
	 *
	 * Anchoring here rather than at the first delve is the whole point: time spent banking,
	 * travelling and clearing delves 1-8 is time already spent against the logout, and a
	 * projection that ignores it reports more remaining time than the player actually has.
	 */
	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGGED_IN && ticksSinceLogin < 0)
		{
			ticksSinceLogin = 1;
		}
		else if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			ticksSinceLogin = -1;
			previousCompletionTick = -1;
		}
	}

	/**
	 * The boss spawning is the real start of a delve.
	 *
	 * Measured against the game's own reported durations across many delves, the relationship is
	 * exactly {@code duration = deathTick - spawnTick + 1} -- so the game starts counting the tick
	 * the Doom appears, inclusive. Everything before that (dialogue, walking in) is downtime,
	 * which is also where it belongs by our own definition.
	 *
	 * Earlier attempts anchored this to the delve-start chat message and then to the descent
	 * dialog closing. Both were wrong, and the dialog close turns out to land on the same tick as
	 * the message anyway, so it moved nothing.
	 */
	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		NPC npc = event.getNpc();
		if (npc == null || npc.getId() != DoomData.NPC_STANDARD || pendingLevel < 0)
		{
			return;
		}

		int level = pendingLevel;
		pendingLevel = -1;
		// Inclusive of the spawn tick, matching the game's own arithmetic.
		beginDelve(level, tick() - 1);
	}

	private static int levelOf(String base, String deep)
	{
		try
		{
			return Integer.parseInt(deep != null ? deep : base);
		}
		catch (NumberFormatException e)
		{
			return -1;
		}
	}

	/**
	 * A delve-start message ends the previous delve's downtime and opens the new Start segment.
	 * Downtime therefore covers the orb clear, the descent and any time spent not clicking the
	 * dialogue -- which is where that cost belongs.
	 */
	private void beginDelve(int level)
	{
		beginDelve(level, tick());
	}

	private void beginDelve(int level, int startTick)
	{
		int now = startTick;

		if (current != null)
		{
			current.closeOpenSegment(now);
			finishCurrent();
		}

		// Run boundaries are decided before the deep-delve filter below, so a run that starts at
		// delve 1 is still recognised as a new run by the time its first deep delve arrives.
		if (lastLevel < 0 || level <= lastLevel)
		{
			beginRun(now);
		}
		lastLevel = level;

		// Deep delves only. Levels 1-8 are a warm-up with a genuinely different phase profile --
		// the boss does not even shield below 3 or burrow below 5 -- so recording them would mix
		// two different things in one dataset for no benefit.
		if (level < DelveRecord.FIRST_DEEP_DELVE)
		{
			current = null;
			return;
		}

		// The first deep wave of a run fixes its ramp-up: everything since login went into
		// reaching this point. Read at the start of wave 9, not at its completion, so the wave's
		// own duration is not folded into the cost of getting there.
		if (level == DelveRecord.FIRST_DEEP_DELVE && delveIndexInRun == 0)
		{
			rampUpLoginTick = ticksSinceLogin;
		}

		current = new DelveRecord(level, now);
		current.setRunId(runId);
		current.setRampUpLoginTick(rampUpLoginTick);
		current.setDelveIndex(++delveIndexInRun);
		current.setSessionElapsed(runStartTick < 0 ? 0 : now - runStartTick);
		current.openSegment(DelvePhase.START, now);
	}

	private void beginRun(int startTick)
	{
		runId = LocalDateTime.now().format(RUN_ID_FORMAT);
		runStartTick = startTick;
		delveIndexInRun = 0;
		rampUpLoginTick = -1;
	}

	private void finishCurrent()
	{
		if (current == null)
		{
			return;
		}

		current.closeOpenSegment(tick());
		current.setEndTick(tick());
		if (current.getOutcome() == DelveOutcome.IN_PROGRESS)
		{
			current.setOutcome(DelveOutcome.ABANDONED);
		}
		completed.add(current);
		current = null;
	}

	// ------------------------------------------------------------------- phases

	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		NPC npc = event.getNpc();
		if (current == null || npc == null || !DoomData.isDoom(npc.getId()))
		{
			return;
		}

		int now = tick();
		switch (npc.getId())
		{
			case DoomData.NPC_SHIELDED:
				current.openSegment(DelvePhase.SHIELD, now);
				break;
			case DoomData.NPC_BURROWED:
				current.openSegment(DelvePhase.BURROW, now);
				break;
			case DoomData.NPC_STANDARD:
				// Only a return from burrowed is a post-burrow phase.
				if (event.getOld() != null && event.getOld().getId() == DoomData.NPC_BURROWED)
				{
					current.openSegment(DelvePhase.POST_BURROW, now);
				}
				break;
		}
	}

	@Subscribe
	public void onActorDeath(ActorDeath event)
	{
		Actor actor = event.getActor();
		if (current == null || !(actor instanceof NPC) || !DoomData.isDoom(((NPC) actor).getId()))
		{
			return;
		}

		current.setOutcome(DelveOutcome.KILLED);
		// Downtime runs from the kill until the next delve-start message.
		current.openSegment(DelvePhase.DOWNTIME, tick());
	}

	// ------------------------------------------------------------------- damage

	@Subscribe
	public void onProjectileMoved(ProjectileMoved event)
	{
		Projectile projectile = event.getProjectile();
		if (current == null || projectile == null)
		{
			return;
		}

		// Only count each projectile once, as it spawns.
		if (projectile.getRemainingCycles() != projectile.getEndCycle() - projectile.getStartCycle())
		{
			return;
		}

		if (projectile.getTargetActor() != client.getLocalPlayer())
		{
			return;
		}

		int landsOn = tick() + (projectile.getRemainingCycles() / 30);
		incomingProjectiles
			.computeIfAbsent(landsOn, key -> new ArrayDeque<>())
			.add(projectile.getId());
		recentProjectiles.add(new int[]{tick(), projectile.getId(), landsOn});
	}

	/**
	 * Detects 3t bows from the player's attack animations.
	 *
	 * Pattern is bow -> blowpipe -> bow, where the closing bow shot must land within
	 * {@link ThreeTickConstants#MAX_FOLLOWUP_TICKS} of the blowpipe. That window is what
	 * separates a real attempt from blowpiping volatile earth for healing or other purposes,
	 * where the next bow shot may be far later and was never part of a 3t.
	 *
	 * Classification is by the gap between the two bow shots, so it measures what actually
	 * happened rather than what was intended.
	 */
	@Subscribe
	public void onAnimationChanged(AnimationChanged event)
	{
		// Deliberately NOT gated on an active delve record. Stats are deep-delve only, but the
		// audio cue is a practice aid and should fire on any delve -- gating both behind the
		// record is why nothing played during a delve 1 test.
		if (event.getActor() != client.getLocalPlayer())
		{
			return;
		}

		int animation = event.getActor().getAnimation();
		if (animation < 0)
		{
			return;
		}

		int now = tick();

		// Food and potions share this animation, and both cost the same thing -- time. Recorded
		// with whether an attack was seen the same tick, since that is what decides whether the
		// consume was free, and that question is still open.
		if (animation == ThreeTickConstants.DRINK_ANIM)
		{
			if (current != null)
			{
				current.addRecovery(now, lastAttackAnimTick == now);
			}
			return;
		}

		if (animation == ThreeTickConstants.BLOWPIPE_ANIM)
		{
			lastAttackAnimTick = now;
			// Only meaningful once something has opened a chain.
			if (lastOpenerTick > 0)
			{
				lastBlowpipeTick = now;
			}
			return;
		}

		if (animation == ThreeTickConstants.BOW_ANIM)
		{
			lastAttackAnimTick = now;
			boolean closesChain = lastBlowpipeTick > 0
				&& lastOpenerTick > 0
				&& now - lastBlowpipeTick <= ThreeTickConstants.MAX_FOLLOWUP_TICKS;

			if (closesChain)
			{
				// Baseline comes from whatever OPENED the chain, not the bow that closed it: a
				// scythe-opened 3t banks two ticks off 5, a scorching-opened one banks one off 4.
				int gap = now - lastOpenerTick;

				// The blowpipe-to-bow window alone is not enough: it leaves the opener-to-blowpipe
				// gap unbounded, so an opener many ticks earlier could still pair with a late
				// blowpipe and be counted. A real chain always completes at or inside the
				// unassisted speed, so anything slower was never an attempt.
				if (gap <= lastOpenerWeapon.getBaseSpeed())
				{
					if (current != null)
					{
						current.addThreeTickAttempt(now, gap, lastOpenerWeapon);
					}
					playFeedback(gap, lastOpenerWeapon);
				}
			}

			lastOpenerTick = now;
			lastOpenerWeapon = equippedBow();
			lastBlowpipeTick = -1;
			return;
		}

		// A scythe or noxious halberd swing opens a chain too. Identified by the equipped weapon
		// rather than its animation id, which is not reliably known -- and a spurious opener is
		// harmless, since it only counts if a blowpipe and a bow shot both follow in time.
		// The drink animation no longer needs excluding here; it returns above.
		ThreeTickWeapon weapon = equippedBow();
		if (weapon.isMeleeOpener())
		{
			lastAttackAnimTick = now;
			lastOpenerTick = now;
			lastOpenerWeapon = weapon;
			lastBlowpipeTick = -1;
		}
	}

	/**
	 * Immediate audio feedback on a 3t attempt.
	 *
	 * Played from the animation handler rather than deferred to the tick loop, because the value
	 * of the cue is entirely in its timing -- a rhythm cue that arrives late is worse than none.
	 *
	 * Uses the game's own sound engine, so it inherits the client's sound-effect volume and needs
	 * no bundled audio. Deliberately no sound for a failed attempt: negative feedback every few
	 * seconds is what makes this kind of thing tiring, and the absence of a sound already carries
	 * the information.
	 */
	private void playFeedback(int gap, ThreeTickWeapon weapon)
	{
		if (!config.threeTickSounds())
		{
			return;
		}

		if (gap == ThreeTickConstants.TARGET_GAP)
		{
			playIfSet(config.perfectSoundId());
		}
		else if (gap > ThreeTickConstants.TARGET_GAP && gap < weapon.getBaseSpeed())
		{
			playIfSet(config.greatSoundId());
		}
	}

	/** 0 or below mutes that cue, so one can be silenced without losing the other. */
	private void playIfSet(int soundId)
	{
		if (soundId > 0)
		{
			client.playSoundEffect(soundId);
		}
	}

	/**
	 * Which bow is equipped right now.
	 *
	 * Read from the worn-equipment container rather than inferred from the animation or the
	 * projectile: the twisted bow and the scorching bow share animation 426, so the animation
	 * alone cannot tell them apart, and the item id is unambiguous.
	 */
	private ThreeTickWeapon equippedBow()
	{
		ItemContainer equipment = client.getItemContainer(InventoryID.WORN);
		if (equipment == null)
		{
			return ThreeTickWeapon.OTHER;
		}

		Item weapon = equipment.getItem(EquipmentInventorySlot.WEAPON.getSlotIdx());
		return weapon == null ? ThreeTickWeapon.OTHER : ThreeTickWeapon.fromItemId(weapon.getId());
	}

	/**
	 * Watches for the larva-reach spot-anim on the player.
	 *
	 * Not gated on {@code current != null}: cheap either way, and there is no reason to miss it
	 * outside deep delves.
	 */
	@Subscribe
	public void onGraphicChanged(GraphicChanged event)
	{
		if (event.getActor() != client.getLocalPlayer())
		{
			return;
		}

		for (ActorSpotAnim spotAnim : event.getActor().getSpotAnims())
		{
			if (spotAnim.getId() == LARVA_REACH_GRAPHIC)
			{
				larvaGraphicTick = tick();
				return;
			}
		}
	}

	/** Graphics objects near the player, the likeliest signal for falling rocks. */
	@Subscribe
	public void onGraphicsObjectCreated(GraphicsObjectCreated event)
	{
		if (current == null || event.getGraphicsObject() == null)
		{
			return;
		}

		Player local = client.getLocalPlayer();
		if (local == null)
		{
			return;
		}

		WorldPoint point =
			WorldPoint.fromLocalInstance(client, event.getGraphicsObject().getLocation());
		if (point == null || local.getWorldLocation() == null)
		{
			return;
		}

		// Wider than the projectile window on purpose. Ground hazards telegraph before they land
		// -- ToA's boulders use 4-6 tick delays -- so a 5 tick window misses the spawn that
		// explains the hit. Two unattributed hits in the last run had no context at all because
		// of this.
		int distance = local.getWorldLocation().distanceTo(point);
		if (distance <= GFX_CONTEXT_RADIUS)
		{
			recentGraphics.add(new int[]{tick(), event.getGraphicsObject().getId(), distance});
		}
	}

	/**
	 * Describe everything around a hit we could not classify.
	 *
	 * Live state (spot anims, animation, boss form, nearby NPCs) is read on the spot; only
	 * projectiles and graphics need the short rolling buffer, since they precede the hit.
	 *
	 * Also triggers {@link DiscoveryLogger}'s passive capture, which is a strict superset of what
	 * is gathered here -- varbits, sounds, every graphics object in the region rather than only
	 * the ones near the player, and so on. This report stays as the quick human-readable summary;
	 * the triggered file is the raw material for actually identifying the source.
	 */
	private void recordUnknown(int amount, int hitsplatType)
	{
		int now = tick();
		StringBuilder out = new StringBuilder();

		PhaseSegment segment = current.currentSegment();
		String phase = segment == null ? "?" : segment.getPhase().getColumn();

		out.append("[unknown] delve=").append(current.getLevel())
			.append(" tick=").append(now)
			.append(" amount=").append(amount)
			.append(" hitsplatType=").append(hitsplatType)
			.append(" phase=").append(phase);

		discoveryLogger.triggerBurst("delve=" + current.getLevel() + " tick=" + now
			+ " amount=" + amount + " hitsplatType=" + hitsplatType + " phase=" + phase);

		Player local = client.getLocalPlayer();
		if (local != null)
		{
			out.append("\n    playerAnim=").append(local.getAnimation());
			StringBuilder spots = new StringBuilder();
			for (ActorSpotAnim spotAnim : local.getSpotAnims())
			{
				if (spots.length() > 0)
				{
					spots.append(',');
				}
				spots.append(spotAnim.getId());
			}
			out.append(" playerSpotAnims=[").append(spots).append(']');
		}

		out.append("\n    projectilesAtMe=[");
		for (int[] p : recentProjectiles)
		{
			out.append("id").append(p[1]).append("@t").append(p[0])
				.append("->t").append(p[2]).append(' ');
		}
		out.append(']');

		out.append("\n    gfxNearMe=[");
		for (int[] g : recentGraphics)
		{
			out.append("id").append(g[1]).append("@t").append(g[0])
				.append("d").append(g[2]).append(' ');
		}
		out.append(']');

		out.append("\n    npcsNearby=[");
		if (local != null && local.getWorldLocation() != null)
		{
			for (NPC npc : client.getTopLevelWorldView().npcs())
			{
				if (npc.getWorldLocation() == null)
				{
					continue;
				}
				int distance = local.getWorldLocation().distanceTo(npc.getWorldLocation());
				if (distance <= 4)
				{
					out.append(npc.getId()).append(':').append(npc.getName())
						.append("@d").append(distance).append(' ');
				}
			}
		}
		out.append(']');

		unknownDamageReports.add(out.toString());
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		if (current == null || event.getActor() != client.getLocalPlayer())
		{
			return;
		}

		int amount = event.getHitsplat().getAmount();
		if (amount <= 0)
		{
			// BLOCK_ME and other zero splats carry no damage.
			return;
		}

		int type = event.getHitsplat().getHitsplatType();
		claimedProjectileId = -1;
		DamageSource source = classify(type);

		// One record per hitsplat: two projectiles in sequence are two separate events.
		current.addDamage(tick(), source, amount, type, claimedProjectileId);

		if (source == DamageSource.UNATTRIBUTED)
		{
			recordUnknown(amount, type);
		}
		else if (amount >= HEAVY_HIT_THRESHOLD)
		{
			// Capture the context around anything big even when it was classified, because the
			// classification is coarse: every boss projectile currently lands in one bucket, so a
			// hit like this is exactly the one whose id is worth having on record.
			discoveryLogger.triggerBurst("heavy delve=" + current.getLevel()
				+ " tick=" + tick() + " amount=" + amount
				+ " source=" + source.getColumn() + " projectileId=" + claimedProjectileId);
		}
	}

	/**
	 * All non-venom damage arrives as a plain DAMAGE_ME hitsplat, so the type alone cannot
	 * separate mechanics -- everything past venom is same-tick correlation.
	 */
	private DamageSource classify(int hitsplatType)
	{
		if (hitsplatType == HitsplatID.VENOM)
		{
			return DamageSource.VENOM;
		}

		if (hitsplatType == HitsplatID.POISON)
		{
			return DamageSource.POISON;
		}

		int now = tick();

		// Divine potion self-damage: the drink message lands on the same tick, every time.
		if (divineDrinkTick == now)
		{
			return DamageSource.SELF_DIVINE;
		}

		// A larva reaching the Doom: checked ahead of the projectile claim since 3426 is a
		// validated, zero-exception signal, and should not lose out to a same-tick projectile
		// landing by coincidence.
		if (larvaGraphicTick == now)
		{
			return DamageSource.LARVA;
		}

		// Claim a projectile that was due to land this tick, remembering which one it was.
		Deque<Integer> pending = incomingProjectiles.get(now);
		if (pending != null && !pending.isEmpty())
		{
			claimedProjectileId = pending.poll();
			return DamageSource.PROJECTILE;
		}

		if (bossIsBurrowed())
		{
			return DamageSource.TRAMPLE;
		}

		// Rocks, beam cannon and larva leaks have no confirmed signal yet, so they land here
		// rather than being guessed at. See PLAN.md section 8.
		return DamageSource.UNATTRIBUTED;
	}

	private boolean bossIsBurrowed()
	{
		Player local = client.getLocalPlayer();
		if (local == null)
		{
			return false;
		}

		for (NPC npc : client.getTopLevelWorldView().npcs())
		{
			if (npc.getId() == DoomData.NPC_BURROWED)
			{
				return true;
			}
		}
		return false;
	}

	// -------------------------------------------------------------------- ticks

	@Subscribe
	public void onGameTick(GameTick event)
	{
		int now = tick();

		if (ticksSinceLogin >= 0)
		{
			ticksSinceLogin++;
		}

		// Safety net: if the boss spawn was missed, do not lose the delve entirely.
		if (pendingLevel >= 0 && now - pendingLevelTick >= PENDING_START_TIMEOUT_TICKS)
		{
			int level = pendingLevel;
			pendingLevel = -1;
			log.debug("Doom spawn not seen; starting delve {} on timeout", level);
			beginDelve(level);
		}

		// Projectiles that were due before this tick were never claimed; drop them.
		incomingProjectiles.entrySet().removeIf(entry -> entry.getKey() < now);

		// Keep the sniffer's context window short so it stays cheap.
		recentProjectiles.removeIf(p -> p[0] < now - CONTEXT_WINDOW_TICKS);
		recentGraphics.removeIf(g -> g[0] < now - GFX_CONTEXT_WINDOW_TICKS);
	}

	/**
	 * Close out whatever delve is in progress.
	 *
	 * Without this the final delve of a session is silently lost: a record is only completed when
	 * the *next* delve-start message arrives, so leaving after a kill dropped it entirely. Must be
	 * called on logout, world hop and plugin shutdown.
	 *
	 * A delve that was already killed keeps its KILLED outcome -- only a still-running one is
	 * marked ABANDONED.
	 */
	public void finishCurrentIfAny()
	{
		if (current != null)
		{
			finishCurrent();
		}
	}
}
