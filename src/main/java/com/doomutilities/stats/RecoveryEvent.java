package com.doomutilities.stats;

import lombok.Getter;

/**
 * One consume -- food or potion -- taken during a delve.
 *
 * Recorded as a raw observation rather than as a tick cost, on purpose. Whether a consume actually
 * costs time depends on whether it was tick-eaten alongside an attack, and that is exactly the
 * question still open. Capturing {@link #sameTickAttack} means the data supports either answer:
 * the cost model can be applied at read time and changed later without re-recording a session.
 *
 * This is the only bridge between damage taken and the pace projection. Damage reaches the
 * projection through ticks spent recovering and through death, and nothing else -- so without
 * these events the damage half of the panel cannot connect to the time half at all.
 */
@Getter
public class RecoveryEvent
{
	private final int tick;

	private final int delveLevel;

	private final DelvePhase phase;

	/** Ticks into the phase this landed, so it can be placed on a delve timeline. */
	private final int phaseTick;

	/** An attack animation was seen on the same tick, so this consume was probably free. */
	private final boolean sameTickAttack;

	RecoveryEvent(int tick, int delveLevel, DelvePhase phase, int phaseTick, boolean sameTickAttack)
	{
		this.tick = tick;
		this.delveLevel = delveLevel;
		this.phase = phase;
		this.phaseTick = phaseTick;
		this.sameTickAttack = sameTickAttack;
	}

	/**
	 * Ticks this consume plausibly cost, under the current model.
	 *
	 * One tick unless it went out alongside an attack. Kept as a derived method rather than a
	 * stored field precisely because the model is provisional.
	 */
	public int getTicksCost()
	{
		return sameTickAttack ? 0 : 1;
	}
}
