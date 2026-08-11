package com.doomutilities.stats;

import java.awt.Color;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.runelite.client.chat.ChatMessageBuilder;

/**
 * Turns a finished delve into a split line, in two forms from one set of numbers.
 *
 * The file gets phase names; the chat gets the same figures positionally, because chat space is
 * tight and the order never changes. Both are built here so they can never disagree.
 */
public final class SplitFormatter
{
	private static final double TICK_SECONDS = 0.6;

	private static final DelvePhase[] ORDER = {
		DelvePhase.START,
		DelvePhase.SHIELD,
		DelvePhase.BURROW,
		DelvePhase.POST_BURROW,
		DelvePhase.DOWNTIME
	};

	private static final Map<DelvePhase, String> LABELS = new EnumMap<>(DelvePhase.class);

	static
	{
		LABELS.put(DelvePhase.START, "Start");
		LABELS.put(DelvePhase.SHIELD, "Shield");
		LABELS.put(DelvePhase.BURROW, "Burrow");
		LABELS.put(DelvePhase.POST_BURROW, "Post-burrow");
		LABELS.put(DelvePhase.DOWNTIME, "Downtime");
	}

	private static final Color FASTER = new Color(0, 200, 83);
	private static final Color SLOWER = new Color(220, 60, 60);
	private static final Color NEUTRAL = new Color(170, 170, 170);
	private static final Color HEADLINE = new Color(255, 200, 0);

	private SplitFormatter()
	{
	}

	/**
	 * Baseline for the +/- figures: the running mean over previous successful delves this run.
	 *
	 * Deaths and abandons are excluded -- a delve that ended early is not a pace sample, and
	 * averaging it in would make every subsequent delve look slow. Returns null until there is
	 * something to compare against, which is only ever the first delve of a run.
	 */
	private static Averages baselineFor(DelveRecord record, List<DelveRecord> history)
	{
		Averages averages = new Averages();
		int n = 0;

		for (DelveRecord previous : history)
		{
			if (previous == record || previous.getOutcome() != DelveOutcome.KILLED)
			{
				continue;
			}

			n++;
			averages.total += totalTicks(previous);
			for (DelvePhase phase : ORDER)
			{
				// Count occurrences, not delves. A phase the boss never reached contributes
				// nothing -- neither time nor a denominator -- so the average answers
				// "when I get there, how long does it take" rather than being diluted by zeroes.
				int occurrences = previous.occurrencesOf(phase);
				if (occurrences > 0)
				{
					averages.phase.merge(phase, previous.ticksIn(phase), Integer::sum);
					averages.phaseCount.merge(phase, occurrences, Integer::sum);
				}
			}
		}

		if (n == 0)
		{
			return null;
		}

		averages.total /= n;
		for (DelvePhase phase : ORDER)
		{
			int count = averages.phaseCount.getOrDefault(phase, 0);
			averages.phase.put(phase,
				count == 0 ? -1 : averages.phase.getOrDefault(phase, 0) / count);
		}
		return averages;
	}

	/** Total including downtime -- the only figure that reflects the real cost of a delve. */
	public static int totalTicks(DelveRecord record)
	{
		int total = 0;
		for (DelvePhase phase : ORDER)
		{
			total += record.ticksIn(phase);
		}
		return total;
	}

	/** Width of one time-and-delta cell, wide enough for "12:10.2 (+123.4)". */
	private static final int CELL = 17;

	/**
	 * Column header for the splits file, written once at the top.
	 *
	 * Phase names live here rather than being repeated on every row: with a fixed column width
	 * the position identifies the phase, and repeating six labels per line made the file wider
	 * and harder to scan than the numbers it was carrying.
	 */
	public static String fileHeader()
	{
		StringBuilder head = new StringBuilder();
		head.append(String.format("%-7s%-" + CELL + "s", "delve", "total"));
		for (DelvePhase phase : ORDER)
		{
			head.append(String.format("%-" + CELL + "s", LABELS.get(phase).toLowerCase()));
		}
		head.append("damage");

		StringBuilder rule = new StringBuilder();
		for (int i = 0; i < head.length(); i++)
		{
			rule.append('-');
		}

		return head + "\n" + rule;
	}

