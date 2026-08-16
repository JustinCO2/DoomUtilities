package com.doomutilities.stats;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;

/**
 * The pace projection, reproducing the established Deep Delve Pacer's arithmetic exactly.
 *
 * Identical by intent, not by coincidence. Two projections of the same run that disagree are worse
 * than either alone, so this deliberately matches the infobox rather than trying to improve on it:
 *
 * <ul>
 *   <li>The clock is <b>ticks since login</b>, because that is what the six-hour forced logout
 *       counts. Measuring from the first deep delve instead hands back every minute spent banking,
 *       travelling and clearing delves 1-8, and reports more time remaining than really exists.</li>
 *   <li>A delve's cost is <b>completion message to completion message</b>, with delve 8's
 *       completion anchoring the first deep delve -- not the boss-spawn boundary the phase timings
 *       use.</li>
 *   <li>The average is the <b>cumulative mean over every deep delve so far</b>, divided by
 *       {@code level - 8}, with no trailing window and no outlier handling.</li>
 * </ul>
 *
 * The result is a single, maximally optimistic figure: it assumes current average pace holds for
 * the entire remaining time, which is the best case rather than the likely one. That is the
 * intended reading -- a ceiling to aim at.
 *
 * Phase-level analysis below still uses the boss-spawn boundaries and medians, because "where did
 * this delve's time go" and "how deep can I get" are different questions and the right measurement
 * for one is the wrong measurement for the other.
 */
@Getter
public class PaceModel
{
	/** Six hours from login, the forced logout. The hard ceiling every projection is bounded by. */
	public static final int MAX_LOGIN_TICKS = 36000;

	/** The last wave before deep delving starts. Projections count up from here. */
	private static final int LAST_SHALLOW_WAVE = 8;

	private final StoredRun run;

	/** Completed delves, in play order. */
	private final List<StoredDelve> kills;

	/** Median delve cost across the run, boss-spawn boundaries. Baseline for per-delve deltas. */
	private final double runMedianTicks;

	/** Cumulative mean deep-delve cost on the pacer's own boundaries. Drives the projection. */
	private final double averageDelveTicks;

	/** Ticks since login at the latest completion, or -1 when login was never observed. */
	private final int loginElapsed;

	private final int currentLevel;

	/** Deepest level reachable if the current average holds for all remaining time. */
	private final int projectedLevel;

	/** Ticks spent reaching wave 9, deducted from the budget before any wave is projected. */
	private final int rampUpTicks;

	/** Whether that ramp-up was measured for this run or fell back to an estimate. */
	private final boolean rampUpMeasured;

	public PaceModel(StoredRun run)
	{
		this.run = run;
		this.kills = run.kills();
		this.runMedianTicks = run.medianDelveTicks();
		// The level the projection counts from is the deepest one FINISHED, not the deepest one
		// entered. A run that died on 15 completed 14, and projecting from 15 both starts a level
		// too high and divides fourteen delves' worth of time by fifteen.
		this.currentLevel = run.lastCompletedLevel();
		this.loginElapsed = run.latestLoginCompletionTick();
		this.rampUpTicks = run.rampUpTicks();
		this.rampUpMeasured = run.rampUpMeasured();
		this.averageDelveTicks = computeAverage();
		this.projectedLevel = computeProjection();
	}

	/**
	 * Mean of the pacer-boundary costs across the delves that actually produced one.
	 *
	 * The reference implementation divides by {@code level - 8}, which is the same number whenever
	 * every delve from 9 upward completed and was recorded -- the normal case, where this and the
	 * infobox agree exactly. It is deliberately not the same when a delve is missing:
	 *
	 * <ul>
	 *   <li>A run that ends in death contributes no completion for the delve it died on, so
	 *       {@code level - 8} counts a delve whose time is not in the sum. That divides by one too
	 *       many, understates the average, and inflates the projection -- worst on exactly the
	 *       runs a player most wants to read back.</li>
	 *   <li>Enabling the plugin mid-descent misses the delve-8 anchor, so the first deep delve has
	 *       no measurable cost either.</li>
	 * </ul>
	 *
	 * Dividing by what was counted keeps the two implementations identical where the reference is
	 * right and correct where it is not.
	 */
	private double computeAverage()
	{
		int sum = 0;
		int counted = 0;

		for (StoredDelve delve : run.getDelves())
		{
			if (delve.getPacerTicks() > 0)
			{
				sum += delve.getPacerTicks();
				counted++;
			}
		}

		return counted == 0 ? 0 : (double) sum / counted;
	}

