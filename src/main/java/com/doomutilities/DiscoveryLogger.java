package com.doomutilities;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.Client;
import net.runelite.api.GraphicsObject;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Projectile;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GraphicChanged;
import net.runelite.api.events.GraphicsObjectCreated;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.OverheadTextChanged;
import net.runelite.api.events.SoundEffectPlayed;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.client.eventbus.Subscribe;

import static net.runelite.client.RuneLite.RUNELITE_DIR;

/**
 * Records candidate signals during a delve, so damage sources and phase boundaries can be
 * identified from real data rather than guessed at.
 *
 * Two independent modes share the same event handlers:
 *
 * <ul>
 * <li><b>Explicit</b> -- the user turned on "Discovery logging". Every event is written straight
 * to disk, unconditionally, for as long as it stays on. This is the original behaviour.</li>
 * <li><b>Passive auto-capture</b> -- always on by default. Every event is kept in a small rolling
 * buffer (last {@link #RING_BEFORE_TICKS} ticks) in memory only, written nowhere. The moment
 * {@link #triggerBurst} is called -- from an unattributed hit -- that buffer is flushed to a
 * fresh file and live writing continues for {@link #BURST_AFTER_TICKS} more ticks. This is how
 * rocks, the beam cannon and larva leaks get identified without leaving full logging (and its
 * much larger files) on for an entire session.</li>
 * </ul>
 *
 * The two modes are mutually exclusive: while explicit logging is on, it already captures
 * everything, so triggers are a no-op.
 *
 * Format is one event per line: {@code tick <TAB> EVENT <TAB> key=value ...}
 */
@Slf4j
@Singleton
public class DiscoveryLogger
{
	private static final DateTimeFormatter FILE_STAMP =
		DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	/** How much history the passive ring buffer keeps, so a trigger has a "before" to flush. */
	private static final int RING_BEFORE_TICKS = 15;

	/** How long a burst keeps writing live after its most recent trigger, before closing. */
	private static final int BURST_AFTER_TICKS = 10;

	private final Client client;

	// ---- explicit mode: manually toggled, writes everything, unconditionally -----------------
	private BufferedWriter explicitWriter;
	private Path explicitFile;
	private boolean explicitMode;
	private boolean explicitWriteFailed;

	// ---- passive mode: rolling buffer, flushed to a file only when triggered -----------------
	private final Deque<BufferedLine> ring = new ArrayDeque<>();
	private BufferedWriter burstWriter;
	private Path burstFile;
	private int burstUntilTick = -1;

	/** Last seen value per varbit/varp, so we only record actual changes. */
	private final Map<String, Integer> lastVarValues = new HashMap<>();

	private int ticksSinceStart;

	@Inject
	DiscoveryLogger(Client client)
	{
		this.client = client;
	}

	Path getFile()
	{
		return explicitFile;
	}

	public Path getBurstFile()
	{
		return burstFile;
	}

	// -------------------------------------------------------------- explicit mode lifecycle

	/**
	 * Switches explicit (full, manual) logging on or off. Safe to call every time config changes;
	 * it is a no-op if the mode has not actually changed.
	 */
	public void setExplicitMode(boolean enabled)
	{
		if (enabled == explicitMode)
		{
			return;
		}

		explicitMode = enabled;

		if (enabled)
		{
			// Explicit logging captures everything itself, so a concurrent auto-capture burst
			// would just be redundant. File opens lazily on first write, same as before.
			closeBurst();
			explicitWriteFailed = false;
		}
		else
		{
			closeExplicit();
		}
	}

	/** Called on plugin shutdown, so neither file is left dangling. */
	public void shutdown()
	{
		setExplicitMode(false);
		closeBurst();
	}

