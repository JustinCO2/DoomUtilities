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

	@Setter
	private int endTick = -1;

	@Setter
	private DelveOutcome outcome = DelveOutcome.IN_PROGRESS;

	/** The duration the game itself reported, kept as an independent check on our tick counting. */
	@Setter
	private String reportedDuration = "";

	@Setter
	private int larvaLeaks;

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

	void addDamage(int tick, DamageSource source, int amount, int hitsplatType)
	{
		PhaseSegment segment = currentSegment();
		DelvePhase phase = segment == null ? DelvePhase.DOWNTIME : segment.getPhase();
		damageInstances.add(
			new DamageInstance(tick, level, phase, source, amount, hitsplatType));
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
