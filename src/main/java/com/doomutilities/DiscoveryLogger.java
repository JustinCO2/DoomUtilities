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
 * Records every candidate signal during a delve to a dedicated TSV file, so damage sources and
 * phase boundaries can be identified from real data rather than guessed at.
 *
 * This writes no behaviour of its own -- it only observes. One recorded deep delve should be
 * enough to build the id tables the damage attributor needs.
 *
 * Format is one event per line: {@code tick <TAB> EVENT <TAB> key=value ...}
 */
@Slf4j
@Singleton
class DiscoveryLogger
{
	/** Deep delve region, from the Deep Delve Pacer plugin. */
	private static final int DELVE_REGION_ID = 14180;

	private static final DateTimeFormatter FILE_STAMP =
		DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	private final Client client;

	private BufferedWriter writer;
	private Path file;
	private boolean writeFailed;

	/** Last seen value per varbit/varp, so we only record actual changes. */
	private final Map<String, Integer> lastVarValues = new HashMap<>();

	private int ticksSinceStart;

	@Inject
	DiscoveryLogger(Client client)
	{
		this.client = client;
	}

	// ------------------------------------------------------------- file handling

	Path getFile()
	{
		return file;
	}

	void open()
	{
		close();
		writeFailed = false;
		ticksSinceStart = 0;
		lastVarValues.clear();
	}

	/**
	 * The file is created on first write, not when logging is switched on.
	 *
	 * Enabling the plugin before logging in means there is no player name yet, which previously
	 * dumped everything into an "unknown" folder. Deferring creation until the first recorded
	 * event guarantees a name exists, since events are only recorded inside the delve.
	 */
	private boolean ensureOpen()
	{
		if (writer != null)
		{
			return true;
		}
		if (writeFailed)
		{
			return false;
		}

		// Wait for a player name before creating anything. Widget, chat and game-state events all
		// fire at the login screen, so deferring to the first write is not enough on its own --
		// that is what put earlier logs in an "unknown" folder. Nothing before login is worth
		// recording anyway.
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

			file = dir.resolve("discovery-" + LocalDateTime.now().format(FILE_STAMP) + ".tsv");
			writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);

			writer.write("0\tMETA\trunelite=" + client.getRevision()
				+ " region=" + DELVE_REGION_ID
				+ " note=tick<TAB>event<TAB>details");
			writer.newLine();

			log.info("Doom Utilities discovery log: {}", file);
			return true;
		}
		catch (IOException e)
		{
			log.warn("Could not open discovery log", e);
			writeFailed = true;
			return false;
		}
	}

	void close()
	{
		if (writer != null)
		{
			try
			{
				writer.flush();
				writer.close();
			}
			catch (IOException ignored)
			{
				// Nothing useful to do on close failure.
			}
			writer = null;
		}
	}

	private void write(String event, String details)
	{
		if (!ensureOpen())
		{
			return;
		}

		try
		{
			writer.write(ticksSinceStart + "\t" + event + "\t" + details);
			writer.newLine();
		}
		catch (IOException e)
		{
			log.warn("Discovery log write failed, stopping", e);
			writeFailed = true;
		}
	}

	// ------------------------------------------------------------------- helpers

	private boolean inDelveRegion()
	{
		int[] regions = client.getTopLevelWorldView().getMapRegions();
		if (regions == null)
		{
			return false;
		}
		for (int region : regions)
		{
			if (region == DELVE_REGION_ID)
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

	// -------------------------------------------------------------------- events

	@Subscribe
	public void onGameTick(GameTick event)
	{
		ticksSinceStart++;

		if (!inDelveRegion())
		{
			return;
		}

		Player local = client.getLocalPlayer();
		if (local != null)
		{
			// A per-tick heartbeat. Player animation and position are how we will find the
			// "player can act again" boundary after a descent.
			write("TICK", "pos=" + pos(local.getWorldLocation())
				+ " anim=" + local.getAnimation()
				+ " pose=" + local.getPoseAnimation()
				+ " interacting=" + label(local.getInteracting())
				+ " hp=" + client.getBoostedSkillLevel(net.runelite.api.Skill.HITPOINTS));
		}

		if (writer != null && !writeFailed)
		{
			try
			{
				writer.flush();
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
}
