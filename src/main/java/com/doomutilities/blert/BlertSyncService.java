package com.doomutilities.blert;

import com.doomutilities.DoomUtilitiesConfig;
import com.google.gson.Gson;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.RuneLite;

/**
 * Keeps a local copy of the player's Blert Doom runs, and optionally a pool of fast public runs,
 * then has doom-pace turn them into summaries for the panel.
 *
 * Everything runs on RuneLite's background executor, never on the client thread.
 */
@Slf4j
@Singleton
public class BlertSyncService
{
	public static final Path STORE = RuneLite.RUNELITE_DIR.toPath().resolve("doom-utilities").resolve("blert");
	private static final String BASE_URL = "https://blert.io";

	private final DoomUtilitiesConfig config;
	private final ScheduledExecutorService executor;
	private final Gson gson;
	private final AtomicBoolean running = new AtomicBoolean();
	private ScheduledFuture<?> pending;

	@Inject
	BlertSyncService(DoomUtilitiesConfig config, ScheduledExecutorService executor, Gson gson)
	{
		this.config = config;
		this.executor = executor;
		this.gson = gson;
	}

	/** Schedules a sync after the configured delay, giving Blert time to finish the run. */
	public synchronized void scheduleAfterRun(String player, Consumer<String> report)
	{
		if (!config.blertSyncEnabled())
		{
			return;
		}
		if (pending != null)
		{
			pending.cancel(false);
		}
		pending = executor.schedule(() -> run(player, false, report),
			config.blertSyncDelaySeconds(), TimeUnit.SECONDS);
	}

	/** Starts a sync now. With {@code pool}, also downloads fast public runs to compare against. */
	public void syncNow(String player, boolean pool, Consumer<String> report)
	{
		executor.execute(() -> run(player, pool, report));
	}

	public synchronized void cancel()
	{
		if (pending != null)
		{
			pending.cancel(false);
			pending = null;
		}
	}

	private void run(String fallbackPlayer, boolean pool, Consumer<String> report)
	{
		String player = config.blertUsername().trim();
		if (player.isEmpty())
		{
			player = fallbackPlayer;
		}
		if (player == null || player.isEmpty())
		{
			report.accept("Blert sync: set your Blert username in the plugin settings.");
			return;
		}
		if (!running.compareAndSet(false, true))
		{
			report.accept("Blert sync is already running.");
			return;
		}
		try
		{
			BlertSync sync = new BlertSync(STORE, BASE_URL, gson, 1000);
			BlertSync.Result mine = sync.sync(player, BlertSync.FIRST_DEEP_DELVE, 1000, true);
			report.accept("Blert sync for " + player + ": " + mine + ".");

			if (pool)
			{
				report.accept("Downloading the comparison pool. This can take a while the first time.");
				BlertSync.Result p = sync.sync(null, config.blertPoolMinDelve(), config.blertPoolMaxRuns(), false);
				report.accept("Pool: " + p + ".");
			}

			String dir = config.doompacePath().trim();
			DoompaceRunner runner = new DoompaceRunner(config.pythonCommand().trim(),
				dir.isEmpty() ? null : Paths.get(dir));
			if (!runner.isConfigured())
			{
				report.accept("Runs saved to " + STORE + ". Set the doom-pace folder in settings to analyse them.");
				return;
			}
			int code = runner.export(STORE, player);
			report.accept(code == 0
				? "doom-pace updated your summaries in " + STORE.resolve("summaries") + "."
				: "doom-pace failed (exit " + code + "). See " + STORE.resolve("doompace.log") + ".");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
		catch (Exception e)
		{
			log.warn("Blert sync failed", e);
			report.accept("Blert sync failed: " + e.getMessage());
		}
		finally
		{
			running.set(false);
		}
	}
}
