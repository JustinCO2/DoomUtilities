package com.doomutilities.stats;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import lombok.Getter;

/**
 * One run: a descent, from its first deep delve to wherever it ended.
 *
 * The unit the panel compares. Runs, not sessions -- a session commonly holds several, each
 * starting over at delve 9, so anything aggregated per session mixes attempts that have nothing to
 * do with each other.
 */
@Getter
public class StoredRun
{
	/**
	 * Fallback cost of reaching wave 9 when it was never measured: eight waves at a minute each.
	 *
	 * Only ever a stand-in. Every run recorded from now on measures it directly.
	 */
	private static final int ESTIMATED_RAMP_UP_TICKS = 8 * 100;

	private final String runId;

	private final List<StoredDelve> delves = new ArrayList<>();

	public StoredRun(String runId)
	{
		this.runId = runId;
	}

	/** Public so tooling outside this package -- the render preview, tests -- can assemble a run. */
	public void add(StoredDelve delve)
	{
		delves.add(delve);
		delves.sort(Comparator.comparingInt(StoredDelve::getDelveIndex));
	}

	/**
	 * The delves every aggregate is computed over: the completed ones.
	 *
	 * A delve that ended in death is an incomplete entry, not a short one. Its duration was cut off
	 * rather than achieved, so averaging it in describes a wave that never happened -- a death
	 * twenty seconds into wave 19 otherwise reports as a twenty-second wave and drags every mean,
	 * median and rate with it. It stays in {@link #getDelves()} and still renders as a row, because
	 * what killed you is the most useful thing about it; it simply is not a sample.
	 *
	 * Everything below divides by this, never by the full list.
	 */
	public List<StoredDelve> kills()
	{
		List<StoredDelve> out = new ArrayList<>();
		for (StoredDelve delve : delves)
		{
			if (delve.isKill())
			{
				out.add(delve);
			}
		}
		return out;
	}

	/** How many waves actually counted. The denominator for every per-wave figure. */
	public int completedCount()
	{
		int count = 0;
		for (StoredDelve delve : delves)
		{
			if (delve.isKill())
			{
				count++;
			}
		}
		return count;
	}

	/** Waves entered but never finished -- at most the one that ended the run. */
	public int incompleteCount()
	{
		return delves.size() - completedCount();
	}

	/** Deepest level reached. The headline result of a run. */
	public int depth()
	{
		int deepest = 0;
		for (StoredDelve delve : delves)
		{
			deepest = Math.max(deepest, delve.getLevel());
		}
		return deepest;
	}

	/**
	 * Deepest level actually finished, which is not the same as the deepest reached.
	 *
	 * A run that dies on 15 reached 15 but completed 14, and pace arithmetic has to use the second
	 * number. The reference pacer never has to make the distinction because it recomputes on each
	 * completion message, so the level it holds is always a finished one -- reading a stored run
	 * after the fact is the only place the two can differ, and using {@link #depth()} there divides
	 * a sum of fourteen delves by fifteen and reports a pace nobody set.
	 */
	public int lastCompletedLevel()
	{
		int deepest = 0;
		for (StoredDelve delve : delves)
		{
			if (delve.getLoginCompletionTick() >= 0 || delve.isKill())
			{
				deepest = Math.max(deepest, delve.getLevel());
			}
		}
		return deepest;
	}

	// ------------------------------------------------------------------- 3t bows

