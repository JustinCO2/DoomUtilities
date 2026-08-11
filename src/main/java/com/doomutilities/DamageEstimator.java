package com.doomutilities;

import com.doomutilities.attackstyles.AttackStyle;
import com.doomutilities.attackstyles.WeaponType;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;

/**
 * Turns XP drops back into the damage that caused them.
 *
 * Melee and ranged are resolved the instant the StatChanged arrives, because those grant
 * exactly 4 XP per damage (or 2, or 4/3, depending on style) and divide cleanly.
 *
 * Magic is different: the Magic XP for a spell is contaminated by the spell's own base XP,
 * so it cannot be inverted. Instead we fall back to Hitpoints XP, which is granted at a flat
 * 4/3 per damage for every damage type in the game. Resolving that at the end of the tick --
 * once we know no melee or ranged drop arrived -- is what lets this work for powered staves
 * and every other magic weapon without maintaining a per-item weapon list.
 */
@Singleton
class DamageEstimator
{
	private static final double HITPOINTS_XP_PER_DAMAGE = 4.0 / 3.0;

	/** Skills whose XP inverts exactly, in the order we prefer to read them. */
	private static final Skill[] EXACT_SKILLS = {
		Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED
	};

	private final Client client;

	private final int[] previousExp = new int[Skill.values().length];
	private final Map<Skill, Integer> pendingFakeXp = new EnumMap<>(Skill.class);

	private AttackStyle attackStyle = AttackStyle.OTHER;
	private int styleVarp = -1;
	private int weaponCategoryVarbit = -1;
	private int castingModeVarbit = -1;

	private int pendingHitpointsXp;
	private boolean processedThisTick;

	@Inject
	DamageEstimator(Client client)
	{
		this.client = client;
	}

	AttackStyle getAttackStyle()
	{
		return attackStyle;
	}

	/** Seed the XP baseline so the first real drop is not read as a giant hit. */
	void primeExperience()
	{
		int[] experiences = client.getSkillExperiences();
		if (experiences == null)
		{
			return;
		}
		int len = Math.min(experiences.length, previousExp.length);
		System.arraycopy(experiences, 0, previousExp, 0, len);
	}

	void reset()
	{
		Arrays.fill(previousExp, 0);
		pendingFakeXp.clear();
		pendingHitpointsXp = 0;
		processedThisTick = false;
	}

	/** Re-read the three varbits that determine the current attack style. */
	void syncAttackStyle()
	{
		styleVarp = client.getVarpValue(VarPlayerID.COM_MODE);
		weaponCategoryVarbit = client.getVarbitValue(VarbitID.COMBAT_WEAPON_CATEGORY);
		castingModeVarbit = client.getVarbitValue(VarbitID.AUTOCAST_DEFMODE);

		WeaponType type = WeaponType.getWeaponType(weaponCategoryVarbit);
		if (type == null)
		{
			attackStyle = AttackStyle.OTHER;
			return;
		}

		AttackStyle[] styles = type.getAttackStyles();
		if (styleVarp < 0 || styleVarp >= styles.length)
		{
			attackStyle = AttackStyle.OTHER;
			return;
		}

		AttackStyle resolved = styles[styleVarp];
		if (resolved == null)
		{
			resolved = AttackStyle.OTHER;
		}
		else if (resolved == AttackStyle.CASTING && castingModeVarbit == 1)
		{
			resolved = AttackStyle.DEFENSIVE_CASTING;
		}

		attackStyle = resolved;
	}

	/** True if any of the style varbits moved, meaning syncAttackStyle should run. */
	boolean attackStyleVarsChanged()
	{
		return styleVarp != client.getVarpValue(VarPlayerID.COM_MODE)
			|| weaponCategoryVarbit != client.getVarbitValue(VarbitID.COMBAT_WEAPON_CATEGORY)
			|| castingModeVarbit != client.getVarbitValue(VarbitID.AUTOCAST_DEFMODE);
	}