	private boolean ensureExplicitOpen()
	{
		if (explicitWriter != null)
		{
			return true;
		}
		if (explicitWriteFailed)
		{
			return false;
		}

		// Wait for a player name before creating anything. Chat, widget and game-state events all
		// fire at the login screen, so deferring to the first write is not enough on its own.
		Player local = client.getLocalPlayer();
		if (local == null || local.getName() == null || local.getName().isEmpty())
		{
			return false;
		}

		try
		{
			String username = local.getName().replaceAll("[^a-zA-Z0-9_-]", "_");

			Path dir = Paths.get(RUNELITE_DIR.getPath(), "doom-utilities", username);
			Files.createDirectories(dir);

			explicitFile = dir.resolve("discovery-" + LocalDateTime.now().format(FILE_STAMP) + ".tsv");
			explicitWriter = Files.newBufferedWriter(explicitFile, StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);

			explicitWriter.write("0\tMETA\trunelite=" + client.getRevision()
				+ " region=" + DoomData.DELVE_REGION_ID
				+ " note=tick<TAB>event<TAB>details");
			explicitWriter.newLine();

			log.info("Doom Utilities discovery log: {}", explicitFile);
			return true;
		}
		catch (IOException e)
		{
			log.warn("Could not open discovery log", e);
			explicitWriteFailed = true;
			return false;
		}
	}

	private void closeExplicit()
	{
		if (explicitWriter != null)
		{
			try
			{
				explicitWriter.flush();
				explicitWriter.close();
			}
			catch (IOException ignored)
			{
				// Nothing useful to do on close failure.
			}
			explicitWriter = null;
		}
	}

	private void writeExplicit(String line)
	{
		if (!ensureExplicitOpen())
		{
			return;
		}

		try
		{
			explicitWriter.write(line);
			explicitWriter.newLine();
		}
		catch (IOException e)
		{
			log.warn("Discovery log write failed, stopping", e);
			explicitWriteFailed = true;
		}
	}

	// --------------------------------------------------------------- passive mode / bursts

	/**
	 * Flush the rolling buffer to a file and keep capturing live for a few more ticks.
	 *
	 * A no-op while explicit logging is on, since that already has everything. If a burst is
	 * already active, this extends it rather than starting a new file -- a cluster of unknown
	 * hits from the same mechanic lands in one file instead of being split across several.
	 */
	public void triggerBurst(String reason)
	{
		if (explicitMode)
		{
			return;
		}

		if (burstFile == null)
		{
			if (!openBurstFile())
			{
				return;
			}
			writeBurstRaw("META", "auto-capture triggered by: " + reason);
			for (BufferedLine buffered : ring)
			{
				writeBurst(buffered.line);
			}
		}
		else
		{
			writeBurstRaw("META", "re-triggered by: " + reason);
		}

		burstUntilTick = ticksSinceStart + BURST_AFTER_TICKS;
	}

	private boolean openBurstFile()
	{
		Player local = client.getLocalPlayer();
		String username = local != null && local.getName() != null && !local.getName().isEmpty()
			? local.getName().replaceAll("[^a-zA-Z0-9_-]", "_")
			: "unknown";

		try
		{
			Path dir = Paths.get(RUNELITE_DIR.getPath(), "doom-utilities", username);
			Files.createDirectories(dir);

			burstFile = dir.resolve("auto-discovery-" + LocalDateTime.now().format(FILE_STAMP) + ".tsv");
			burstWriter = Files.newBufferedWriter(burstFile, StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);

			log.info("Doom Utilities: auto-captured unattributed damage -> {}", burstFile);
			return true;
		}
		catch (IOException e)
		{
			log.warn("Could not open auto-discovery burst file", e);
			burstFile = null;
			return false;
		}
	}

	private void closeBurst()
	{
		if (burstWriter != null)
		{
			try
			{
				burstWriter.flush();
				burstWriter.close();
			}
			catch (IOException ignored)
			{
				// Nothing useful to do on close failure.
			}
			burstWriter = null;
		}
		burstFile = null;
		burstUntilTick = -1;
	}

	private void writeBurstRaw(String event, String details)
	{
		writeBurst(ticksSinceStart + "\t" + event + "\t" + details);
	}

