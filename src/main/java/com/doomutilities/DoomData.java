package com.doomutilities;

import java.util.Collections;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/**
 * Everything the plugin knows about the Doom of Mokhaiotl, in one place.
 *
 * These were config fields once. They are constants now because they describe the boss, not a
 * preference -- there is no sensible reason for a user to edit them, and getting them wrong
 * silently breaks the damage model.
 */
public final class DoomData
{
	/** The delve region. Leaving it ends a run. */
	public static final int DELVE_REGION_ID = 14180;

	/** Standard form. */
	public static final int NPC_STANDARD = 14707;

	/** Shielded form -- damage here hits a separate shield pool, not the boss's health. */
	public static final int NPC_SHIELDED = 14708;

	/** Burrowed form ("car phase"), delve 5+. Still damageable normally. */
	public static final int NPC_BURROWED = 14709;

	/** Every form the boss can take. Tracking is keyed by NPC index so transforms are seamless. */
	public static final Set<Integer> NPC_IDS =
		Collections.unmodifiableSet(new java.util.HashSet<>(
			java.util.Arrays.asList(NPC_STANDARD, NPC_SHIELDED, NPC_BURROWED)));

	/**
	 * Forms whose damage must not be subtracted from the boss's health.
	 *
	 * The shield is a separate 500 HP pool that only demonbane weapons can touch. The XP earned
	 * against it is real XP, so an unguarded estimator would happily subtract up to 500 phantom
	 * damage from the boss's actual health.
	 */
	public static final Set<Integer> DAMAGE_IMMUNE_FORMS =
		Collections.singleton(NPC_SHIELDED);

	/**
	 * The Doom grants +62.5% bonus combat XP.
	 *
	 * Combat XP is {@code damage * 4 * modifier}, so inverting an XP drop without dividing this
	 * back out overstates every hit by 62.5% and makes the prediction fire early.
	 */
	public static final double XP_BONUS_MULTIPLIER = 1.625;

	/**
	 * Max HP per delve level. The boss gets tougher until delve 8, then deep delves run at a
	 * reduced pool. The last entry covers every level above it.
	 */
	private static final NavigableMap<Integer, Integer> HP_BY_DELVE = new TreeMap<>();

	static
	{
		HP_BY_DELVE.put(1, 525);
		HP_BY_DELVE.put(2, 550);
		HP_BY_DELVE.put(3, 575);
		HP_BY_DELVE.put(4, 600);
		HP_BY_DELVE.put(5, 625);
		HP_BY_DELVE.put(6, 650);
		HP_BY_DELVE.put(7, 650);
		HP_BY_DELVE.put(8, 675);
		HP_BY_DELVE.put(9, 625); // deep delves, 9 and above
	}

	public static int maxHpForDelve(int level)
	{
		java.util.Map.Entry<Integer, Integer> entry = HP_BY_DELVE.floorEntry(level);
		if (entry == null)
		{
			entry = HP_BY_DELVE.firstEntry();
		}
		return entry.getValue();
	}

	public static boolean isDoom(int npcId)
	{
		return NPC_IDS.contains(npcId);
	}

	private DoomData()
	{
	}
}
