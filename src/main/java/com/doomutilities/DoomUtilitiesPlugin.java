package com.doomutilities;

import com.doomutilities.blert.BlertSyncService;
import com.doomutilities.panel.DoomUtilitiesPanel;
import com.doomutilities.panel.PanelIcon;
import com.doomutilities.stats.DelveOutcome;
import com.doomutilities.stats.DelveRecord;
import com.doomutilities.stats.DelveStatsTracker;
import com.doomutilities.stats.DelveStatsWriter;
import com.doomutilities.stats.DelveStore;
import com.doomutilities.stats.PlayerDirectory;
import com.doomutilities.stats.SplitFormatter;
import com.google.inject.Provides;
import java.awt.Color;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Inject;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.HitsplatID;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.CommandExecuted;
import net.runelite.api.events.FakeXpDrop;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.InteractingChanged;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.NpcUtil;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ColorUtil;
import net.runelite.client.util.Text;

/**
 * Tooling for the Doom of Mokhaiotl.
 *
 * Currently: a predicted death highlight. It recolours the boss the instant an XP drop shows the
 * hit you just landed will kill it -- before the death animation starts and before the health bar
 * moves. The estimate is always reconciled against reality, so a wrong prediction rolls back.
 */
@Slf4j
@PluginDescriptor(
	name = "Doom Utilities",
	description = "Tooling for the Doom of Mokhaiotl",
	tags = {"doom", "mokhaiotl", "delve", "boss", "predict", "highlight"}
)
public class DoomUtilitiesPlugin extends Plugin
{
	private static final Set<MenuAction> NPC_MENU_ACTIONS = EnumSet.of(
		MenuAction.NPC_FIRST_OPTION,
		MenuAction.NPC_SECOND_OPTION,
		MenuAction.NPC_THIRD_OPTION,
		MenuAction.NPC_FOURTH_OPTION,
		MenuAction.NPC_FIFTH_OPTION,
		MenuAction.EXAMINE_NPC,
		MenuAction.WIDGET_TARGET_ON_NPC
	);

	/** Ticks to wait after the confirming hitsplat before checking the bar and rolling back. */
	private static final int REVERT_TICKS = 2;

	/**
	 * How long a prediction may stand with no hitsplat at all before being abandoned.
	 *
	 * Generous on purpose: the normal case is a splat within three ticks, so this only fires when
	 * something went wrong (target lost, damage attributed to the wrong NPC).
	 */
	private static final int UNCONFIRMED_TIMEOUT_TICKS = 12;

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private PredictedDeathOverlay overlay;

	@Inject
	private DoomUtilitiesConfig config;

	@Inject
	private NpcUtil npcUtil;

	@Inject
	private DamageEstimator estimator;

	@Inject
	private EventBus eventBus;

	@Inject
	private DiscoveryLogger discoveryLogger;

	@Inject
	private DelveStatsTracker delveStats;

	@Inject
	private DelveStatsWriter delveStatsWriter;

	@Inject
	private DelveStore delveStore;

	@Inject
	private PlayerDirectory playerDirectory;

	@Inject
	private DoomUtilitiesPanel panel;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private FadeTransitionHider fadeTransitionHider;

	@Inject
	private BlertSyncService blertSync;

	private NavigationButton navigationButton;

	private boolean discoveryRegistered;
	private boolean delveStatsRegistered;
	private boolean fadeHiderRegistered;

	/** Tracks region transitions so leaving the delve can finalise the run exactly once. */
	private boolean wasInDelveRegion;

	/** How many completed delves have already been flushed to CSV. */
	private int delvesWritten;

	private final DelveTracker delveTracker = new DelveTracker();

	/** Tracked Doom instances keyed by NPC index, so a form change never loses the HP model. */
	@Getter
	private final Map<Integer, TrackedNpc> tracked = new ConcurrentHashMap<>();

	private int lastOpponentIndex = -1;