	private void writeBurst(String line)
	{
		if (burstWriter == null)
		{
			return;
		}

		try
		{
			burstWriter.write(line);
			burstWriter.newLine();
			// Bursts are short and rare, so flushing every line is cheap and means a crash
			// mid-burst does not lose the very data it was capturing.
			burstWriter.flush();
		}
		catch (IOException e)
		{
			log.warn("Auto-discovery burst write failed, closing it", e);
			closeBurst();
		}
	}

	private void pruneRing()
	{
		while (!ring.isEmpty() && ring.peekFirst().tick < ticksSinceStart - RING_BEFORE_TICKS)
		{
			ring.pollFirst();
		}
	}

	// -------------------------------------------------------------------------- shared sink

	private void write(String event, String details)
	{
		String line = ticksSinceStart + "\t" + event + "\t" + details;

		if (explicitMode)
		{
			writeExplicit(line);
			return;
		}

		ring.addLast(new BufferedLine(ticksSinceStart, line));
		if (burstFile != null && ticksSinceStart <= burstUntilTick)
		{
			writeBurst(line);
		}
	}

	// ------------------------------------------------------------------------------ helpers

	private boolean inDelveRegion()
	{
		int[] regions = client.getTopLevelWorldView().getMapRegions();
		if (regions == null)
		{
			return false;
		}
		for (int region : regions)
		{
			if (region == DoomData.DELVE_REGION_ID)
			{
				return true;
			}
		}
		return false;
	}

	/** Short label for an actor, so lines stay readable. */
	private String label(Actor actor)
	{
		if (actor == null)
		{
			return "null";
		}
		if (actor == client.getLocalPlayer())
		{
			return "ME";
		}
		if (actor instanceof NPC)
		{
			NPC npc = (NPC) actor;
			return "npc:" + npc.getId() + ":" + npc.getName() + ":idx" + npc.getIndex();
		}
		return "player:" + actor.getName();
	}

	private String pos(WorldPoint point)
	{
		return point == null ? "?" : point.getX() + "," + point.getY() + "," + point.getPlane();
	}

	private int distanceToPlayer(WorldPoint point)
	{
		Player local = client.getLocalPlayer();
		if (local == null || point == null || local.getWorldLocation() == null)
		{
			return -1;
		}
		return local.getWorldLocation().distanceTo(point);
	}

	// -------------------------------------------------------------------------------- events

	@Subscribe
	public void onGameTick(GameTick event)
	{
		ticksSinceStart++;

		if (!explicitMode)
		{
			pruneRing();
			if (burstFile != null && ticksSinceStart > burstUntilTick)
			{
				closeBurst();
			}
		}

		if (!inDelveRegion())
		{
			return;
		}

		Player local = client.getLocalPlayer();
		if (local != null)
		{
			write("TICK", "pos=" + pos(local.getWorldLocation())
				+ " anim=" + local.getAnimation()
				+ " pose=" + local.getPoseAnimation()
				+ " interacting=" + label(local.getInteracting())
				+ " hp=" + client.getBoostedSkillLevel(net.runelite.api.Skill.HITPOINTS));
		}

		if (explicitMode && explicitWriter != null && !explicitWriteFailed)
		{
			try
			{
				explicitWriter.flush();
			}
			catch (IOException ignored)
			{
				// Flush failures are reported on the next write.
			}
		}
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		write("HITSPLAT", "on=" + label(event.getActor())
			+ " type=" + event.getHitsplat().getHitsplatType()
			+ " amount=" + event.getHitsplat().getAmount()
			+ " mine=" + event.getHitsplat().isMine());
	}

	@Subscribe
	public void onProjectileMoved(net.runelite.api.events.ProjectileMoved event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		Projectile projectile = event.getProjectile();
		if (projectile == null)
		{
			return;
		}

		// Only record each projectile once, as it is spawned.
		if (projectile.getRemainingCycles() != projectile.getEndCycle() - projectile.getStartCycle())
		{
			return;
		}

		Actor target = projectile.getTargetActor();
		boolean atMe = target != null && target == client.getLocalPlayer();

		write("PROJECTILE", "id=" + projectile.getId()
			+ " atMe=" + atMe
			+ " target=" + label(target)
			+ " source=" + label(projectile.getSourceActor())
			+ " remainingCycles=" + projectile.getRemainingCycles()
			+ " landsInTicks=" + (projectile.getRemainingCycles() / 30));
	}

