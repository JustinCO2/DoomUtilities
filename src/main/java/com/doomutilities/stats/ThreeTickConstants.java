package com.doomutilities.stats;

/** Tuning for 3t bow detection. */
public final class ThreeTickConstants
{
	/**
	 * Standard bow attack animation.
	 *
	 * NOTE: this is shared by bows generally. If you run two bows in the same setup, shots from
	 * both are counted here, and distinguishing them would need the projectile id or the equipped
	 * weapon rather than the animation.
	 */
	public static final int BOW_ANIM = 426;

	/** Blowpipe attack animation. */
	public static final int BLOWPIPE_ANIM = 5061;

	/** Unassisted bow speed, and therefore the baseline that ticks-saved is measured against. */
	public static final int BASE_BOW_SPEED = 5;

	/** A perfectly executed 3t. */
	public static final int TARGET_GAP = 3;

	/**
	 * How soon a bow shot must follow the blowpipe for the pair to count as an attempt.
	 *
	 * Without this, any blowpipe use gets counted -- volatile earth is often blowpiped or specced
	 * for healing or other reasons entirely, and the next bow shot may be many ticks later. Those
	 * are not failed 3t attempts, they are not attempts at all, and counting them would drag the
	 * success rate down with noise.
	 */
	public static final int MAX_FOLLOWUP_TICKS = 5;

	/** Potion drink. Excluded so drinking mid-fight is never mistaken for a melee opener. */
	public static final int DRINK_ANIM = 829;

	private ThreeTickConstants()
	{
	}
}