	/** One fixed-width row per delve, aligned under {@link #fileHeader()}. */
	public static String toFileLine(DelveRecord record, List<DelveRecord> history)
	{
		Averages baseline = baselineFor(record, history);

		StringBuilder line = new StringBuilder();
		line.append(String.format("%-7d", record.getLevel()));
		// The total always exists, so it is always shown.
		line.append(String.format("%-" + CELL + "s",
			cell(totalTicks(record), baseline == null ? -1 : baseline.total, true)));

		for (DelvePhase phase : ORDER)
		{
			int mean = baseline == null ? -1 : baseline.phase.getOrDefault(phase, -1);
			line.append(String.format("%-" + CELL + "s",
				cell(record.ticksIn(phase), mean, record.occurrencesOf(phase) > 0)));
		}

		int taken = record.getDamageTaken();
		line.append(taken > 0 ? taken + "/" + record.getHitsTaken() : "-");

		if (record.getOutcome() != DelveOutcome.KILLED)
		{
			line.append("  [").append(record.getOutcome()).append(']');
		}

		return line.toString();
	}

	/**
	 * Time plus its delta, padded so columns line up.
	 *
	 * A phase the boss never reached shows only the placeholder. Printing "0:00.0" there would
	 * read as an extraordinarily fast phase rather than an absent one, and any delta against it
	 * would be meaningless -- there is nothing to compare.
	 */
	private static String cell(int ticks, int mean, boolean occurred)
	{
		if (!occurred)
		{
			return NO_BASELINE;
		}

		if (mean < 0)
		{
			return String.format("%s (%5s)", time(ticks), NO_BASELINE);
		}

		double seconds = (ticks - mean) * TICK_SECONDS;
		return String.format("%s (%+5.1f)", time(ticks), seconds);
	}

	/** Same numbers, positional and coloured, for the game chat. */
	public static String toChatMessage(DelveRecord record, List<DelveRecord> history)
	{
		Averages baseline = baselineFor(record, history);
		int total = totalTicks(record);
		int meanTotal = baseline == null ? -1 : baseline.total;

		ChatMessageBuilder builder = new ChatMessageBuilder()
			.append(HEADLINE, "Delve " + record.getLevel() + "  ")
			.append(HEADLINE, time(total));

		appendDelta(builder, total, meanTotal);

		for (DelvePhase phase : ORDER)
		{
			builder.append(NEUTRAL, " | ");

			// Never reached, so there is no duration to report and nothing to compare it to.
			if (record.occurrencesOf(phase) == 0)
			{
				builder.append(NEUTRAL, NO_BASELINE);
				continue;
			}

			int ticks = record.ticksIn(phase);
			builder.append(NEUTRAL, time(ticks));
			appendDelta(builder, ticks, baseline == null ? -1 : baseline.phase.getOrDefault(phase, -1));
		}

		int taken = record.getDamageTaken();
		if (taken > 0)
		{
			builder.append(NEUTRAL, "  dmg ")
				.append(SLOWER, taken + "/" + record.getHitsTaken());
		}

		return builder.build();
	}

	/**
	 * Shown when there is no baseline yet, which is only ever the first delve of a run.
	 *
	 * A placeholder rather than an omission: the chat line is positional and unlabelled, so a
	 * line with missing fields would be a different shape from every other and would read as a
	 * bug. It also keeps "no baseline" distinct from "exactly average", which "+0.0" would not.
	 */
	private static final String NO_BASELINE = "-/-";

	private static void appendDelta(ChatMessageBuilder builder, int ticks, int mean)
	{
		if (mean < 0)
		{
			builder.append(NEUTRAL, " (" + NO_BASELINE + ")");
			return;
		}

		int difference = ticks - mean;
		Color color = difference < 0 ? FASTER : difference > 0 ? SLOWER : NEUTRAL;
		builder.append(color, " (" + signedSeconds(difference) + ")");
	}

	private static String delta(int ticks, int mean)
	{
		return mean < 0 ? " (" + NO_BASELINE + ")" : " (" + signedSeconds(ticks - mean) + ")";
	}

	private static String signedSeconds(int deltaTicks)
	{
		double seconds = deltaTicks * TICK_SECONDS;
		return String.format("%s%.1f", seconds >= 0 ? "+" : "", seconds);
	}

	public static String time(int ticks)
	{
		double seconds = ticks * TICK_SECONDS;
		return String.format("%d:%04.1f", (int) (seconds / 60), seconds % 60);
	}

	private static final class Averages
	{
		private int total;
		private final Map<DelvePhase, Integer> phase = new EnumMap<>(DelvePhase.class);

		/** Occurrences, so the mean is per occurrence rather than per delve. */
		private final Map<DelvePhase, Integer> phaseCount = new EnumMap<>(DelvePhase.class);
	}
}
