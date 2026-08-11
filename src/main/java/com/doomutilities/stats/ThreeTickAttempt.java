package com.doomutilities.stats;

import lombok.Getter;

/**
 * One attempted 3t bow, measured from the gap between consecutive bow attacks.
 *
 * The trick swaps to a blowpipe mid-cooldown so the bow's 5 tick timer is replaced by the
 * blowpipe's 2, letting the next bow shot land on tick 3 instead of 5.
 */
@Getter
public class ThreeTickAttempt
{
	/** Tick of the bow shot that completed the attempt. */
	private final int tick;

	private final int delveLevel;

	/** Ticks between the two bow attacks. 3 is the goal. */
	private final int gapTicks;

	/** Which bow fired, read from the equipment slot at the time of the shot. */
	private final ThreeTickWeapon weapon;

	ThreeTickAttempt(int tick, int delveLevel, int gapTicks, ThreeTickWeapon weapon)
	{
		this.tick = tick;
		this.delveLevel = delveLevel;
		this.gapTicks = gapTicks;
		this.weapon = weapon;
	}

	public boolean isSuccess()
	{
		return gapTicks == ThreeTickConstants.TARGET_GAP;
	}

	/** Faster than an unassisted shot, but short of a clean 3t. */
	public boolean isMistimed()
	{
		return gapTicks > ThreeTickConstants.TARGET_GAP && gapTicks < weapon.getBaseSpeed();
	}

	/** Ticks gained against an unassisted shot with this specific bow. Never negative. */
	public int getTicksSaved()
	{
		return Math.max(0, weapon.getBaseSpeed() - gapTicks);
	}
}
