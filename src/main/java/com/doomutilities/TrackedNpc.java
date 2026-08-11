package com.doomutilities;

import lombok.Getter;
import lombok.Setter;
import net.runelite.api.NPC;

/**
 * Our own HP model for a single NPC.
 *
 * {@code hp} is the authoritative value, corrected by real hitsplats. {@code queuedDamage} is
 * damage we have inferred from an XP drop but whose hitsplat has not landed yet -- the
 * "in flight" prediction. Death is predicted when queuedDamage >= hp.
 */
@Getter
@Setter
class TrackedNpc
{
	private final NPC npc;

	private int hp;
	private int maxHp;

	/** Damage inferred from XP drops that has not yet been confirmed by a hitsplat. */
	private int queuedDamage;

	/** True once we believe the NPC is dead, whether predicted or confirmed. */
	private boolean dead;

	/** Tick of the first hitsplat after being marked dead; used to time the revert check. */
	private int deathTick;

	/**
	 * Tick the prediction was made, which is not the same as the tick it can be judged.
	 *
	 * A ranged killing blow lands its hitsplat one to three ticks after the XP drop, so a
	 * prediction must stay put until a splat actually arrives to confirm or refute it. Only used
	 * for a long backstop in case no splat ever comes.
	 */
	private int predictedTick;

	/** Tick the NPC was added, and the anchor for regen accounting. */
	private int regenAnchorTick;

	TrackedNpc(NPC npc, int maxHp, int tick)
	{
		this.npc = npc;
		this.maxHp = maxHp;
		this.hp = maxHp;
		this.regenAnchorTick = tick;
	}

	int getIndex()
	{
		return npc.getIndex();
	}

	/**
	 * Apply damage inferred from an XP drop and re-evaluate the prediction. This is the
	 * whole point of the plugin: it runs on the XP drop, which lands before the death
	 * animation and before the health bar updates.
	 */
	void applyPredictedDamage(int damage)
	{
		if (maxHp <= 0)
		{
			// We do not know this NPC's HP, so there is nothing to predict against.
			return;
		}

		queuedDamage += damage;
		if (queuedDamage >= hp)
		{
			dead = true;
		}
	}

	/**
	 * Reconcile against a real hitsplat. HP is the authority; the queue is drained by
	 * whatever actually landed so the same damage is never counted twice.
	 */
	void applyHitsplat(int amount, boolean heal)
	{
		if (heal)
		{
			hp = Math.min(maxHp, hp + amount);
			return;
		}

		hp -= amount;

		// The hitsplat settles whatever we predicted for this attack, so the prediction is spent.
		// Draining by the amount instead would leave any overshoot behind to compound across
		// hits -- which is what made the estimate run away over the course of a fight.
		queuedDamage = 0;

		// Only conclude death from HP if we actually know what this NPC's HP was.
		if (!dead && maxHp > 0 && hp <= 0)
		{
			dead = true;
		}
	}

	void markConfirmedDead()
	{
		hp = 0;
		dead = true;
	}

	/**
	 * Force the tracked HP back inside the window the real health bar allows. The bar is coarse,
	 * but it is ground truth -- if our estimate has drifted outside it, our estimate is wrong.
	 */
	void clampHp(int minHp, int maxHpBound)
	{
		if (hp < minHp)
		{
			hp = minHp;
		}
		else if (hp > maxHpBound)
		{
			hp = maxHpBound;
		}
	}

	/** Undo a prediction that turned out to be wrong. */
	void revive(int recalculatedHp)
	{
		dead = false;
		deathTick = 0;
		predictedTick = 0;
		queuedDamage = 0;
		if (recalculatedHp > 0)
		{
			hp = Math.min(maxHp, recalculatedHp);
		}
	}
}