	@Provides
	DoomUtilitiesConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(DoomUtilitiesConfig.class);
	}

	@Override
	protected void startUp()
	{
		overlayManager.add(overlay);
		syncDiscoveryLogging();
		syncDelveStats();
		syncFadeTransitionHider();
		syncPanel();

		clientThread.invokeLater(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				estimator.primeExperience();
				estimator.syncAttackStyle();
				rescanNpcs();
			}
		});
	}

	@Override
	protected void shutDown()
	{
		blertSync.cancel();
		overlayManager.remove(overlay);
		if (discoveryRegistered)
		{
			eventBus.unregister(discoveryLogger);
			discoveryRegistered = false;
		}
		discoveryLogger.shutdown();
		if (fadeHiderRegistered)
		{
			eventBus.unregister(fadeTransitionHider);
			fadeHiderRegistered = false;
		}
		// Close out the in-progress delve first, or the last one of the session is lost.
		delveStats.finishCurrentIfAny();
		flushDelveStats(true);
		setDelveStats(false);
		setPanel(false);
		tracked.clear();
		estimator.reset();
		delveTracker.reset();
		lastOpponentIndex = -1;
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!DoomUtilitiesConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}

		switch (event.getKey())
		{
			case "discoveryLogging":
			case "autoCaptureUnknownDamage":
				syncDiscoveryLogging();
				break;
			case "delveStatsEnabled":
				syncDelveStats();
				// Auto-capture is gated on delve stats being on too, since that is what detects
				// an unknown hit in the first place.
				syncDiscoveryLogging();
				break;
			case "perfectSoundId":
				previewSound(config.perfectSoundId());
				break;
			case "greatSoundId":
				previewSound(config.greatSoundId());
				break;
			case "hideDelveTransitionFade":
				syncFadeTransitionHider();
				break;
			case "showPanel":
				syncPanel();
				break;
		}
	}

	private void syncPanel()
	{
		setPanel(config.showPanel());
	}

	private void setPanel(boolean enabled)
	{
		if (enabled == (navigationButton != null))
		{
			return;
		}

		if (enabled)
		{
			navigationButton = NavigationButton.builder()
				.tooltip("Doom Utilities")
				.icon(PanelIcon.create())
				.priority(6)
				.panel(panel)
				.build();
			clientToolbar.addNavigation(navigationButton);
			panel.reload();
		}
		else
		{
			clientToolbar.removeNavigation(navigationButton);
			navigationButton = null;
		}
	}

	private void syncFadeTransitionHider()
	{
		boolean enabled = config.hideDelveTransitionFade();
		if (enabled == fadeHiderRegistered)
		{
			return;
		}

		if (enabled)
		{
			eventBus.register(fadeTransitionHider);
		}
		else
		{
			eventBus.unregister(fadeTransitionHider);
		}
		fadeHiderRegistered = enabled;
	}

	/**
	 * Play a sound id as soon as it is typed into the config.
	 *
	 * RuneLite's config panel has no button item type, so a "test" control cannot sit beside the
	 * field. Previewing on edit is arguably better anyway: the feedback arrives exactly when you
	 * are choosing, with no extra click and no UI to find.
	 */
	private void previewSound(int soundId)
	{
		if (soundId > 0)
		{
			clientThread.invokeLater(() -> client.playSoundEffect(soundId));
		}
	}

	/**
	 * {@code ::doomsound <id>} plays any sound without committing it to the config, for browsing
	 * candidates before settling on one.
	 */
	@Subscribe
	public void onCommandExecuted(CommandExecuted event)
	{
		if ("doomsync".equalsIgnoreCase(event.getCommand()))
		{
			String[] args = event.getArguments();
			boolean pool = args.length > 0 && "pool".equalsIgnoreCase(args[0].trim());
			sendConsole(pool ? "Syncing your Blert runs and the comparison pool..." : "Syncing your Blert runs...");
			blertSync.syncNow(localPlayerName(), pool, this::sendConsole);
			return;
		}

		if (!"doomsound".equalsIgnoreCase(event.getCommand()))
		{
			return;
		}

		String[] args = event.getArguments();
		if (args.length < 1)
		{
			sendConsole("Usage: ::doomsound <sound id>   e.g. ::doomsound 3924");
			return;
		}

		try
		{
			int soundId = Integer.parseInt(args[0].trim());
			previewSound(soundId);
			sendConsole("Playing sound " + soundId);
		}
		catch (NumberFormatException e)
		{
			sendConsole("'" + args[0] + "' is not a sound id.");
		}
	}

	private String localPlayerName()
	{
		Player local = client.getLocalPlayer();
		return local == null || local.getName() == null ? "" : Text.sanitize(local.getName());
	}

	private void sendConsole(String message)
	{
		chatMessageManager.queue(QueuedMessage.builder()
			.type(ChatMessageType.CONSOLE)
			.runeLiteFormattedMessage(message)
			.build());
	}

	private void syncDelveStats()
	{
		setDelveStats(config.delveStatsEnabled());
	}

	private void setDelveStats(boolean enabled)
	{
		if (enabled == delveStatsRegistered)
		{
			return;
		}

		if (enabled)
		{
			delveStats.reset();
			delveStatsWriter.startNewFile();
			delvesWritten = 0;
			eventBus.register(delveStats);
			delveStatsRegistered = true;
		}
		else
		{
			eventBus.unregister(delveStats);
			delveStatsRegistered = false;
		}
	}

	/**
	 * Write any newly completed delves. Rows are appended as each delve finishes rather than
	 * buffered to the end, so a crash or a forced logout cannot lose the session.
	 */
	private void flushDelveStats(boolean withSummary)
	{
		if (!delveStatsRegistered)
		{
			return;
		}

		List<DelveRecord> records = delveStats.getCompleted();
		boolean wroteAny = false;

		while (delvesWritten < records.size())
		{
			DelveRecord record = records.get(delvesWritten);
			delvesWritten++;

			// Damage is logged regardless: knowing what killed you is the most useful part of a
			// failed delve. Timings are not -- a delve that ended early has partial segments, and
			// logging them would put meaningless rows next to real ones.
			delveStatsWriter.appendDamage(record);

			// The canonical store keeps every delve, outcome included. Filtering happens at read
			// time, where a pace calculation can exclude a death while a damage view still shows
			// it -- a distinction that is impossible to recover once the row is dropped on write.
			delveStore.append(record);
			wroteAny = true;

			if (record.getOutcome() != DelveOutcome.KILLED)
			{
				continue;
			}

			delveStatsWriter.append(record);
			delveStatsWriter.appendSplit(record, records);

			if (config.chatSplits())
			{
				chatMessageManager.queue(QueuedMessage.builder()
					.type(ChatMessageType.CONSOLE)
					.runeLiteFormattedMessage(SplitFormatter.toChatMessage(record, records))
					.build());
			}
		}

		// Drain anything the sniffer could not classify.
		delveStatsWriter.appendUnknownDamage(delveStats.getUnknownDamageReports());
		delveStats.getUnknownDamageReports().clear();

		// Rewrite the summary whenever the picture changed, or on an explicit run-ending event.
		if (wroteAny || withSummary)
		{
			delveStatsWriter.writeSummary(records);
		}

		// The panel reads from disk, so it only needs waking when disk changed.
		if (wroteAny && navigationButton != null)
		{
			panel.reload();
		}
	}

	/**
	 * Discovery logging has two independent reasons to be registered on the event bus: the user
	 * explicitly turned it on, or passive auto-capture is armed and waiting for an unknown hit.
	 * Either one needs the subscriber attached; neither needs it when both are off.
	 */
	private void syncDiscoveryLogging()
	{
		boolean explicit = config.discoveryLogging();
		boolean autoCapture = config.autoCaptureUnknownDamage() && config.delveStatsEnabled();
		boolean shouldRegister = explicit || autoCapture;

		if (shouldRegister != discoveryRegistered)
		{
			if (shouldRegister)
			{
				eventBus.register(discoveryLogger);
			}
			else
			{
				eventBus.unregister(discoveryLogger);
			}
			discoveryRegistered = shouldRegister;
		}

		discoveryLogger.setExplicitMode(explicit);
	}

	// ------------------------------------------------------------- npc tracking

	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		maybeTrack(event.getNpc());
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
		NPC npc = event.getNpc();
		if (npc != null)
		{
			tracked.remove(npc.getIndex());
		}
	}

	/**
	 * The Doom swaps between three NPC ids as it shields and burrows. Keep the existing HP model
	 * across the transform rather than starting over; only re-evaluate its max HP.
	 */
	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		NPC npc = event.getNpc();
		if (npc == null)
		{
			return;
		}

		TrackedNpc existing = tracked.get(npc.getIndex());
		if (existing != null)
		{
			applyMaxHp(existing);
			return;
		}

		maybeTrack(npc);
	}

	private void maybeTrack(NPC npc)
	{
		if (npc == null || tracked.containsKey(npc.getIndex()) || !DoomData.isDoom(npc.getId()))
		{
			return;
		}

		TrackedNpc trackedNpc = new TrackedNpc(npc, 0, client.getTickCount());
		applyMaxHp(trackedNpc);
		trackedNpc.setHp(trackedNpc.getMaxHp());
		tracked.put(npc.getIndex(), trackedNpc);

		if (config.debugLogging())
		{
			log.info("[track] Doom id={} index={} delve={} maxHp={}",
				npc.getId(), npc.getIndex(), effectiveDelveLevel(), trackedNpc.getMaxHp());
		}
	}

	private void rescanNpcs()
	{
		tracked.clear();

		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}

		for (NPC npc : client.getTopLevelWorldView().npcs())
		{
			maybeTrack(npc);
		}
	}

	private void applyMaxHp(TrackedNpc trackedNpc)
	{
		int resolved = DoomData.maxHpForDelve(effectiveDelveLevel());
		if (resolved <= 0 || resolved == trackedNpc.getMaxHp())
		{
			return;
		}

		boolean wasFull = trackedNpc.getHp() >= trackedNpc.getMaxHp();
		trackedNpc.setMaxHp(resolved);
		trackedNpc.setHp(wasFull ? resolved : Math.min(trackedNpc.getHp(), resolved));
	}

	/**
	 * The delve level is read from the "Delve level: N" message that opens every delve, so it is
	 * always known -- even when the plugin is enabled mid-run. No manual override needed.
	 */
	private int effectiveDelveLevel()
	{
		return delveTracker.getCurrentLevel();
	}

	private boolean isInDelveRegion()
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

	// ------------------------------------------------------------ damage intake

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();

		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
		{
			// Logging out after a kill would otherwise drop that delve entirely.
			delveStats.finishCurrentIfAny();
			flushDelveStats(false);

			estimator.reset();
			delveTracker.reset();
			tracked.clear();
			lastOpponentIndex = -1;
		}
		else if (state == GameState.LOGGED_IN)
		{
			estimator.primeExperience();
			estimator.syncAttackStyle();
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (estimator.attackStyleVarsChanged())
		{
			estimator.syncAttackStyle();
		}
	}

	@Subscribe
	public void onInteractingChanged(InteractingChanged event)
	{
		if (event.getSource() != client.getLocalPlayer())
		{
			return;
		}

		Actor target = event.getTarget();
		if (target instanceof NPC)
		{
			rememberOpponent((NPC) target);
		}
	}

	/**
	 * Only the Doom is ever the prediction's target.
	 *
	 * Previously any interacted NPC took the slot, which broke the highlight during the burrow
	 * phase specifically: that is when grubs get blowpiped for 3t chains, so the target became a
	 * larva, and the bow's XP drop then resolved to an untracked NPC and predicted nothing.
	 */
	private void rememberOpponent(NPC npc)
	{
		if (npc != null && DoomData.isDoom(npc.getId()))
		{
			lastOpponentIndex = npc.getIndex();
		}
	}

	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		TrackedNpc target = resolveTarget();
		int damage = estimator.onStatChanged(
			event.getSkill(), event.getXp(), DoomData.XP_BONUS_MULTIPLIER);
		if (damage > 0)
		{
			applyPredictedDamage(target, damage, event.getSkill().name());
		}
	}

	@Subscribe
	public void onFakeXpDrop(FakeXpDrop event)
	{
		estimator.onFakeXpDrop(event.getSkill(), event.getXp());
	}

	/**
	 * The prediction. Damage inferred from the XP drop is queued against our own HP model, and
	 * the boss flips to the dead colour the instant the queue covers its remaining HP.
	 */
	private void applyPredictedDamage(TrackedNpc target, int damage, String source)
	{
		if (target == null || target.getMaxHp() <= 0)
		{
			return;
		}

		// The shield is a separate 500 HP pool. XP earned against it is real XP, but it is not
		// damage to the boss's health, so counting it here would desync the model badly.
		if (DoomData.DAMAGE_IMMUNE_FORMS.contains(target.getNpc().getId()))
		{
			return;
		}

		int hpBefore = target.getHp();
		boolean wasDead = target.isDead();
		target.applyPredictedDamage(damage);

		if (!wasDead && target.isDead())
		{
			target.setPredictedTick(client.getTickCount());
		}

		if (config.debugLogging())
		{
			log.info("[predict] {} est={} hp={} queued={} -> {}",
				source, damage, hpBefore, target.getQueuedDamage(),
				target.isDead() ? "DEAD" : "alive");
		}
	}

	private TrackedNpc resolveTarget()
	{
		Player local = client.getLocalPlayer();
		if (local != null && local.getInteracting() instanceof NPC)
		{
			rememberOpponent((NPC) local.getInteracting());
		}

		// Fall back to the only tracked Doom when nothing has been remembered yet -- there is
		// never more than one, so there is no ambiguity to resolve.
		TrackedNpc byIndex = lastOpponentIndex >= 0 ? tracked.get(lastOpponentIndex) : null;
		if (byIndex != null)
		{
			return byIndex;
		}

		return tracked.size() == 1 ? tracked.values().iterator().next() : null;
	}

	/**
	 * Real hitsplats are the authority. HP moves by the amount that actually landed and the
	 * queued prediction is cleared, so an overshoot can never compound across hits.
	 */
	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		Actor actor = event.getActor();
		if (!(actor instanceof NPC))
		{
			return;
		}

		TrackedNpc trackedNpc = tracked.get(((NPC) actor).getIndex());
		if (trackedNpc == null || DoomData.DAMAGE_IMMUNE_FORMS.contains(trackedNpc.getNpc().getId()))
		{
			return;
		}

		int amount = event.getHitsplat().getAmount();
		if (amount == 0)
		{
			return;
		}

		boolean heal = event.getHitsplat().getHitsplatType() == HitsplatID.HEAL;

		// Log the estimate against what actually landed. Over a few hits this gives the boss's
		// true XP bonus directly:  bonus% = (estimate / actual - 1) * 100
		if (config.debugLogging() && !heal)
		{
			int estimate = trackedNpc.getQueuedDamage();
			String ratio = estimate > 0 && amount > 0
				? String.format("%.3f", (double) estimate / amount)
				: "n/a";
			log.info("[actual]  hitsplat={} est={} est/actual={} hp {} -> {}",
				amount, estimate, ratio, trackedNpc.getHp(), trackedNpc.getHp() - amount);
		}

		trackedNpc.applyHitsplat(amount, heal);

		if (trackedNpc.isDead() && trackedNpc.getDeathTick() == 0)
		{
			trackedNpc.setDeathTick(client.getTickCount());
		}
	}

	// ------------------------------------------------------------------- ticks

	@Subscribe
	public void onGameTick(GameTick event)
	{
		// Capture the name while it is still available; the logout flush happens after it is gone.
		// The first time it resolves is also the first time the player's stored runs can be found
		// at all, so that is when the panel gets told to look again.
		if (playerDirectory.remember() && navigationButton != null)
		{
			panel.reload();
		}

		// Leaving the delve area ends the run: close out anything in progress and finalise the
		// summary, so it survives however the session actually ends.
		boolean inRegion = isInDelveRegion();
		if (wasInDelveRegion && !inRegion)
		{
			delveStats.finishCurrentIfAny();
			flushDelveStats(true);
			blertSync.scheduleAfterRun(localPlayerName(), this::sendConsole);
		}
		wasInDelveRegion = inRegion;

		flushDelveStats(false);

		TrackedNpc deferredTarget = resolveTarget();
		int deferred = estimator.resolveDeferred(DoomData.XP_BONUS_MULTIPLIER);
		if (deferred > 0)
		{
			applyPredictedDamage(deferredTarget, deferred, "deferred");
		}
		estimator.endTick();

		int tick = client.getTickCount();

		for (TrackedNpc trackedNpc : tracked.values())
		{
			NPC npc = trackedNpc.getNpc();
			if (npc == null)
			{
				continue;
			}

			// The game has confirmed it: stop predicting and just say it is dead.
			if (npcUtil.isDying(npc))
			{
				trackedNpc.markConfirmedDead();
				continue;
			}

			if (trackedNpc.isDead())
			{
				// A prediction is sticky until a hitsplat lands to judge it. Starting the revert
				// clock on the prediction itself would drop the highlight before a ranged killing
				// blow even arrives -- its splat trails the XP drop by up to three ticks.
				if (trackedNpc.getDeathTick() > 0)
				{
					if (tick >= trackedNpc.getDeathTick() + REVERT_TICKS)
					{
						// Confirmed wrong: a splat landed and it is still standing.
						trackedNpc.revive(healthFromBar(trackedNpc));
					}
				}
				else if (tick >= trackedNpc.getPredictedTick() + UNCONFIRMED_TIMEOUT_TICKS)
				{
					// Backstop: no splat ever arrived, so nothing will ever judge this. Rather
					// than stay red forever, give up and resync.
					trackedNpc.revive(healthFromBar(trackedNpc));
				}
				continue;
			}

			// Ground truth: the real health bar. It is coarse, but if our estimate has drifted
			// outside the window it allows, our estimate is provably wrong -- pull it back.
			int[] bounds = healthBounds(trackedNpc);
			if (bounds != null)
			{
				int before = trackedNpc.getHp();
				trackedNpc.clampHp(bounds[0], bounds[1]);
				if (config.debugLogging() && before != trackedNpc.getHp())
				{
					log.info("[clamp] hp {} -> {} (bar allows {}..{})",
						before, trackedNpc.getHp(), bounds[0], bounds[1]);
				}
			}
		}
	}

	/**
	 * The window of HP values the visible health bar permits.
	 *
	 * Adapted from RuneLite's Opponent Info plugin. The bar is coarse -- roughly 18 HP per step
	 * at this boss -- so it is a sanity bound, not a substitute for the XP tracking.
	 */
	private int[] healthBounds(TrackedNpc trackedNpc)
	{
		NPC npc = trackedNpc.getNpc();
		int ratio = npc.getHealthRatio();
		int scale = npc.getHealthScale();
		int maxHp = trackedNpc.getMaxHp();

		if (ratio <= 0 || scale <= 0 || maxHp <= 0)
		{
			// No health bar showing, so it tells us nothing.
			return null;
		}

		int minHealth = 1;
		int maxHealth;

		if (scale > 1)
		{
			if (ratio > 1)
			{
				minHealth = (maxHp * (ratio - 1) + scale - 2) / (scale - 1);
			}
			maxHealth = (maxHp * ratio - 1) / (scale - 1);
			if (maxHealth > maxHp)
			{
				maxHealth = maxHp;
			}
		}
		else
		{
			maxHealth = maxHp;
		}

		if (minHealth > maxHealth)
		{
			minHealth = maxHealth;
		}

		return new int[]{minHealth, maxHealth};
	}

	/** Midpoint of the bar's range, used when resyncing after a wrong prediction. */
	private int healthFromBar(TrackedNpc trackedNpc)
	{
		int[] bounds = healthBounds(trackedNpc);
		return bounds == null ? 0 : (bounds[0] + bounds[1] + 1) / 2;
	}

	// ------------------------------------------------------------------- delve

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (event.getType() != ChatMessageType.GAMEMESSAGE
			&& event.getType() != ChatMessageType.SPAM)
		{
			return;
		}

		if (!delveTracker.onGameMessage(Text.removeTags(event.getMessage())))
		{
			return;
		}

		if (config.debugLogging())
		{
			log.info("[delve] now on level {}", effectiveDelveLevel());
		}

		// Next delve means a different boss HP, so refresh everything we are tracking.
		for (TrackedNpc trackedNpc : tracked.values())
		{
			applyMaxHp(trackedNpc);
		}
	}

	// -------------------------------------------------------------------- menu

	@Subscribe
	public void onMenuEntryAdded(MenuEntryAdded event)
	{
		if (!config.predictedDeathEnabled() || !config.recolorMenu() || tracked.isEmpty())
		{
			return;
		}

		MenuEntry entry = event.getMenuEntry();
		if (!NPC_MENU_ACTIONS.contains(entry.getType()))
		{
			return;
		}

		TrackedNpc trackedNpc = tracked.get(event.getIdentifier());
		if (trackedNpc == null)
		{
			return;
		}

		Color color = trackedNpc.isDead() ? config.deadColor() : config.aliveColor();
		entry.setTarget(ColorUtil.prependColorTag(Text.removeTags(event.getTarget()), color));
	}
}