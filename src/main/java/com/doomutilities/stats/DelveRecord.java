package com.doomutilities.stats;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/** Everything recorded about a single delve. */
@Getter
public class DelveRecord
{
	/** Effective delve level: 9 for "8+ (9)", 10 for "8+ (10)", and so on. */
	private final int level;

	private final int startTick;

	private final List<PhaseSegment> segments = new ArrayList<>();

	/** Every hitsplat taken, individually. Aggregates are derived from this, never stored. */
	private final List<DamageInstance> damageInstances = new ArrayList<>();

	/** Every attempted 3t bow in this delve, in order. */
	private final List<ThreeTickAttempt> threeTickAttempts = new ArrayList<>();

	/** Every food or potion consumed during this delve. The damage-to-pace bridge. */
	private final List<RecoveryEvent> recoveryEvents = new ArrayList<>();

	/**
	 * Which run this delve belongs to.
	 *
	 * A single session file routinely holds several runs -- the recorded 2026-08-11 session has
	 * two, both starting at delve 9 -- so delve level alone does not identify a delve. Without this
	 * there is no correct way to attach a damage instance to the delve it happened in.
	 */
	@Setter
	private String runId = "";

	/** Position of this delve within its run, starting at 1. Ordering that survives a level reset. */
	@Setter
	private int delveIndex;

	/** Ticks since the run began, so a moment can be found again in a recording. */
	@Setter
	private int sessionElapsed;

	/**
	 * Ticks since login when this delve's completion message arrived, or -1 if unknown.
	 *
	 * Deliberately anchored to login rather than to the run, because the six-hour forced logout
	 * counts from login. Measuring remaining time from when deep delves began would silently gift
	 * back every minute spent banking, travelling and clearing delves 1-8.
	 */
	@Setter
	private int loginCompletionTick = -1;

	/**
	 * This delve's cost as the pace projection measures it: completion message to completion
	 * message, with delve 8's completion as the anchor for the first deep delve.
	 *
	 * Kept separate from {@link #getFightTicks()} and from total ticks on purpose. Those are
	 * measured boss-spawn to boss-spawn and are the right basis for asking where a delve's time
	 * went. This one exists to reproduce the established pacer's arithmetic exactly, so that the
	 * projection here and the projection in the infobox cannot drift apart. Mixing the two
	 * definitions is what made them disagree in the first place.
	 */
	@Setter
	private int pacerTicks = -1;

	/**
	 * Ticks since login at the moment wave 9 began -- everything spent getting there.
	 *
	 * Banking, travel and waves 1-8. Recorded rather than assumed so the cost of reaching deep
	 * waves is measured for this account and this setup instead of estimated at a flat minute a
	 * wave. -1 when the run began before the plugin saw a login, in which case an estimate is the
	 * only option left.
	 */
	@Setter
	private int rampUpLoginTick = -1;

	@Setter
	private int endTick = -1;

	@Setter
	private DelveOutcome outcome = DelveOutcome.IN_PROGRESS;

	/** The duration the game itself reported, kept as an independent check on our tick counting. */
	@Setter
	private String reportedDuration = "";

	/** Deep delves start at 9, and only these are meaningful for pace and projections. */
	public static final int FIRST_DEEP_DELVE = 9;

	public DelveRecord(int level, int startTick)
	{
		this.level = level;
		this.startTick = startTick;
	}

	public boolean isDeep()
	{
		return level >= FIRST_DEEP_DELVE;
	}

	/**
	 * Our measured fight length minus the duration the game reported, in ticks.
	 *
	 * A consistent non-zero value means our start boundary is systematically offset from the
	 * game's own timer -- worth surfacing rather than hiding, since it biases every comparison
	 * against an in-game personal best.
	 */
	public int getReportedDeltaTicks()
	{
		int reported = reportedDurationTicks();
		return reported < 0 ? 0 : getFightTicks() - reported;
	}

	private int reportedDurationTicks()
	{
		if (reportedDuration == null || reportedDuration.isEmpty())
		{
			return -1;
		}

		try
		{
			String[] parts = reportedDuration.split(":");
			double seconds = Integer.parseInt(parts[0]) * 60 + Double.parseDouble(parts[1]);
			return (int) Math.round(seconds / 0.6);
		}
		catch (RuntimeException e)
		{
			return -1;
		}
	}

	// ------------------------------------------------------------------ segments

	PhaseSegment openSegment(DelvePhase phase, int tick)
	{
		closeOpenSegment(tick);
		PhaseSegment segment = new PhaseSegment(phase, tick);
		segments.add(segment);
		return segment;
	}

	void closeOpenSegment(int tick)
	{
		PhaseSegment open = currentSegment();
		if (open != null)
		{
			open.setEndTick(tick);
		}
	}