	public int threeTickAttempts()
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.getThreeTick().size();
		}
		return total;
	}

	public int threeTickSuccesses()
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.threeTickSuccesses();
		}
		return total;
	}

	public int ticksSaved()
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.ticksSaved();
		}
		return total;
	}

	/**
	 * Ticks saved per completed wave.
	 *
	 * Per wave rather than per attempt, because it answers the question that connects to pace:
	 * a 3t is worth two ticks whether or not you attempted one, and what moves the projection is
	 * how much you bank across a whole wave, not how clean any single chain was.
	 */
	public double ticksSavedPerDelve()
	{
		int completed = completedCount();
		return completed == 0 ? 0 : (double) ticksSaved() / completed;
	}

	/**
	 * Time from the run's start to its last completed wave.
	 *
	 * Measured to the last completion rather than to the death, so it matches the clock the
	 * projection uses and pairs correctly with the completed-wave count beside it. The seconds
	 * spent dying were not time that produced a wave.
	 */
	public int elapsedTicks()
	{
		for (int i = delves.size() - 1; i >= 0; i--)
		{
			StoredDelve delve = delves.get(i);
			if (delve.isKill())
			{
				return delve.getSessionElapsed() + delve.getTotalTicks();
			}
		}
		return 0;
	}

	/**
	 * Ticks since login at the most recent completion, or -1 if no delve recorded one.
	 *
	 * The pace projection's clock. Read from the latest delve backwards rather than the last,
	 * because a delve that ended in death never produced a completion message.
	 */
	public int latestLoginCompletionTick()
	{
		for (int i = delves.size() - 1; i >= 0; i--)
		{
			if (delves.get(i).getLoginCompletionTick() >= 0)
			{
				return delves.get(i).getLoginCompletionTick();
			}
		}
		return -1;
	}

	/**
	 * Ticks spent reaching wave 9: banking, travel and waves 1-8.
	 *
	 * Measured when the run recorded it, and estimated at a flat minute a wave otherwise -- which
	 * is all that is available for runs stored before this was tracked, and for any run that began
	 * before the plugin saw a login.
	 */
	public int rampUpTicks()
	{
		for (StoredDelve delve : delves)
		{
			if (delve.getRampUpLoginTick() >= 0)
			{
				return delve.getRampUpLoginTick();
			}
		}
		return ESTIMATED_RAMP_UP_TICKS;
	}

	public boolean rampUpMeasured()
	{
		for (StoredDelve delve : delves)
		{
			if (delve.getRampUpLoginTick() >= 0)
			{
				return true;
			}
		}
		return false;
	}

	public boolean endedInDeath()
	{
		for (StoredDelve delve : delves)
		{
			if (DelveOutcome.PLAYER_DIED.name().equals(delve.getOutcome()))
			{
				return true;
			}
		}
		return false;
	}

	// -------------------------------------------------------------------- damage

	/**
	 * Damage across completed waves only.
	 *
	 * The incomplete wave is left out here for the same reason it is left out of the timings: it is
	 * not a sample, and a total that includes it cannot be divided by the wave count beside it
	 * without describing a rate over waves that were never finished. What killed you is not lost --
	 * that wave still renders as its own row, marked, with every hit listed.
	 */
	public int damageTaken()
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.damageTaken();
		}
		return total;
	}

	public int hitsTaken()
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.hitsTaken();
		}
		return total;
	}

	public int recoveryTicks()
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.recoveryTicks();
		}
		return total;
	}

	public int damageFrom(DamageSource source)
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.damageFrom(source);
		}
		return total;
	}

	public int hitsFrom(DamageSource source)
	{
		int total = 0;
		for (StoredDelve delve : kills())
		{
			total += delve.hitsFrom(source);
		}
		return total;
	}

	/** Damage per completed wave. Numerator and denominator agree by construction. */
	public double damagePerDelve()
	{
		int completed = completedCount();
		return completed == 0 ? 0 : (double) damageTaken() / completed;
	}

	// ---------------------------------------------------------------------- pace

	/**
	 * Median total ticks across completed delves.
	 *
	 * Median rather than mean throughout: a single AFK downtime of 153 ticks was enough to drag
	 * the recorded session's mean well past anything actually representative, and pace numbers are
	 * read as "what a delve costs me", which is a typical value, not an average that one outlier
	 * owns.
	 */
	public double medianDelveTicks()
	{
		return median(totals(kills()));
	}

	/** Per-phase median across completed delves, counting only delves the phase actually happened in. */
	public double medianPhaseTicks(DelvePhase phase)
	{
		List<Integer> samples = new ArrayList<>();
		for (StoredDelve delve : kills())
		{
			// A phase the boss never reached is absent, not zero-length. Counting it as 0 would
			// pull the median toward a duration that never occurred.
			if (delve.occurrencesOf(phase) > 0)
			{
				samples.add(delve.ticksIn(phase));
			}
		}
		return median(samples);
	}

	private static List<Integer> totals(List<StoredDelve> delves)
	{
		List<Integer> out = new ArrayList<>();
		for (StoredDelve delve : delves)
		{
			out.add(delve.getTotalTicks());
		}
		return out;
	}

	static double median(List<Integer> values)
	{
		if (values.isEmpty())
		{
			return 0;
		}

		List<Integer> sorted = new ArrayList<>(values);
		Collections.sort(sorted);
		int n = sorted.size();
		return n % 2 == 1
			? sorted.get(n / 2)
			: (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
	}
}
