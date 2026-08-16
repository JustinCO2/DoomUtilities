package com.doomutilities.stats;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins the pace projection to the Deep Delve Pacer's arithmetic.
 *
 * The numbers are the second run in the 2026-08-11 session -- delves 9 through 33, straight out of
 * the recorded CSV. The point of these tests is not that the projection is good; it is that it is
 * <em>the same</em>. Two projections of one run that disagree are worse than either alone, so any
 * change that makes this diverge from the infobox should fail here loudly.
 */
public class PaceModelTest
{
	/** delve 9..33, total ticks, in play order. */
	private static final int[] RUN_2 = {
		123, 149, 133, 96, 135, 144, 119, 111, 106, 135, 114, 108, 139,
		123, 161, 119, 158, 120, 116, 152, 130, 162, 153, 130, 114
	};

	/** Ticks spent logged in before delve 8 completed: banking, travel and the shallow delves. */
	private static final int PRE_DELVE_TICKS = 500;

	/** Ramp-up of the recorded 08-14 run: wave 9 began 918 ticks after login. */
	private static final int DEATH_RUN_RAMP_UP = 918;

	private static StoredRun recordedRun(boolean withLoginAnchor)
	{
		StoredRun run = new StoredRun("2026-08-11_18-58-57");
		int runElapsed = 0;
		int loginElapsed = PRE_DELVE_TICKS;

		for (int i = 0; i < RUN_2.length; i++)
		{
			loginElapsed += RUN_2[i];

			StoredDelve delve = new Gson().fromJson(
				"{\"runId\":\"2026-08-11_18-58-57\","
					+ "\"delveIndex\":" + (i + 1) + ","
					+ "\"level\":" + (9 + i) + ","
					+ "\"outcome\":\"KILLED\","
					+ "\"startTick\":" + runElapsed + ","
					+ "\"sessionElapsed\":" + runElapsed + ","
					+ "\"totalTicks\":" + RUN_2[i] + ","
					+ "\"fightTicks\":" + RUN_2[i] + ","
					+ "\"pacerTicks\":" + RUN_2[i] + ","
					+ "\"rampUpLoginTick\":" + (withLoginAnchor ? PRE_DELVE_TICKS : -1) + ","
					+ "\"loginCompletionTick\":" + (withLoginAnchor ? loginElapsed : -1)
					+ "}",
				StoredDelve.class);
			run.add(delve);
			runElapsed += RUN_2[i];
		}
		return run;
	}

	@Test
	public void averageIsTheCumulativeMeanOverLevelMinusEight()
	{
		PaceModel pace = new PaceModel(recordedRun(true));

		// 3250 ticks of deep delving across levels 9..33. The pacer's divisor is level - 8 = 25,
		// not the number of delves recorded -- kept identical so the two cannot drift apart.
		assertEquals(130.0, pace.getAverageDelveTicks(), 0.001);
	}

	@Test
	public void projectionIsLevelPlusRemainingOverAverage()
	{
		PaceModel pace = new PaceModel(recordedRun(true));

		assertTrue(pace.hasProjection());

		// Login clock at the last completion is 500 + 3250 = 3750, leaving 32250 of the six-hour
		// budget. 32250 / 130 = 248 more delves from level 33.
		assertEquals(32250, pace.remainingTicks());
		assertEquals(281, pace.getProjectedLevel());
	}

	/**
	 * The bug this replaced: measuring remaining time from the first deep delve rather than login.
	 *
	 * Anchoring to the run silently hands back everything spent before it -- banking, travelling,
	 * delves 1-8 -- and reports a deeper projection than the logout timer allows. Even a modest 500
	 * ticks of preamble is worth three levels here, and a real session's preamble is far longer.
	 */
	@Test
	public void runAnchoredClockWouldOverProject()
	{
		StoredRun run = recordedRun(true);
		PaceModel pace = new PaceModel(run);

		int runAnchored = 33 + (int) ((PaceModel.MAX_LOGIN_TICKS - run.elapsedTicks()) / 130.0);

		assertEquals(284, runAnchored);
		assertTrue("login-anchored projection must be the more conservative one",
			pace.getProjectedLevel() < runAnchored);
	}

	/**
	 * No login, no projection -- and it says so rather than guessing.
	 *
	 * Enabling the plugin mid-session means the login moment was genuinely never observed. A
	 * fabricated anchor would produce a confidently wrong number, which is worse than none.
	 */
	@Test
	public void withoutALoginAnchorThereIsNoProjection()
	{
		PaceModel pace = new PaceModel(recordedRun(false));

		assertTrue("the run still has delves to describe", pace.hasData());
		assertFalse("but no projection can be stated", pace.hasProjection());
		assertEquals(33, pace.getProjectedLevel());
		assertEquals(-1, pace.remainingTicks());
	}

	@Test
	public void lastDelveIsComparedAgainstTheAverageDrivingTheProjection()
	{
		PaceModel pace = new PaceModel(recordedRun(true));

		// Final delve cost 114 against an average of 130, so it beat pace by 16 ticks.
		assertEquals(-16.0, pace.lastDelveDeltaTicks(), 0.001);
	}

