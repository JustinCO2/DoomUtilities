package com.doomutilities.stats;

/**
 * Where a point of damage taken came from.
 *
 * Only sources with a signal confirmed from recorded play are listed as attributable. Anything
 * we cannot positively identify lands in {@link #UNATTRIBUTED} rather than being guessed at or
 * silently dropped, so the totals always reconcile:
 * {@code sum(attributed) + unattributed == total taken}.
 */
public enum DamageSource
{
	/** A Doom projectile landed on the player this tick. */
	PROJECTILE("projectile", DamageCategory.BOSS_ATTACK),

	/** Damage while the boss is burrowed and no projectile landed -- the car slam. */
	TRAMPLE("trample", DamageCategory.BOSS_ATTACK),

	/**
	 * Hitsplat type VENOM.
	 *
	 * Environmental, not an attack: it comes from acid on the floor, which venoms the player when
	 * run over. The hitsplat alone cannot tell you that, which is why the category is declared.
	 */
	VENOM("venom", DamageCategory.ENVIRONMENTAL),

	/** Hitsplat type POISON. Never observed at the Doom, kept for completeness. */
	POISON("poison", DamageCategory.ENVIRONMENTAL),

	/** Falling rock debris. Signal not yet identified -- see PLAN.md Q1. */
	ROCKS("rocks", DamageCategory.ENVIRONMENTAL),

	/** Special beam cannon. Signal not yet identified -- see PLAN.md Q2. */
	BEAM("beam", DamageCategory.BOSS_ATTACK),

	/**
	 * A larva reached the Doom's centre, healing it and damaging the player.
	 *
	 * Signal is player spot-anim 3426 landing the same tick as the hitsplat -- confirmed from six
	 * auto-captured hits with zero exceptions either direction: every occurrence of 3426 on the
	 * player coincided with an otherwise-unattributed hit, and every one of those hits carried it.
	 */
	LARVA("larva", DamageCategory.BOSS_ATTACK),

	/** Damage taken that we could not classify. Never hidden; always reported. */
	UNATTRIBUTED("unattributed", DamageCategory.UNKNOWN),

	/**
	 * Divine potion self-damage. Excluded from the run total -- it is a cost the player chose,
	 * not damage the fight inflicted.
	 */
	SELF_DIVINE("self_divine", DamageCategory.SELF_INFLICTED);

	private final String column;

	private final DamageCategory category;

	DamageSource(String column, DamageCategory category)
	{
		this.column = column;
		this.category = category;
	}

	public String getColumn()
	{
		return column;
	}

	public DamageCategory getCategory()
	{
		return category;
	}

	/**
	 * Parse a stored column name back to a source.
	 *
	 * An unrecognised name becomes UNATTRIBUTED, which is the honest answer -- it is damage we
	 * cannot classify, which is exactly what that value means. It also keeps the reconciliation
	 * invariant intact rather than dropping the hit.
	 */
	public static DamageSource fromColumn(String column)
	{
		for (DamageSource source : values())
		{
			if (source.column.equals(column))
			{
				return source;
			}
		}
		return UNATTRIBUTED;
	}

	/** Whether this counts against the player's damage-taken total. */
	public boolean countsAgainstPlayer()
	{
		return category != DamageCategory.SELF_INFLICTED;
	}
}
