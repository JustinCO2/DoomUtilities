package com.doomutilities.stats;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;

/**
 * The on-disk shape of one delve, and the shape the panel reads.
 *
 * Deliberately holds instances -- segments, hits, consumes -- and derives every aggregate from
 * them, rather than storing pre-computed totals beside the instances that produce them. Two
 * reasons. Aggregates stored alongside their source have to be kept in sync and silently rot when
 * they aren't; and identifying one new damage source would otherwise mean three new columns and a
 * break for every existing reader.
 *
 * A separate type from {@link DelveRecord} on purpose: the record is assembled live by the tracker
 * from events, this is a flat snapshot with no notion of an open segment or a delve in progress.
 */
@Getter
public class StoredDelve
{
	/** Schema version, so a future reader can tell what it is looking at. */
	int version = 1;

	String runId = "";
	int delveIndex;
	int level;
	String outcome = "";

	/** Session tick the delve began on. */
	int startTick;

	/** Ticks since this run began. What locates a delve in a recording. */
	int sessionElapsed;

	int totalTicks;
	int fightTicks;
	String reportedDuration = "";

	/** Ticks since login at this delve's completion message. -1 when login was not observed. */
	int loginCompletionTick = -1;

	/** Completion-to-completion cost, the basis of the pace projection. -1 when unknown. */
	int pacerTicks = -1;

	/** Ticks since login when wave 9 began: banking, travel and waves 1-8. -1 when unmeasured. */
	int rampUpLoginTick = -1;

	List<Segment> segments = new ArrayList<>();
	List<Damage> damage = new ArrayList<>();
	List<Recovery> recovery = new ArrayList<>();
	List<ThreeTick> threeTick = new ArrayList<>();

	@Getter
	public static class Segment
	{
		String phase = "";
		int start;
		int end;

		public DelvePhase phase()
		{
			return DelvePhase.fromColumn(phase);
		}

		public int ticks()
		{
			return Math.max(0, end - start);
		}
	}

	@Getter
	public static class Damage
	{
		int tick;
		String phase = "";
		int phaseTick;
		String source = "";
		String category = "";
		int amount;
		int hitsplat;

		/** Which projectile landed, or -1. What makes the beam separable from an ordinary shot. */
		int projectileId = -1;

		public DelvePhase phase()
		{
			return DelvePhase.fromColumn(phase);
		}

		public DamageSource source()
		{
			return DamageSource.fromColumn(source);
		}

		public DamageCategory category()
		{
			return source().getCategory();
		}

		public boolean countsAgainstPlayer()
		{
			return source().countsAgainstPlayer();
		}
	}

	@Getter
	public static class Recovery
	{
		int tick;
		String phase = "";
		int phaseTick;
		boolean sameTickAttack;

		public int ticksCost()
		{
			return sameTickAttack ? 0 : 1;
		}
	}

	@Getter
	public static class ThreeTick
	{
		int tick;
		int gapTicks;
		String weapon = "";
		int ticksSaved;
		boolean success;
	}

	// ------------------------------------------------------------------ factory

