package com.doomutilities.stats;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * The canonical store has to survive a write and a read unchanged.
 *
 * This is the property everything else rests on: the panel never sees a {@link DelveRecord}, only
 * what came back off disk. A field that serialises but does not deserialise would show up as a
 * quietly wrong panel rather than as an error.
 */
public class StoredDelveTest
{
	private static final Gson GSON = new Gson();

	private static DelveRecord recordedDelve()
	{
		DelveRecord record = new DelveRecord(24, 1000);
		record.setRunId("2026-08-11_18-58-57");
		record.setDelveIndex(16);
		record.setSessionElapsed(1000);

		record.openSegment(DelvePhase.START, 1000);
		record.addDamage(1012, DamageSource.VENOM, 5, 5, -1);
		record.openSegment(DelvePhase.SHIELD, 1030);
		// 3445 stands in for whichever projectile landed; the point is that the id is carried.
		record.addDamage(1044, DamageSource.PROJECTILE, 19, 16, 3445);
		record.addDamage(1044, DamageSource.SELF_DIVINE, 10, 16, -1);
		record.addRecovery(1050, false);
		record.addRecovery(1051, true);
		record.openSegment(DelvePhase.BURROW, 1075);
		record.closeOpenSegment(1119);

		record.setEndTick(1119);
		record.setOutcome(DelveOutcome.KILLED);
		record.setReportedDuration("1:11.40");
		return record;
	}

	@Test
	public void roundTripsThroughJsonUnchanged()
	{
		StoredDelve original = StoredDelve.from(recordedDelve());
		StoredDelve reloaded = GSON.fromJson(GSON.toJson(original), StoredDelve.class);

		assertEquals(original.getRunId(), reloaded.getRunId());
		assertEquals(original.getDelveIndex(), reloaded.getDelveIndex());
		assertEquals(original.getLevel(), reloaded.getLevel());
		assertEquals(original.getTotalTicks(), reloaded.getTotalTicks());
		assertEquals(original.getSegments().size(), reloaded.getSegments().size());
		assertEquals(original.getDamage().size(), reloaded.getDamage().size());
		assertEquals(original.getRecovery().size(), reloaded.getRecovery().size());

		// Derived views must agree too -- they are what the panel actually reads.
		assertEquals(original.damageTaken(), reloaded.damageTaken());
		assertEquals(original.hitsTaken(), reloaded.hitsTaken());
		assertEquals(original.recoveryTicks(), reloaded.recoveryTicks());
		assertEquals(original.ticksIn(DelvePhase.SHIELD), reloaded.ticksIn(DelvePhase.SHIELD));
	}

	/** Enums survive as their column names, so a rename of a Java constant cannot orphan old data. */
	@Test
	public void enumsSurviveAsStableColumnNames()
	{
		String json = GSON.toJson(StoredDelve.from(recordedDelve()));

		assertTrue(json.contains("\"phase\":\"shield\""));
		assertTrue(json.contains("\"source\":\"projectile\""));
		assertTrue(json.contains("\"category\":\"boss\""));

		StoredDelve reloaded = GSON.fromJson(json, StoredDelve.class);
		assertEquals(DamageSource.PROJECTILE, reloaded.getDamage().get(1).source());
		assertEquals(DelvePhase.SHIELD, reloaded.getDamage().get(1).phase());
		assertEquals(DamageCategory.BOSS_ATTACK, reloaded.getDamage().get(1).category());
	}

	/**
	 * The reconciliation invariant, now structural.
	 *
	 * Self-inflicted damage is a cost the player chose, not damage the fight landed, so it is
	 * present in the record and absent from the total. Storing instances rather than pre-summed
	 * columns is what makes that impossible to get out of step.
	 */
	@Test
	public void selfInflictedDamageIsRecordedButNotCountedAgainstThePlayer()
	{
		StoredDelve delve = StoredDelve.from(recordedDelve());

		assertEquals(3, delve.getDamage().size());
		assertEquals(2, delve.hitsTaken());
		assertEquals(24, delve.damageTaken());
		assertEquals(10, delve.damageFrom(DamageSource.SELF_DIVINE));
		assertEquals(10, delve.damageFrom(DamageCategory.SELF_INFLICTED));
	}

	/**
	 * Venom is categorised as environmental, not as an attack.
	 *
	 * Encoded as a test because it is knowledge about the encounter rather than something the
	 * hitsplat reveals -- it comes from acid on the floor applying venom when run over. Nothing in
	 * the data would catch this being changed back by accident.
	 */
	@Test
	public void venomIsEnvironmentalNotABossAttack()
	{
		assertEquals(DamageCategory.ENVIRONMENTAL, DamageSource.VENOM.getCategory());
		assertEquals(DamageCategory.BOSS_ATTACK, DamageSource.PROJECTILE.getCategory());
		assertNotEquals(DamageSource.VENOM.getCategory(), DamageSource.TRAMPLE.getCategory());
	}

	/**
	 * A projectile hit carries which projectile it was.
	 *
	 * Without the id every boss projectile is one bucket, so a 99 from the beam and an ordinary
	 * shot rolling high are the same record. Carrying it turns identifying the beam into a query
	 * over stored runs instead of a guess at an id.
	 */
	@Test
	public void projectileHitsCarryTheirProjectileId()
	{
		StoredDelve delve = StoredDelve.from(recordedDelve());

		assertEquals(3445, delve.getDamage().get(1).getProjectileId());
		// Nothing else claims one, so they stay explicitly unknown rather than defaulting to 0.
		assertEquals(-1, delve.getDamage().get(0).getProjectileId());
		assertEquals(-1, delve.getDamage().get(2).getProjectileId());
	}

	/** Hits carry where in their phase they landed, which absolute ticks cannot express. */
	@Test
	public void hitsCarryTheirOffsetIntoThePhase()
	{
		StoredDelve delve = StoredDelve.from(recordedDelve());

		// The venom hit landed on tick 1012, twelve ticks into a START phase that opened at 1000.
		assertEquals(12, delve.getDamage().get(0).getPhaseTick());

		// The projectile landed 14 ticks into SHIELD, which opened at 1030.
		assertEquals(14, delve.getDamage().get(1).getPhaseTick());
	}
}