	@Subscribe
	public void onGraphicsObjectCreated(GraphicsObjectCreated event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		GraphicsObject object = event.getGraphicsObject();
		if (object == null)
		{
			return;
		}

		WorldPoint point = WorldPoint.fromLocalInstance(client, object.getLocation());
		write("GFX_OBJECT", "id=" + object.getId()
			+ " pos=" + pos(point)
			+ " distToMe=" + distanceToPlayer(point));
	}

	@Subscribe
	public void onGraphicChanged(GraphicChanged event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		Actor actor = event.getActor();
		if (actor == null)
		{
			return;
		}

		// getSpotAnims rather than the deprecated getGraphic, and it captures every simultaneous
		// animation rather than only one -- which matters when several mechanics overlap.
		StringBuilder ids = new StringBuilder();
		for (ActorSpotAnim spotAnim : actor.getSpotAnims())
		{
			if (ids.length() > 0)
			{
				ids.append(',');
			}
			ids.append(spotAnim.getId());
		}

		write("SPOTANIM", "on=" + label(actor) + " graphics=[" + ids + "]");
	}

	@Subscribe
	public void onAnimationChanged(AnimationChanged event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		Actor actor = event.getActor();
		if (actor == null)
		{
			return;
		}

		// Player animations matter for potion drinks; boss animations for attack identification.
		boolean interesting = actor == client.getLocalPlayer()
			|| (actor instanceof NPC && DoomData.isDoom(((NPC) actor).getId()));

		if (!interesting)
		{
			return;
		}

		write("ANIM", "on=" + label(actor) + " anim=" + actor.getAnimation());
	}

	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		NPC npc = event.getNpc();
		write("NPC_SPAWN", "npc=" + label(npc)
			+ " pos=" + pos(npc.getWorldLocation())
			+ " distToMe=" + distanceToPlayer(npc.getWorldLocation()));
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		NPC npc = event.getNpc();
		write("NPC_DESPAWN", "npc=" + label(npc)
			+ " pos=" + pos(npc.getWorldLocation())
			+ " dead=" + npc.isDead());
	}

	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		write("NPC_CHANGED", "npc=" + label(event.getNpc())
			+ " oldId=" + (event.getOld() == null ? "?" : event.getOld().getId()));
	}

	@Subscribe
	public void onActorDeath(ActorDeath event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		write("ACTOR_DEATH", "actor=" + label(event.getActor()));
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		write("CHAT", "type=" + event.getType() + " msg=" + event.getMessage());
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		String key = event.getVarbitId() + "/" + event.getVarpId();
		Integer previous = lastVarValues.put(key, event.getValue());
		if (previous != null && previous == event.getValue())
		{
			return;
		}

		write("VAR", "varbit=" + event.getVarbitId()
			+ " varp=" + event.getVarpId()
			+ " value=" + event.getValue()
			+ " was=" + (previous == null ? "?" : previous));
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		write("WIDGET_OPEN", "group=" + event.getGroupId());
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		write("WIDGET_CLOSE", "group=" + event.getGroupId());
	}

	@Subscribe
	public void onSoundEffectPlayed(SoundEffectPlayed event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		write("SOUND", "id=" + event.getSoundId());
	}

	@Subscribe
	public void onOverheadTextChanged(OverheadTextChanged event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		write("OVERHEAD", "on=" + label(event.getActor()) + " text=" + event.getOverheadText());
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		if (!inDelveRegion())
		{
			return;
		}

		// Needed to spot divine potion drinks, whose self-damage must not count against the run.
		write("CONTAINER", "id=" + event.getContainerId());
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		write("GAMESTATE", "state=" + event.getGameState()
			+ " inDelveRegion=" + inDelveRegion());
	}

	private static final class BufferedLine
	{
		final int tick;
		final String line;

		BufferedLine(int tick, String line)
		{
			this.tick = tick;
			this.line = line;
		}
	}
}