	/**
	 * @return damage to apply immediately, or 0 if this drop is not a usable source this tick.
	 */
	int onStatChanged(Skill skill, int currentXp, double xpMultiplier)
	{
		int ordinal = skill.ordinal();
		if (ordinal >= previousExp.length)
		{
			return 0;
		}

		int previous = previousExp[ordinal];
		previousExp[ordinal] = currentXp;

		if (previous <= 0 || currentXp <= previous)
		{
			return 0;
		}

		int delta = currentXp - previous;

		if (skill == Skill.HITPOINTS)
		{
			// Stash it: only usable if no exact source shows up before the tick ends.
			pendingHitpointsXp += delta;
			return 0;
		}

		if (processedThisTick || !isExactSkill(skill))
		{
			return 0;
		}

		int damage = damageFrom(skill, delta, xpMultiplier);
		if (damage > 0)
		{
			processedThisTick = true;
		}
		return damage;
	}

	void onFakeXpDrop(Skill skill, int xp)
	{
		pendingFakeXp.merge(skill, xp, Integer::sum);
	}

	/**
	 * Resolve anything we deliberately deferred: fake XP drops, and Hitpoints XP for magic.
	 * Called from onGameTick, which fires after the tick's StatChanged events.
	 */
	int resolveDeferred(double xpMultiplier)
	{
		if (processedThisTick)
		{
			return 0;
		}

		for (Skill skill : EXACT_SKILLS)
		{
			Integer xp = pendingFakeXp.get(skill);
			if (xp == null || xp <= 0)
			{
				continue;
			}
			int damage = damageFrom(skill, xp, xpMultiplier);
			if (damage > 0)
			{
				processedThisTick = true;
				return damage;
			}
		}

		int hitpointsXp = pendingHitpointsXp;
		Integer fakeHitpoints = pendingFakeXp.get(Skill.HITPOINTS);
		if (fakeHitpoints != null)
		{
			hitpointsXp += fakeHitpoints;
		}

		if (hitpointsXp > 0)
		{
			int damage = damageFrom(Skill.HITPOINTS, hitpointsXp, xpMultiplier);
			if (damage > 0)
			{
				processedThisTick = true;
				return damage;
			}
		}

		return 0;
	}

	void endTick()
	{
		processedThisTick = false;
		pendingHitpointsXp = 0;
		pendingFakeXp.clear();
	}

	private static boolean isExactSkill(Skill skill)
	{
		for (Skill s : EXACT_SKILLS)
		{
			if (s == skill)
			{
				return true;
			}
		}
		return false;
	}

	private int damageFrom(Skill skill, int xpDelta, double xpMultiplier)
	{
		double xpPerDamage = xpPerDamage(skill);
		if (xpPerDamage <= 0)
		{
			return 0;
		}

		if (xpMultiplier < 1e-6)
		{
			xpMultiplier = 1.0;
		}

		return (int) Math.round(xpDelta / xpPerDamage / xpMultiplier);
	}

	/** How much XP this skill receives per point of damage under the current attack style. */
	private double xpPerDamage(Skill skill)
	{
		switch (skill)
		{
			case ATTACK:
			case STRENGTH:
			case DEFENCE:
				switch (attackStyle)
				{
					case ACCURATE:
					case AGGRESSIVE:
					case DEFENSIVE:
						return 4.0;
					case CONTROLLED:
						// 4 XP split evenly across attack, strength and defence.
						return 4.0 / 3.0;
					case DEFENSIVE_CASTING:
						// Defence gets 1 per damage while defensive casting.
						return 1.0;
					default:
						// Longrange grants defence XP too, but ranged is the cleaner source.
						return 0;
				}
			case RANGED:
				switch (attackStyle)
				{
					case RANGING:
						return 4.0;
					case LONGRANGE:
						// Split evenly with defence.
						return 2.0;
					default:
						return 0;
				}
			case HITPOINTS:
				return HITPOINTS_XP_PER_DAMAGE;
			default:
				return 0;
		}
	}
}