	/**
	 * Waves reachable in a session, with the cost of getting to wave 9 taken off the budget first.
	 *
	 * Written as {@code 8 + (cap - rampUp) / avg} rather than
	 * {@code currentLevel + (cap - elapsed) / avg}. The two are the same expression -- elapsed is
	 * just {@code rampUp + (currentLevel - 8) * avg}, and substituting it cancels currentLevel out
	 * -- but this form states the deduction instead of burying it in the clock, and it no longer
	 * depends on the current level at all, which removes a whole class of off-by-one against waves
	 * entered but not finished.
	 *
	 * Worth being explicit about the size of that deduction: the ramp-up is a few hundred ticks
	 * against a budget of 36000, so it is worth roughly eight waves. It is a correction, not the
	 * reason a long projection looks large -- that is the flat average being carried far past the
	 * depths it was measured at.
	 */
	private int computeProjection()
	{
		if (averageDelveTicks <= 0 || loginElapsed < 0)
		{
			return currentLevel;
		}

		int budget = Math.max(0, MAX_LOGIN_TICKS - rampUpTicks);
		return LAST_SHALLOW_WAVE + (int) (budget / averageDelveTicks);
	}

	/** Whether a projection can be stated at all. */
	public boolean hasProjection()
	{
		return averageDelveTicks > 0 && loginElapsed >= 0;
	}

	public boolean hasData()
	{
		return !kills.isEmpty();
	}

	/** Time left before the forced logout, or -1 when the login moment was never seen. */
	public int remainingTicks()
	{
		return loginElapsed < 0 ? -1 : Math.max(0, MAX_LOGIN_TICKS - loginElapsed);
	}

	// ------------------------------------------------------- progress toward pace

	/**
	 * How the most recent delve compared to the average driving the projection.
	 *
	 * This is the honest form of "progress toward projected pace": the projection is
	 * {@code level + remaining / average}, so beating the average is precisely what pushes it up.
	 * Comparing a trailing window against the run's own median instead reads as zero whenever the
	 * window covers most of the run, which is exactly when a player most wants the number.
	 */
	public double lastDelveDeltaTicks()
	{
		if (averageDelveTicks <= 0)
		{
			return 0;
		}

		for (int i = run.getDelves().size() - 1; i >= 0; i--)
		{
			StoredDelve delve = run.getDelves().get(i);
			if (delve.getPacerTicks() > 0)
			{
				return delve.getPacerTicks() - averageDelveTicks;
			}
		}
		return 0;
	}

	/** How far a single delve ran over or under the run's median. */
	public double deltaFor(StoredDelve delve)
	{
		return runMedianTicks <= 0 ? 0 : delve.getTotalTicks() - runMedianTicks;
	}

	/** How far one phase of one delve ran over or under the run's median for that phase. */
	public double phaseDeltaFor(StoredDelve delve, DelvePhase phase)
	{
		if (delve.occurrencesOf(phase) == 0)
		{
			return 0;
		}
		return delve.ticksIn(phase) - run.medianPhaseTicks(phase);
	}

	/**
	 * The run's total time delta attributed to each phase.
	 *
	 * Which segment is the story of this run. Phases a delve never reached contribute nothing
	 * rather than counting as instant.
	 */
	public Map<DelvePhase, Double> phaseWaterfall()
	{
		Map<DelvePhase, Double> out = new EnumMap<>(DelvePhase.class);
		for (DelvePhase phase : DelvePhase.values())
		{
			double median = run.medianPhaseTicks(phase);
			double total = 0;
			for (StoredDelve delve : kills)
			{
				if (delve.occurrencesOf(phase) > 0)
				{
					total += delve.ticksIn(phase) - median;
				}
			}
			out.put(phase, total);
		}
		return out;
	}

	/** Delves ordered worst-first by total time. */
	public List<StoredDelve> slowest(int limit)
	{
		List<StoredDelve> sorted = new ArrayList<>(kills);
		sorted.sort((a, b) -> Integer.compare(b.getTotalTicks(), a.getTotalTicks()));
		return sorted.subList(0, Math.min(limit, sorted.size()));
	}

	/**
	 * Ticks this run spent eating and drinking.
	 *
	 * The one number that connects damage taken to the projection: damage costs pace through
	 * recovery time and through ending the run, and nothing else.
	 */
	public int recoveryTicks()
	{
		return run.recoveryTicks();
	}
}
