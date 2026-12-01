package com.doomutilities;

import java.awt.Color;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(DoomUtilitiesConfig.GROUP)
public interface DoomUtilitiesConfig extends Config
{
	String GROUP = "doomutilities";

	@ConfigSection(
		name = "Predicted death highlight",
		description = "Recolour the Doom the moment your XP drop shows the current hit kills it",
		position = 0
	)
	String predictedDeathSection = "predictedDeathSection";

	@ConfigSection(
		name = "Delve stats",
		description = "Per-delve timing and damage logging for deep delves",
		position = 1
	)
	String delveStatsSection = "delveStatsSection";

	@ConfigSection(
		name = "Quality of life",
		description = "Small visual tweaks with no effect on timing",
		position = 2
	)
	String qualityOfLifeSection = "qualityOfLifeSection";

	@ConfigSection(
		name = "Blert",
		description = "Download your Doom runs from Blert and analyse them with doom-pace",
		position = 3
	)
	String blertSection = "blertSection";

	@ConfigSection(
		name = "Advanced",
		description = "Overrides and diagnostics",
		position = 90,
		closedByDefault = true
	)
	String advancedSection = "advancedSection";

	// ------------------------------------------------ predicted death highlight

	@ConfigItem(
		position = 0,
		keyName = "predictedDeathEnabled",
		name = "Predicted death highlight",
		description = "Recolour the Doom the instant your XP drop shows the current hit will kill "
			+ "it -- before the death animation starts and before the health bar moves",
		section = predictedDeathSection
	)
	default boolean predictedDeathEnabled()
	{
		return true;
	}

	@ConfigItem(
		position = 1,
		keyName = "aliveColor",
		name = "Alive colour",
		description = "Outline colour while the Doom is expected to survive your current hit",
		section = predictedDeathSection
	)
	default Color aliveColor()
	{
		return new Color(0, 200, 255);
	}

	@ConfigItem(
		position = 2,
		keyName = "deadColor",
		name = "Dead colour",
		description = "Outline colour once your XP drop says the current hit kills it",
		section = predictedDeathSection
	)
	default Color deadColor()
	{
		return new Color(255, 40, 40);
	}

	@Range(min = 1, max = 12)
	@ConfigItem(
		position = 3,
		keyName = "borderWidth",
		name = "Border width",
		description = "Thickness of the outline",
		section = predictedDeathSection
	)
	@Units(" px")
	default int borderWidth()
	{
		return 2;
	}

	@Range(min = 0, max = 255)
	@ConfigItem(
		position = 4,
		keyName = "fillOpacity",
		name = "Fill opacity",
		description = "Alpha of the fill inside the outline. 0 disables the fill",
		section = predictedDeathSection
	)
	default int fillOpacity()
	{
		return 40;
	}

	@ConfigItem(
		position = 5,
		keyName = "renderStyle",
		name = "Render style",
		description = "What shape to draw",
		section = predictedDeathSection
	)
	default RenderStyle renderStyle()
	{
		return RenderStyle.HULL;
	}

	@ConfigItem(
		position = 6,
		keyName = "showHpText",
		name = "Show tracked HP",
		description = "Draw the tracked HP above the boss. Useful for sanity checking the estimate",
		section = predictedDeathSection
	)
	default boolean showHpText()
	{
		return false;
	}

	@ConfigItem(
		position = 7,
		keyName = "recolorMenu",
		name = "Recolour menu entries",
		description = "Also tint the right-click and hover text for the Doom",
		section = predictedDeathSection
	)
	default boolean recolorMenu()
	{
		return true;
	}

	// -------------------------------------------------------------- delve stats

	@ConfigItem(
		position = 0,
		keyName = "delveStatsEnabled",
		name = "Log delve stats",
		description = "Record per-delve phase timings and damage taken to a CSV in "
			+ ".runelite/doom-utilities/&lt;username&gt;/",
		section = delveStatsSection
	)
	default boolean delveStatsEnabled()
	{
		return true;
	}

	@ConfigItem(
		position = 1,
		keyName = "chatSplits",
		name = "Chat splits",
		description = "Print a split line to chat when each delve finishes: total time then each "
			+ "phase, with the difference against your running average for this run",
		section = delveStatsSection
	)
	default boolean chatSplits()
	{
		return true;
	}

	@ConfigItem(
		position = 2,
		keyName = "threeTickSounds",
		name = "3t bow sounds",
		description = "Play a short sound when a 3t bow lands, and a duller one when it comes out "
			+ "a tick late. Uses the game's own sound effects, so it follows your sound volume",
		section = delveStatsSection
	)
	default boolean threeTickSounds()
	{
		return false;
	}

	@ConfigItem(
		position = 3,
		keyName = "perfectSoundId",
		name = "Perfect sound id",
		description = "Sound effect id for a clean 3t. Default 3924 is the GE coin tinkle -- "
			+ "bright, short, and quiet enough to hear a few hundred times a run. "
			+ "Set to 0 to mute just this cue.<br>"
			+ "Other ideas: 3925 dingaling, 3928 collect bloop, 2582 item pickup, 3220 mining tink",
		section = delveStatsSection
	)
	default int perfectSoundId()
	{
		return 3924;
	}

	@ConfigItem(
		position = 4,
		keyName = "greatSoundId",
		name = "Great sound id",
		description = "Sound effect id for a mistimed but still-faster-than-normal attack. "
			+ "Default 3929 is the GE increment plop -- deliberately duller than the perfect "
			+ "sound so the two are distinguishable without looking. "
			+ "Set to 0 to mute just this cue.<br>"
			+ "Other ideas: 3930 decrement plop, 2266 UI boop, 511 zero-damage splat",
		section = delveStatsSection
	)
	default int greatSoundId()
	{
		return 3929;
	}

