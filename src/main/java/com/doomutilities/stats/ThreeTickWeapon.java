package com.doomutilities.stats;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import net.runelite.api.gameval.ItemID;

/**
 * A weapon that can open a 3t chain, and what an unassisted attack with it would have cost.
 *
 * The opener sets the baseline, so ticks-saved is measured against the weapon that actually
 * started the chain. A 3t off a 5 tick twisted bow or scythe banks two ticks; off a 4 tick
 * scorching bow only one. Counting them together would overstate the time gained.
 */
public enum ThreeTickWeapon
{
	TWISTED("tbow", 5, true, ItemID.TWISTED_BOW, ItemID.DEADMAN_BLIGHTED_TWISTED_BOW),

	SCORCHING("scorching", 4, true, ItemID.SCORCHING_BOW),

	SCYTHE("scythe", 5, false,
		ItemID.SCYTHE_OF_VITUR, ItemID.SCYTHE_OF_VITUR_OR, ItemID.SCYTHE_OF_VITUR_BL,
		ItemID.SCYTHE_OF_VITUR_UNCHARGED, ItemID.SCYTHE_OF_VITUR_UNCHARGED_OR,
		ItemID.SCYTHE_OF_VITUR_UNCHARGED_BL, ItemID.DEADMAN_BLIGHTED_SCYTHE_OF_VITUR),

	NOXIOUS_HALBERD("nox halberd", 5, false, ItemID.NOXIOUS_HALBERD),

	/** Anything else. Assumed 5 ticks so an unknown weapon cannot silently inflate the total. */
	OTHER("other", 5, false);

	private final String label;
	private final int baseSpeed;
	private final boolean bow;
	private final Set<Integer> itemIds;

	ThreeTickWeapon(String label, int baseSpeed, boolean bow, Integer... itemIds)
	{
		this.label = label;
		this.baseSpeed = baseSpeed;
		this.bow = bow;
		this.itemIds = new HashSet<>(Arrays.asList(itemIds));
	}

	public String getLabel()
	{
		return label;
	}

	public int getBaseSpeed()
	{
		return baseSpeed;
	}

	/** Bows close a chain; melee weapons can only open one. */
	public boolean isBow()
	{
		return bow;
	}

	/** Melee weapons that are worth treating as a chain opener. */
	public boolean isMeleeOpener()
	{
		return this == SCYTHE || this == NOXIOUS_HALBERD;
	}

	public static ThreeTickWeapon fromItemId(int id)
	{
		for (ThreeTickWeapon weapon : values())
		{
			if (weapon.itemIds.contains(id))
			{
				return weapon;
			}
		}
		return OTHER;
	}
}
