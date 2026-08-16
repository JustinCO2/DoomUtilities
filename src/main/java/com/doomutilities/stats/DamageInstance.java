package com.doomutilities.stats;

import lombok.Getter;

/**
 * A single hitsplat taken, recorded on its own.
 *
 * Deliberately one record per hitsplat rather than a running total: two projectiles landing in
 * sequence are two separate events, and collapsing them into a sum destroys exactly the
 * information needed to tell "one catastrophic hit" from "four small ones".
 */
@Getter
public class DamageInstance
{
	private final int tick;
	private final int delveLevel;
	private final DelvePhase phase;

	/**
	 * Ticks into the phase this hit landed.
	 *
	 * The absolute tick is a session counter and says nothing about where in the fight a hit
	 * happened. This is what lets hits be placed on a delve timeline and compared across delves --
	 * "always about twelve ticks into burrow" is a fact only this field can express.
	 */
	private final int phaseTick;

	private final DamageSource source;
	private final int amount;

	/** Raw hitsplat type, kept so an unattributed hit can still be investigated later. */
	private final int hitsplatType;

	/**
	 * Id of the projectile this hit was attributed to, or -1 when it was not a projectile.
	 *
	 * Recorded because "a projectile landed" is not a mechanic -- the boss has several, and the
	 * beam is one of them. Without the id every one of them collapses into a single bucket, so a
	 * 99 and a 20 look like the same source varying in roll. With it, identifying the beam stops
	 * being guesswork and becomes a query over data already on disk.
	 */
	private final int projectileId;

	DamageInstance(int tick, int delveLevel, DelvePhase phase, int phaseTick, DamageSource source,
		int amount, int hitsplatType, int projectileId)
	{
		this.tick = tick;
		this.delveLevel = delveLevel;
		this.phase = phase;
		this.phaseTick = phaseTick;
		this.source = source;
		this.amount = amount;
		this.hitsplatType = hitsplatType;
		this.projectileId = projectileId;
	}

	public DamageCategory getCategory()
	{
		return source.getCategory();
	}
}
