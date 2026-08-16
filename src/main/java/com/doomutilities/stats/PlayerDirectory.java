package com.doomutilities.stats;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.Player;

import static net.runelite.client.RuneLite.RUNELITE_DIR;

/**
 * Resolves the per-player folder everything is written to and read from.
 *
 * Shared rather than duplicated because of one non-obvious rule: the name must be remembered while
 * logged in and reused afterwards. Logging out finalises the delve in progress and flushes it, and
 * by then {@code getLocalPlayer()} is already null -- so a live lookup at write time files that
 * data under "unknown" and splits it away from the rest of the session.
 */
@Singleton
public class PlayerDirectory
{
	private final Client client;

	private String knownUsername;

	@Inject
	PlayerDirectory(Client client)
	{
		this.client = client;
	}

	/**
	 * Called while logged in so the name survives into the logout flush.
	 *
	 * @return true only when the name actually changed, which is the moment anything reading from
	 *     this folder becomes able to find it. Before login the folder resolves to "unknown" and is
	 *     empty, so a reader that loads once at startup and never again shows nothing at all --
	 *     that transition is the signal it needs.
	 */
	public boolean remember()
	{
		Player local = client.getLocalPlayer();
		if (local == null || local.getName() == null || local.getName().isEmpty())
		{
			return false;
		}

		String resolved = local.getName().replaceAll("[^a-zA-Z0-9_-]", "_");
		if (resolved.equals(knownUsername))
		{
			return false;
		}

		knownUsername = resolved;
		return true;
	}

	public String username()
	{
		return knownUsername != null ? knownUsername : "unknown";
	}

	/** The player's folder, created if needed. */
	public Path dir() throws IOException
	{
		Path dir = Paths.get(RUNELITE_DIR.getPath(), "doom-utilities", username());
		Files.createDirectories(dir);
		return dir;
	}

	/** The player's folder if it already exists, or null. Never creates anything. */
	public Path existingDir()
	{
		Path dir = Paths.get(RUNELITE_DIR.getPath(), "doom-utilities", username());
		return Files.isDirectory(dir) ? dir : null;
	}
}