	@ConfigItem(
		position = 5,
		keyName = "showPanel",
		name = "Side panel",
		description = "Show the Doom Utilities panel: projected pace, where a run's time went, and "
			+ "where its damage came from, delve by delve",
		section = delveStatsSection
	)
	default boolean showPanel()
	{
		return true;
	}

	// ------------------------------------------------------------ quality of life

	@ConfigItem(
		position = 0,
		keyName = "hideDelveTransitionFade",
		name = "Hide delve transition fade",
		description = "Skips the black fade-to-transparent overlay when descending to the next "
			+ "delve -- the same trick the Tombs of Amascut plugin uses to hide the fade between "
			+ "raid rooms. Purely visual: the underlying loading is unchanged, so this has no "
			+ "effect on your recorded downtime, only on how the transition looks",
		section = qualityOfLifeSection
	)
	default boolean hideDelveTransitionFade()
	{
		return false;
	}

	// ----------------------------------------------------------------- advanced

	@ConfigItem(
		position = 1,
		keyName = "debugLogging",
		name = "Log damage estimates",
		description = "Write every XP drop, the damage inferred from it, and the hitsplat that "
			+ "actually landed to the client log",
		section = advancedSection
	)
	default boolean debugLogging()
	{
		return false;
	}

	@ConfigItem(
		position = 2,
		keyName = "discoveryLogging",
		name = "Discovery logging",
		description = "Record every projectile, graphic, animation, NPC, sound, varbit and "
			+ "hitsplat seen inside the delve to a file, so damage sources and phase boundaries "
			+ "can be identified from real data. Writes to "
			+ ".runelite/doom-utilities/&lt;username&gt;/discovery-&lt;timestamp&gt;.tsv. "
			+ "Leave this off day-to-day -- 'Auto-capture unknown damage' below gets the same "
			+ "detail passively, without a line-per-tick file for every delve",
		section = advancedSection
	)
	default boolean discoveryLogging()
	{
		return false;
	}

	@ConfigItem(
		position = 3,
		keyName = "autoCaptureUnknownDamage",
		name = "Auto-capture unknown damage",
		description = "Keep a rolling ~15 tick memory of everything (projectiles, graphics, "
			+ "animations, sounds, varbits, hitsplats...) even while discovery logging above is "
			+ "off, and save it to a file the moment a hit cannot be classified -- rocks, the "
			+ "beam cannon and larva leaks all land in that bucket today. Costs nothing when "
			+ "nothing unknown happens: nothing is written to disk until triggered. "
			+ "Requires 'Log delve stats' to be on, since that is what detects an unknown hit. "
			+ "Writes to .runelite/doom-utilities/&lt;username&gt;/auto-discovery-&lt;timestamp&gt;.tsv",
		section = advancedSection
	)
	default boolean autoCaptureUnknownDamage()
	{
		return true;
	}

	// ------------------------------------------------------------------ blert

	@ConfigItem(
		position = 0,
		keyName = "blertSyncEnabled",
		name = "Sync runs from Blert",
		description = "After you leave the delve, download your new Doom runs from Blert into "
			+ ".runelite/doom-utilities/blert. Use ::doomsync to sync now, or ::doomsync pool to "
			+ "also download fast public runs to compare against",
		section = blertSection
	)
	default boolean blertSyncEnabled()
	{
		return true;
	}

	@ConfigItem(
		position = 1,
		keyName = "blertUsername",
		name = "Blert username",
		description = "The name your runs are recorded under on Blert. Leave empty to use the "
			+ "logged in character's name",
		section = blertSection
	)
	default String blertUsername()
	{
		return "";
	}

	@Range(min = 0, max = 1800)
	@Units(Units.SECONDS)
	@ConfigItem(
		position = 2,
		keyName = "blertSyncDelaySeconds",
		name = "Sync delay",
		description = "How long to wait after leaving the delve before syncing, so Blert has "
			+ "finished processing the run",
		section = blertSection
	)
	default int blertSyncDelaySeconds()
	{
		return 120;
	}

	@Range(min = 9, max = 1000)
	@ConfigItem(
		position = 3,
		keyName = "blertPoolMinDelve",
		name = "Pool: minimum delve",
		description = "::doomsync pool downloads public solo runs that completed at least this delve",
		section = blertSection
	)
	default int blertPoolMinDelve()
	{
		return 40;
	}

	@Range(min = 1, max = 2000)
	@ConfigItem(
		position = 4,
		keyName = "blertPoolMaxRuns",
		name = "Pool: maximum runs",
		description = "::doomsync pool downloads at most this many public runs, newest first",
		section = blertSection
	)
	default int blertPoolMaxRuns()
	{
		return 200;
	}

	@ConfigItem(
		position = 5,
		keyName = "doompacePath",
		name = "doom-pace folder",
		description = "Folder you cloned doom-pace into. When set, each sync runs its analysis and "
			+ "writes summaries to .runelite/doom-utilities/blert/summaries",
		section = blertSection
	)
	default String doompacePath()
	{
		return "";
	}

	@ConfigItem(
		position = 6,
		keyName = "pythonCommand",
		name = "Python command",
		description = "How to start Python 3.10+, e.g. python, python3 or py",
		section = blertSection
	)
	default String pythonCommand()
	{
		return "python";
	}

	enum RenderStyle
	{
		HULL,
		TILE,
		BOTH
	}

}