	public PhaseSegment currentSegment()
	{
		for (int i = segments.size() - 1; i >= 0; i--)
		{
			if (segments.get(i).isOpen())
			{
				return segments.get(i);
			}
		}
		return null;
	}

	/**
	 * Total ticks spent in a phase across every occurrence. A phase that never happened returns
	 * 0 -- which is a real result, not a gap: the boss often dies while still burrowed, so
	 * POST_BURROW legitimately has zero occurrences.
	 */
	public int ticksIn(DelvePhase phase)
	{
		int total = 0;
		for (PhaseSegment segment : segments)
		{
			if (segment.getPhase() == phase)
			{
				total += segment.getTicks();
			}
		}
		return total;
	}

	public int occurrencesOf(DelvePhase phase)
	{
		int count = 0;
		for (PhaseSegment segment : segments)
		{
			if (segment.getPhase() == phase)
			{
				count++;
			}
		}
		return count;
	}

	/** Ticks from the delve start to the boss dying, excluding the downtime that follows. */
	public int getFightTicks()
	{
		int total = 0;
		for (PhaseSegment segment : segments)
		{
			if (segment.getPhase() != DelvePhase.DOWNTIME)
			{
				total += segment.getTicks();
			}
		}
		return total;
	}

	// -------------------------------------------------------------------- damage

	void addDamage(int tick, DamageSource source, int amount, int hitsplatType, int projectileId)
	{
		PhaseSegment segment = currentSegment();
		DelvePhase phase = segment == null ? DelvePhase.DOWNTIME : segment.getPhase();
		damageInstances.add(new DamageInstance(
			tick, level, phase, phaseTickAt(tick), source, amount, hitsplatType, projectileId));
	}

	void addRecovery(int tick, boolean sameTickAttack)
	{
		PhaseSegment segment = currentSegment();
		DelvePhase phase = segment == null ? DelvePhase.DOWNTIME : segment.getPhase();
		recoveryEvents.add(
			new RecoveryEvent(tick, level, phase, phaseTickAt(tick), sameTickAttack));
	}

	/** Ticks into the currently open phase, or 0 when nothing is open. */
	private int phaseTickAt(int tick)
	{
		PhaseSegment segment = currentSegment();
		return segment == null ? 0 : Math.max(0, tick - segment.getStartTick());
	}

	/**
	 * Ticks plausibly spent eating and drinking this delve.
	 *
	 * This is the whole reason damage matters to the projection -- damage reaches pace through
	 * recovery time and through death, and nothing else.
	 */
	public int getRecoveryTicks()
	{
		int total = 0;
		for (RecoveryEvent event : recoveryEvents)
		{
			total += event.getTicksCost();
		}
		return total;
	}

	public int damageFromCategory(DamageCategory category)
	{
		int total = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getCategory() == category)
			{
				total += instance.getAmount();
			}
		}
		return total;
	}

	public int hitsFromCategory(DamageCategory category)
	{
		int count = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getCategory() == category)
			{
				count++;
			}
		}
		return count;
	}

	public int damageFrom(DamageSource source)
	{
		int total = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getSource() == source)
			{
				total += instance.getAmount();
			}
		}
		return total;
	}

	/** How many separate hits came from this source -- the "how often" half of the picture. */
	public int hitsFrom(DamageSource source)
	{
		int count = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getSource() == source)
			{
				count++;
			}
		}
		return count;
	}

	public int maxHitFrom(DamageSource source)
	{
		int max = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getSource() == source)
			{
				max = Math.max(max, instance.getAmount());
			}
		}
		return max;
	}

	/** Damage the fight inflicted. Excludes self-inflicted divine potion damage. */
	public int getDamageTaken()
	{
		int total = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getSource().countsAgainstPlayer())
			{
				total += instance.getAmount();
			}
		}
		return total;
	}

	// ------------------------------------------------------------------ 3t bows

	void addThreeTickAttempt(int tick, int gapTicks, ThreeTickWeapon bow)
	{
		threeTickAttempts.add(new ThreeTickAttempt(tick, level, gapTicks, bow));
	}

	public int getThreeTickSuccesses()
	{
		int count = 0;
		for (ThreeTickAttempt attempt : threeTickAttempts)
		{
			if (attempt.isSuccess())
			{
				count++;
			}
		}
		return count;
	}

	public int getThreeTickMistimed()
	{
		int count = 0;
		for (ThreeTickAttempt attempt : threeTickAttempts)
		{
			if (attempt.isMistimed())
			{
				count++;
			}
		}
		return count;
	}

	public int getTicksSaved()
	{
		int total = 0;
		for (ThreeTickAttempt attempt : threeTickAttempts)
		{
			total += attempt.getTicksSaved();
		}
		return total;
	}

	public int getHitsTaken()
	{
		int count = 0;
		for (DamageInstance instance : damageInstances)
		{
			if (instance.getSource().countsAgainstPlayer())
			{
				count++;
			}
		}
		return count;
	}
}
