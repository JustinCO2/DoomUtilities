package com.doomutilities.stats;

/**
 * The timed segments of one delve.
 *
 * Segments are appended as transitions are observed rather than assumed in a fixed order --
 * the rotation can loop, volatile earth can precede the shield, and the boss frequently dies
 * while still burrowed, which means POST_BURROW often has zero occurrences.
 */
public enum DelvePhase
{
	/** From the delve-start message until the first form change. */
	START("start"),

	/** Boss is in its shielded form (14708). */
	SHIELD("shield"),

	/** Boss is burrowed -- the "car" phase (14709). It can die here. */
	BURROW("burrow"),

	/** Boss returned to standard form (14707) after burrowing, until death. */
	POST_BURROW("post_burrow"),

	/** Boss death until the next delve-start message: orb clear, descent, and dialogue time. */
	DOWNTIME("downtime");

	private final String column;

	DelvePhase(String column)
	{
		this.column = column;
	}

	public String getColumn()
	{
		return column;
	}

	/**
	 * Parse a stored column name back to a phase.
	 *
	 * Falls back to DOWNTIME rather than throwing: an unreadable phase in one old row should cost
	 * that row's precision, not the whole history the panel is trying to load.
	 */
	public static DelvePhase fromColumn(String column)
	{
		for (DelvePhase phase : values())
		{
			if (phase.column.equals(column))
			{
				return phase;
			}
		}
		return DOWNTIME;
	}
}