	@Test
	public void medianIsUsedForPerDelveDeltasNotForTheProjection()
	{
		StoredRun run = recordedRun(true);

		// 25 samples; the 13th smallest is 130. On this run the mean happens to match exactly --
		// the case for the median rests on the wider session, where one 290 tick delve pulls the
		// mean clear of anything typical.
		assertEquals(130.0, run.medianDelveTicks(), 0.001);
		assertEquals(130.0, run.elapsedTicks() / 25.0, 0.001);
	}

	/**
	 * A run that ends in death must not be averaged as though that delve counted.
	 *
	 * Real data: run-2026-08-14_15-47-14 completed waves 9-18 for 1332 ticks and then died on 19.
	 * Dividing by {@code depth - 8} counts eleven delves' worth of divisor against ten delves' worth
	 * of time, so the average comes out at 121.1 instead of 133.2 and the projection reads 297
	 * instead of 271 -- a 26 wave overstatement, worst on exactly the run a player most wants to
	 * understand.
	 */
	@Test
	public void aRunEndingInDeathIsNotAveragedAsThoughItCompleted()
	{
		int[] completed = {115, 140, 165, 128, 147, 120, 119, 136, 132, 130};

		StoredRun run = new StoredRun("2026-08-14_15-47-14");
		int loginTick = 918;
		for (int i = 0; i < completed.length; i++)
		{
			loginTick += completed[i];
			run.add(delve(9 + i, completed[i], "KILLED", completed[i], loginTick));
		}
		// Died on 19: reached, never completed, so it contributes no pace sample at all.
		run.add(delve(19, 90, "PLAYER_DIED", -1, -1));

		assertEquals(19, run.depth());
		assertEquals(18, run.lastCompletedLevel());

		PaceModel pace = new PaceModel(run);

		assertEquals(133.2, pace.getAverageDelveTicks(), 0.05);
		assertEquals(2250, run.latestLoginCompletionTick());
		assertEquals(271, pace.getProjectedLevel());

		// What the old arithmetic produced, kept explicit so a regression is unmistakable.
		double polluted = 1332.0 / (run.depth() - 8);
		int oldProjection = run.depth() + (int) ((PaceModel.MAX_LOGIN_TICKS - 2250) / polluted);
		assertEquals(297, oldProjection);
	}

	/**
	 * The incomplete wave is excluded from every aggregate, not just the projection.
	 *
	 * It is one rule applied everywhere rather than a special case per statistic, because the
	 * failure mode is silent: a twenty-second wave counted as a wave quietly drags the mean, the
	 * per-wave rates and the wave count, and every one of those reads plausibly wrong.
	 */
	@Test
	public void everyAggregateIgnoresTheIncompleteWave()
	{
		int[] completed = {115, 140, 165, 128, 147, 120, 119, 136, 132, 130};

		StoredRun run = new StoredRun("2026-08-14_15-47-14");
		int loginTick = 918;
		int sessionElapsed = 0;
		for (int i = 0; i < completed.length; i++)
		{
			loginTick += completed[i];
			run.add(delve(9 + i, completed[i], "KILLED", completed[i], loginTick, sessionElapsed));
			sessionElapsed += completed[i];
		}
		// The death lands after every completed wave, so a run-length that counted it would run
		// past the last completion it is paired with.
		run.add(delve(19, 35, "PLAYER_DIED", -1, -1, sessionElapsed));

		assertEquals(11, run.getDelves().size());
		assertEquals(10, run.completedCount());
		assertEquals(1, run.incompleteCount());

		// Wave count and final wave both report what was finished.
		assertEquals(18, run.lastCompletedLevel());
		assertEquals(19, run.depth());

		// Elapsed stops at the last completion rather than running on into the death, so it pairs
		// with the wave count beside it instead of describing a longer run over fewer waves.
		assertEquals(sessionElapsed, run.elapsedTicks());

		// Over the ten real samples only. Sorted, the middle pair is 130 and 132.
		assertEquals(131.0, run.medianDelveTicks(), 0.001);
	}

	private static StoredDelve delve(int level, int total, String outcome, int pacer, int loginTick)
	{
		return delve(level, total, outcome, pacer, loginTick, 0);
	}

	private static StoredDelve delve(int level, int total, String outcome, int pacer,
		int loginTick, int sessionElapsed)
	{
		return new Gson().fromJson(
			"{\"runId\":\"2026-08-14_15-47-14\",\"delveIndex\":" + level + ",\"level\":" + level
				+ ",\"outcome\":\"" + outcome + "\",\"totalTicks\":" + total
				+ ",\"sessionElapsed\":" + sessionElapsed
				+ ",\"rampUpLoginTick\":" + DEATH_RUN_RAMP_UP
				+ ",\"pacerTicks\":" + pacer + ",\"loginCompletionTick\":" + loginTick + "}",
			StoredDelve.class);
	}

	@Test
	public void emptyRunDegradesQuietly()
	{
		PaceModel pace = new PaceModel(new StoredRun("empty"));

		assertFalse(pace.hasData());
		assertFalse(pace.hasProjection());
		assertEquals(0.0, pace.lastDelveDeltaTicks(), 0.001);
	}
}