	public static StoredDelve from(DelveRecord record)
	{
		StoredDelve out = new StoredDelve();
		out.runId = record.getRunId();
		out.delveIndex = record.getDelveIndex();
		out.level = record.getLevel();
		out.outcome = record.getOutcome().name();
		out.startTick = record.getStartTick();
		out.sessionElapsed = record.getSessionElapsed();
		out.fightTicks = record.getFightTicks();
		out.totalTicks = record.getEndTick() >= 0
			? record.getEndTick() - record.getStartTick()
			: record.getFightTicks();
		out.reportedDuration = record.getReportedDuration();
		out.loginCompletionTick = record.getLoginCompletionTick();
		out.pacerTicks = record.getPacerTicks();
		out.rampUpLoginTick = record.getRampUpLoginTick();

		for (PhaseSegment segment : record.getSegments())
		{
			Segment stored = new Segment();
			stored.phase = segment.getPhase().getColumn();
			stored.start = segment.getStartTick();
			// An open segment has no end; clamp to its start so ticks() reads 0 rather than
			// a negative length computed against a sentinel.
			stored.end = segment.isOpen() ? segment.getStartTick() : segment.getEndTick();
			out.segments.add(stored);
		}

		for (DamageInstance instance : record.getDamageInstances())
		{
			Damage stored = new Damage();
			stored.tick = instance.getTick();
			stored.phase = instance.getPhase().getColumn();
			stored.phaseTick = instance.getPhaseTick();
			stored.source = instance.getSource().getColumn();
			stored.category = instance.getCategory().getColumn();
			stored.amount = instance.getAmount();
			stored.hitsplat = instance.getHitsplatType();
			stored.projectileId = instance.getProjectileId();
			out.damage.add(stored);
		}

		for (RecoveryEvent event : record.getRecoveryEvents())
		{
			Recovery stored = new Recovery();
			stored.tick = event.getTick();
			stored.phase = event.getPhase().getColumn();
			stored.phaseTick = event.getPhaseTick();
			stored.sameTickAttack = event.isSameTickAttack();
			out.recovery.add(stored);
		}

		for (ThreeTickAttempt attempt : record.getThreeTickAttempts())
		{
			ThreeTick stored = new ThreeTick();
			stored.tick = attempt.getTick();
			stored.gapTicks = attempt.getGapTicks();
			stored.weapon = attempt.getWeapon().getLabel();
			stored.ticksSaved = attempt.getTicksSaved();
			stored.success = attempt.isSuccess();
			out.threeTick.add(stored);
		}

		return out;
	}

	// ------------------------------------------------------------- derived views

	public boolean isKill()
	{
		return DelveOutcome.KILLED.name().equals(outcome);
	}

	public int ticksIn(DelvePhase phase)
	{
		int total = 0;
		for (Segment segment : segments)
		{
			if (segment.phase() == phase)
			{
				total += segment.ticks();
			}
		}
		return total;
	}

	public int occurrencesOf(DelvePhase phase)
	{
		int count = 0;
		for (Segment segment : segments)
		{
			if (segment.phase() == phase)
			{
				count++;
			}
		}
		return count;
	}

	/** Damage the fight inflicted. Excludes anything self-inflicted. */
	public int damageTaken()
	{
		int total = 0;
		for (Damage hit : damage)
		{
			if (hit.countsAgainstPlayer())
			{
				total += hit.amount;
			}
		}
		return total;
	}

	public int hitsTaken()
	{
		int count = 0;
		for (Damage hit : damage)
		{
			if (hit.countsAgainstPlayer())
			{
				count++;
			}
		}
		return count;
	}

	public int damageFrom(DamageSource source)
	{
		int total = 0;
		for (Damage hit : damage)
		{
			if (hit.source() == source)
			{
				total += hit.amount;
			}
		}
		return total;
	}

	public int hitsFrom(DamageSource source)
	{
		int count = 0;
		for (Damage hit : damage)
		{
			if (hit.source() == source)
			{
				count++;
			}
		}
		return count;
	}

	public int damageFrom(DamageCategory category)
	{
		int total = 0;
		for (Damage hit : damage)
		{
			if (hit.category() == category)
			{
				total += hit.amount;
			}
		}
		return total;
	}

	public int hitsFrom(DamageCategory category)
	{
		int count = 0;
		for (Damage hit : damage)
		{
			if (hit.category() == category)
			{
				count++;
			}
		}
		return count;
	}

	/** Ticks plausibly spent eating and drinking. The bridge from damage to pace. */
	public int recoveryTicks()
	{
		int total = 0;
		for (Recovery event : recovery)
		{
			total += event.ticksCost();
		}
		return total;
	}

	public int ticksSaved()
	{
		int total = 0;
		for (ThreeTick attempt : threeTick)
		{
			total += attempt.ticksSaved;
		}
		return total;
	}

	public int threeTickSuccesses()
	{
		int count = 0;
		for (ThreeTick attempt : threeTick)
		{
			if (attempt.success)
			{
				count++;
			}
		}
		return count;
	}
}
