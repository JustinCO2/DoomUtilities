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
	private final DamageSource source;
	private final int amount;

	/** Raw hitsplat type, kept so an unattributed hit can still be investigated later. */
	private final int hitsplatType;

	DamageInstance(int tick, int delveLevel, DelvePhase phase, DamageSource source,
		int amount, int hitsplatType)
	{
		this.tick = tick;
		this.delveLevel = delveLevel;
		this.phase = phase;
		this.source = source;
		this.amount = amount;
		this.hitsplatType = hitsplatType;
	}
}
