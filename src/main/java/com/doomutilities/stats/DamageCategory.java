package com.doomutilities.stats;

/**
 * What kind of cost a damage source represents.
 *
 * Deliberately declared data rather than inferred from the hit itself. Which mechanic is an attack
 * the boss aimed and which is a hazard you walked into is knowledge about the encounter, and
 * guessing it silently mis-groups every aggregate built on top. Venom is the worked example: it
 * arrives as a hitsplat like any other, but it comes from acid on the floor applying venom when
 * run over, which makes it a positional cost rather than an incoming attack. Nothing about the
 * hitsplat says so.
 *
 * Reclassifying a source is therefore a one-line edit to {@link DamageSource}, not a change to
 * anything that aggregates.
 */
public enum DamageCategory
{
	/** The boss aimed this at you. */
	BOSS_ATTACK("boss"),

	/** A hazard on the floor or in the room. Avoided by position, not by prayer or timing. */
	ENVIRONMENTAL("environment"),

	/** A cost you chose to pay. Never counted against the player. */
	SELF_INFLICTED("self"),

	/** Not yet identified. Grouped on its own so it can never quietly join a real category. */
	UNKNOWN("unknown");

	private final String column;

	DamageCategory(String column)
	{
		this.column = column;
	}

	public String getColumn()
	{
		return column;
	}
}
