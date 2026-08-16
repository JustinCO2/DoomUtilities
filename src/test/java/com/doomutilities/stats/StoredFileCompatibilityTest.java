package com.doomutilities.stats;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Real lines from a real stored run, kept as a fixture.
 *
 * The store is append-only and files outlive the code that wrote them, so a schema change that
 * cannot read yesterday's file is a data-loss bug rather than a compile error. These two lines were
 * written before {@code pacerTicks} and {@code loginCompletionTick} existed, which makes them
 * exactly the case worth pinning: everything else still has to load, and the missing fields have to
 * degrade to "unknown" rather than to a confident zero.
 */
public class StoredFileCompatibilityTest
{
	private static final Gson GSON = new Gson();

	/** Delve 11, clean, four 3t bows. Written by the build before the pace fields were added. */
	private static final String PRE_PACE_LINE =
		"{\"version\":1,\"runId\":\"2026-08-11_22-34-40\",\"delveIndex\":3,\"level\":11,"
			+ "\"outcome\":\"KILLED\",\"startTick\":1600,\"sessionElapsed\":1229,"
			+ "\"totalTicks\":126,\"fightTicks\":113,\"reportedDuration\":\"1:07.20\","
			+ "\"segments\":[{\"phase\":\"start\",\"start\":1600,\"end\":1629},"
			+ "{\"phase\":\"shield\",\"start\":1629,\"end\":1672},"
			+ "{\"phase\":\"burrow\",\"start\":1672,\"end\":1713},"
			+ "{\"phase\":\"downtime\",\"start\":1713,\"end\":1725}],"
			+ "\"damage\":[],\"recovery\":[],"
			+ "\"threeTick\":[{\"tick\":1675,\"gapTicks\":3,\"weapon\":\"tbow\",\"ticksSaved\":2,"
			+ "\"success\":true},{\"tick\":1678,\"gapTicks\":3,\"weapon\":\"tbow\","
			+ "\"ticksSaved\":2,\"success\":true},{\"tick\":1686,\"gapTicks\":3,"
			+ "\"weapon\":\"tbow\",\"ticksSaved\":2,\"success\":true},{\"tick\":1689,"
			+ "\"gapTicks\":3,\"weapon\":\"other\",\"ticksSaved\":2,\"success\":true}]}";

	/** Delve 9 from the same file: one self-inflicted hit and the consume that caused it. */
	private static final String WITH_DIVINE_LINE =
		"{\"version\":1,\"runId\":\"2026-08-11_22-34-40\",\"delveIndex\":1,\"level\":9,"
			+ "\"outcome\":\"KILLED\",\"startTick\":1343,\"sessionElapsed\":972,"
			+ "\"totalTicks\":144,\"fightTicks\":124,\"reportedDuration\":\"1:13.80\","
			+ "\"segments\":[{\"phase\":\"start\",\"start\":1343,\"end\":1382},"
			+ "{\"phase\":\"shield\",\"start\":1382,\"end\":1418},"
			+ "{\"phase\":\"burrow\",\"start\":1418,\"end\":1462},"
			+ "{\"phase\":\"post_burrow\",\"start\":1462,\"end\":1467},"
			+ "{\"phase\":\"downtime\",\"start\":1467,\"end\":1486}],"
			+ "\"damage\":[{\"tick\":1370,\"phase\":\"start\",\"phaseTick\":27,"
			+ "\"source\":\"self_divine\",\"category\":\"self\",\"amount\":10,\"hitsplat\":16}],"
			+ "\"recovery\":[{\"tick\":1370,\"phase\":\"start\",\"phaseTick\":27,"
			+ "\"sameTickAttack\":false}],\"threeTick\":[]}";

	@Test
	public void olderFilesStillLoadCompletely()
	{
		StoredDelve delve = GSON.fromJson(PRE_PACE_LINE, StoredDelve.class);

		assertEquals("2026-08-11_22-34-40", delve.getRunId());
		assertEquals(11, delve.getLevel());
		assertEquals(126, delve.getTotalTicks());
		assertTrue(delve.isKill());

		assertEquals(29, delve.ticksIn(DelvePhase.START));
		assertEquals(43, delve.ticksIn(DelvePhase.SHIELD));
		assertEquals(41, delve.ticksIn(DelvePhase.BURROW));
		assertEquals(12, delve.ticksIn(DelvePhase.DOWNTIME));

		// The boss died while burrowed, so post-burrow genuinely never happened.
		assertEquals(0, delve.occurrencesOf(DelvePhase.POST_BURROW));

		assertEquals(8, delve.ticksSaved());
	}

	/**
	 * Fields added after a file was written must read as unknown, never as zero.
	 *
	 * A missing {@code loginCompletionTick} defaulting to 0 would claim the delve finished at the
	 * instant of login and hand the projection nearly the whole six hours as remaining time -- a
	 * confidently wrong answer produced from absent data.
	 */
	@Test
	public void missingPaceFieldsDegradeToUnknownNotZero()
	{
		StoredDelve delve = GSON.fromJson(PRE_PACE_LINE, StoredDelve.class);

		assertEquals(-1, delve.getPacerTicks());
		assertEquals(-1, delve.getLoginCompletionTick());

		StoredRun run = new StoredRun("2026-08-11_22-34-40");
		run.add(delve);

		assertEquals(-1, run.latestLoginCompletionTick());

		PaceModel pace = new PaceModel(run);
		assertTrue("the run still describes itself", pace.hasData());
		assertFalse("but refuses to project from absent data", pace.hasProjection());
	}

	@Test
	public void selfInflictedDamageLoadsWithoutCountingAgainstThePlayer()
	{
		StoredDelve delve = GSON.fromJson(WITH_DIVINE_LINE, StoredDelve.class);

		assertEquals(1, delve.getDamage().size());
		assertEquals(DamageCategory.SELF_INFLICTED, delve.getDamage().get(0).category());
		assertEquals(0, delve.damageTaken());
		assertEquals(0, delve.hitsTaken());

		// The divine dose still cost a tick, and that tick is the damage-to-pace bridge.
		assertEquals(1, delve.recoveryTicks());
	}

	@Test
	public void aRunAssemblesFromItsLinesInPlayOrder()
	{
		StoredRun run = new StoredRun("2026-08-11_22-34-40");
		// Added out of order on purpose: file order should not be load-bearing.
		run.add(GSON.fromJson(PRE_PACE_LINE, StoredDelve.class));
		run.add(GSON.fromJson(WITH_DIVINE_LINE, StoredDelve.class));

		assertEquals(2, run.getDelves().size());
		assertEquals(9, run.getDelves().get(0).getLevel());
		assertEquals(11, run.getDelves().get(1).getLevel());
		assertEquals(11, run.depth());
	}
}
