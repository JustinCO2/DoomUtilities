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
	PROJECTILE("projectile"),

	/** Damage while the boss is burrowed and no projectile landed -- the car slam. */
	TRAMPLE("trample"),

	/** Hitsplat type VENOM. */
	VENOM("venom"),

	/** Hitsplat type POISON. Never observed at the Doom, kept for completeness. */
	POISON("poison"),

	/** Falling rock debris. Signal not yet identified -- see PLAN.md Q1. */
	ROCKS("rocks"),

	/** Special beam cannon. Signal not yet identified -- see PLAN.md Q2. */
	BEAM("beam"),

	/** A larva reached the Doom. Signal not yet identified -- see PLAN.md Q3. */
	LARVA("larva"),

	/** Damage taken that we could not classify. Never hidden; always reported. */
	UNATTRIBUTED("unattributed"),

	/**
	 * Divine potion self-damage. Excluded from the run total -- it is a cost the player chose,
	 * not damage the fight inflicted.
	 */
	SELF_DIVINE("self_divine");

	private final String column;

	DamageSource(String column)
	{
		this.column = column;
	}

	public String getColumn()
	{
		return column;
	}

	/** Whether this counts against the player's damage-taken total. */
	public boolean countsAgainstPlayer()
	{
		return this != SELF_DIVINE;
	}
}
