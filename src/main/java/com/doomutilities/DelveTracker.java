package com.doomutilities;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tracks which delve level you are on, so the Doom's max HP can be looked up.
 *
 * The boss's HP is not fixed -- it climbs with delve level and then drops again for deep delves --
 * so the client's static NPC health data is wrong for almost every delve. The level is announced
 * in a game message when a delve completes, the same signal the Deep Delve Pacer plugin uses.
 */
class DelveTracker
{
	/**
	 * Fires on completion. Levels 1-8 read "Delve level: N duration: ...", deep delves read
	 * "Delve level: 8+ (N) duration: ...".
	 */
	private static final Pattern LEVEL_COMPLETE =
		Pattern.compile("^Delve level: (\\d+)(?:\\+ \\((\\d+)\\))? duration:");

	/**
	 * "Delve level: 4" / "Delve level: 8+ (9)" -- announces a delve STARTING.
	 *
	 * This is the authoritative signal and it fires at the top of every delve, so the level is
	 * known even when the plugin is enabled mid-run. Relying on completion messages alone meant
	 * assuming level 1 until the first delve finished, which is why a manual override existed.
	 */
	private static final Pattern LEVEL_START =
		Pattern.compile("^Delve level: (\\d+)(?:\\+ \\((\\d+)\\))?$");

	private int currentLevel = 1;

	/**
	 * @return true if the delve level changed as a result of this message.
	 */
	boolean onGameMessage(String message)
	{
		if (message == null)
		{
			return false;
		}

		// Prefer the start message: it states the level we are on outright.
		Matcher start = LEVEL_START.matcher(message);
		if (start.matches())
		{
			return setLevel(parse(start.group(1), start.group(2)));
		}

		// Fall back to inferring from a completion, for the tick before the next start arrives.
		Matcher complete = LEVEL_COMPLETE.matcher(message);
		if (complete.find())
		{
			int completed = parse(complete.group(1), complete.group(2));
			return completed > 0 && setLevel(completed + 1);
		}

		return false;
	}

	private static int parse(String base, String deep)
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

	private boolean setLevel(int level)
	{
		if (level < 1 || level == currentLevel)
		{
			return false;
		}

		currentLevel = level;
		return true;
	}

	void reset()
	{
		currentLevel = 1;
	}

	int getCurrentLevel()
	{
		return currentLevel;
	}
}