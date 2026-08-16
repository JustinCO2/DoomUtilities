package com.doomutilities.stats;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

/**
 * Appends one CSV row per delve, plus a summary block on request.
 *
 * Ticks are the source of truth; readable times are derived at write time, since a tick is
 * exactly 600ms and averaging formatted strings loses precision.
 */
@Slf4j
@Singleton
public class DelveStatsWriter
{
	private static final DateTimeFormatter FILE_STAMP =
		DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	private static final double TICK_SECONDS = 0.6;

	private static final DelvePhase[] PHASES = DelvePhase.values();
	private static final DamageSource[] SOURCES = DamageSource.values();

	private final PlayerDirectory playerDirectory;

	@Getter
	private Path file;

	private boolean headerWritten;
	private boolean splitHeaderWritten;

	@Inject
	DelveStatsWriter(PlayerDirectory playerDirectory)
	{
		this.playerDirectory = playerDirectory;
	}

	public void startNewFile()
	{
		file = null;
		headerWritten = false;
		splitHeaderWritten = false;
	}

	private Path ensureFile() throws IOException
	{
		if (file != null)
		{
			return file;
		}

		file = playerDirectory.dir()
			.resolve("delves-" + LocalDateTime.now().format(FILE_STAMP) + ".csv");
		return file;
	}

	/** Human-readable split row, aligned under a header written once at the top of the file. */
	public void appendSplit(DelveRecord record, List<DelveRecord> history)
	{
		StringBuilder out = new StringBuilder();
		if (!splitHeaderWritten)
		{
			out.append(SplitFormatter.fileHeader()).append('\n');
			splitHeaderWritten = true;
		}
		out.append(SplitFormatter.toFileLine(record, history)).append('\n');
		appendTo(sibling("splits", ".txt"), out.toString());
	}

	/**
	 * One row per hitsplat taken. Kept separate from the per-delve CSV because it is a different
	 * grain -- collapsing it into the delve row is what loses "how often".
	 */
	public void appendDamage(DelveRecord record)
	{
		StringBuilder out = new StringBuilder();
		Path target = sibling("damage", ".csv");

		if (!Files.exists(target))
		{
			out.append("delve,tick,phase,source,amount,hitsplat_type\n");
		}

		for (DamageInstance instance : record.getDamageInstances())
		{
			out.append(instance.getDelveLevel())
				.append(',').append(instance.getTick())
				.append(',').append(instance.getPhase().getColumn())
				.append(',').append(instance.getSource().getColumn())
				.append(',').append(instance.getAmount())
				.append(',').append(instance.getHitsplatType())
				.append('\n');
		}

		if (out.length() > 0)
		{
			appendTo(target, out.toString());
		}
	}

	/** A file beside the delve CSV, sharing its timestamp so a run's files group together. */
	private Path sibling(String prefix, String extension)
	{
		try
		{
			Path csv = ensureFile();
			String stamp = csv.getFileName().toString()
				.replace("delves-", "").replace(".csv", "");
			return csv.getParent().resolve(prefix + "-" + stamp + extension);
		}
		catch (IOException e)
		{
			return null;
		}
	}

	private void appendTo(Path target, String contents)
	{
		if (target == null)
		{
			return;
		}

		try
		{
			Files.write(target, contents.getBytes(StandardCharsets.UTF_8),
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
		catch (IOException e)
		{
			log.warn("Could not write {}", target.getFileName(), e);
		}
	}

	public void append(DelveRecord record)
	{
		try
		{
			Path target = ensureFile();

			StringBuilder out = new StringBuilder();
			if (!headerWritten)
			{
				out.append(header()).append('\n');
				headerWritten = true;
			}
			out.append(row(record)).append('\n');

			Files.write(target, out.toString().getBytes(StandardCharsets.UTF_8),
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
		catch (IOException e)
		{
			log.warn("Could not write delve stats", e);
		}
	}

	private String header()
	{
		StringBuilder head = new StringBuilder(
			"delve,outcome,reported_duration,reported_delta_ticks,"
				+ "fight_ticks,fight_time,total_ticks,total_time");

		for (DelvePhase phase : PHASES)
		{
			head.append(',').append(phase.getColumn()).append("_ticks");
			head.append(',').append(phase.getColumn()).append("_n");
		}

		head.append(",dmg_taken,hits_taken");
		for (DamageSource source : SOURCES)
		{
			// Amount and count together: 56 damage from one hit is a different problem to
			// 56 from four, and the sum alone cannot tell them apart.
			head.append(",dmg_").append(source.getColumn());
			head.append(",hits_").append(source.getColumn());
			head.append(",max_").append(source.getColumn());
		}
		return head.toString();
	}

	private String row(DelveRecord record)
	{
		int totalTicks = record.getEndTick() >= 0
			? record.getEndTick() - record.getStartTick()
			: record.getFightTicks();

		StringBuilder row = new StringBuilder();
		row.append(record.getLevel())
			.append(',').append(record.getOutcome())
			.append(',').append(record.getReportedDuration())
			.append(',').append(record.getReportedDeltaTicks())
			.append(',').append(record.getFightTicks())
			.append(',').append(time(record.getFightTicks()))
			.append(',').append(totalTicks)
			.append(',').append(time(totalTicks));

		for (DelvePhase phase : PHASES)
		{
			row.append(',').append(record.ticksIn(phase));
			row.append(',').append(record.occurrencesOf(phase));
		}

		row.append(',').append(record.getDamageTaken());
		row.append(',').append(record.getHitsTaken());
		for (DamageSource source : SOURCES)
		{
			row.append(',').append(record.damageFrom(source));
			row.append(',').append(record.hitsFrom(source));
			row.append(',').append(record.maxHitFrom(source));
		}
		return row.toString();
	}

	/** Context for hits we could not classify, so the unknown sources can be identified later. */
	public void appendUnknownDamage(List<String> reports)
	{
		if (reports.isEmpty())
		{
			return;
		}

		StringBuilder out = new StringBuilder();
		for (String report : reports)
		{
			out.append(report).append("\n\n");
		}
		appendTo(sibling("unknown-damage", ".txt"), out.toString());
	}

	/**
	 * Averages across successful kills only -- a death or an abandon is not a pace sample.
	 *
	 * Written to its own file and rewritten in full each time rather than appended to the CSV.
	 * Appending only on shutdown meant a crash, a kill, or the six-hour logout lost the summary
	 * entirely -- which is exactly when a long run most needs it.
	 */
	public void writeSummary(List<DelveRecord> records)
	{
		int kills = 0;
		int totalTicks = 0;
		int best = Integer.MAX_VALUE;
		int[] phaseTicks = new int[PHASES.length];
		int[] phaseCounts = new int[PHASES.length];

		List<Integer> totalTicksSamples = new ArrayList<>();
		Map<DelvePhase, List<Integer>> phaseTicksSamples = new EnumMap<>(DelvePhase.class);
		for (DelvePhase phase : PHASES)
		{
			phaseTicksSamples.put(phase, new ArrayList<>());
		}

		for (DelveRecord record : records)
		{
			if (record.getOutcome() != DelveOutcome.KILLED)
			{
				continue;
			}

			kills++;
			// Total, not fight: downtime is a real and controllable cost, and over six hours it
			// is a large share of the run. Averaging fight time alone would flatter a slow reset.
			int total = SplitFormatter.totalTicks(record);
			totalTicks += total;
			best = Math.min(best, total);
			totalTicksSamples.add(total);

			for (int i = 0; i < PHASES.length; i++)
			{
				// A phase that did not happen contributes neither time nor a sample: the mean and
				// median both answer "when I get there, how long does it take", not "how long
				// does it take across delves, treating skipped ones as instant".
				int occurrences = record.occurrencesOf(PHASES[i]);
				if (occurrences > 0)
				{
					phaseTicks[i] += record.ticksIn(PHASES[i]);
					phaseCounts[i] += occurrences;
					phaseTicksSamples.get(PHASES[i]).add(record.ticksIn(PHASES[i]));
				}
			}
		}

		if (kills == 0)
		{
			return;
		}

		StringBuilder out = new StringBuilder();
		out.append("Doom Utilities - run summary\n");
		out.append("completed delves : ").append(kills).append('\n');
		out.append("best total       : ").append(time(best)).append('\n');

		out.append(String.format("%n  %-14s %-16s %-16s %s%n", "phase", "mean", "median", "n"));
		out.append(String.format("  %-14s %-16s %-16s %d%n",
			"total", time(totalTicks / (double) kills), time(median(totalTicksSamples)), kills));
		for (int i = 0; i < PHASES.length; i++)
		{
			List<Integer> samples = phaseTicksSamples.get(PHASES[i]);
			if (samples.isEmpty())
			{
				out.append(String.format("  %-14s %-16s %-16s %d%n",
					PHASES[i].getColumn(), "-", "-", 0));
				continue;
			}
			out.append(String.format("  %-14s %-16s %-16s %d%n",
				PHASES[i].getColumn(),
				time(phaseTicks[i] / (double) phaseCounts[i]),
				time(median(samples)),
				phaseCounts[i]));
		}

		appendPerDelveSection(out, records, kills, totalTicks, phaseTicks, phaseCounts);
		appendThreeTickSection(out, records);
		appendDamageSection(out, records);

		Path target = sibling("summary", ".txt");
		if (target == null)
		{
			return;
		}

		try
		{
			// Truncating rewrite, so the file is always the current state of the run.
			Files.write(target, out.toString().getBytes(StandardCharsets.UTF_8),
				StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
		}
		catch (IOException e)
		{
			log.warn("Could not write delve summary", e);
		}
	}

	/**
	 * Every delve against the run's FINAL averages.
	 *
	 * The splits file compares each delve to the running average, which is right while playing --
	 * you cannot know the future mid-run. But it makes early delves meaningless to read back: the
	 * second delve of a run is measured against a sample of one. For combing through afterwards
	 * the whole-run mean is the honest baseline, and this is the only place that knows it.
	 */
	private void appendPerDelveSection(StringBuilder out, List<DelveRecord> records,
		int kills, int totalTicks, int[] phaseTicks, int[] phaseCounts)
	{
		if (kills == 0)
		{
			return;
		}

		int meanTotal = totalTicks / kills;

		out.append("\ndelve by delve, vs this run's average\n");
		out.append(String.format("  %-6s %-16s", "delve", "total"));
		for (DelvePhase phase : PHASES)
		{
			out.append(String.format("%-16s", phase.getColumn()));
		}
		out.append('\n');

		for (DelveRecord record : records)
		{
			if (record.getOutcome() != DelveOutcome.KILLED)
			{
				continue;
			}

			out.append(String.format("  %-6d %-16s", record.getLevel(),
				cell(SplitFormatter.totalTicks(record), meanTotal)));

			for (int i = 0; i < PHASES.length; i++)
			{
				// A phase the boss never reached is absent, not zero-length. Showing 0:00.0 would
				// read as an impossibly fast phase and its delta would be meaningless.
				if (record.occurrencesOf(PHASES[i]) == 0)
				{
					out.append(String.format("%-16s", "-/-"));
					continue;
				}

				// Mean per occurrence, matching how the averages above are computed, so a phase
				// that only happened in half the delves is not compared against a diluted figure.
				int mean = phaseCounts[i] == 0 ? 0 : phaseTicks[i] / phaseCounts[i];
				out.append(String.format("%-16s", cell(record.ticksIn(PHASES[i]), mean)));
			}
			out.append('\n');
		}
	}

	private static String cell(int ticks, int mean)
	{
		double delta = (ticks - mean) * TICK_SECONDS;
		return String.format("%s (%s%.1f)", time(ticks), delta >= 0 ? "+" : "", delta);
	}

	/**
	 * 3t bow execution, overall and then delve by delve.
	 *
	 * Reported against a 5 tick baseline, so "saved" is the real time gained over shooting the
	 * bow unassisted. Attempts that never produced a follow-up bow shot inside the window are not
	 * counted at all -- those are blowpipe uses for other reasons, not failed 3t attempts.
	 */
	private void appendThreeTickSection(StringBuilder out, List<DelveRecord> records)
	{
		int attempts = 0;
		int success = 0;
		int mistimed = 0;
		int saved = 0;

		for (DelveRecord record : records)
		{
			attempts += record.getThreeTickAttempts().size();
			success += record.getThreeTickSuccesses();
			mistimed += record.getThreeTickMistimed();
			saved += record.getTicksSaved();
		}

		if (attempts == 0)
		{
			return;
		}

		out.append("\n3t bow\n");
		out.append(String.format("  attempts     %4d%n", attempts));
		out.append(String.format("  successful   %4d   (%d%%)%n",
			success, Math.round(100.0 * success / attempts)));
		out.append(String.format("  mistimed     %4d%n", mistimed));
		out.append(String.format("  ticks saved  %4d   (%.1fs)%n", saved, saved * TICK_SECONDS));

		// Potential is what a flawless run would have banked, so the gap is the cost of misses.
		// Computed per bow, since a perfect tbow 3t banks two ticks and a scorching bow only one.
		int potential = 0;
		for (DelveRecord record : records)
		{
			for (ThreeTickAttempt attempt : record.getThreeTickAttempts())
			{
				potential += attempt.getWeapon().getBaseSpeed() - ThreeTickConstants.TARGET_GAP;
			}
		}
		out.append(String.format("  lost to misses %2d   (%.1fs)%n",
			potential - saved, (potential - saved) * TICK_SECONDS));

		out.append(String.format("%n  %-11s %-10s %-5s %-10s %s%n",
			"bow", "attempts", "3t", "mistimed", "saved"));
		for (ThreeTickWeapon weapon : ThreeTickWeapon.values())
		{
			int n = 0;
			int good = 0;
			int miss = 0;
			int gained = 0;
			for (DelveRecord record : records)
			{
				for (ThreeTickAttempt attempt : record.getThreeTickAttempts())
				{
					if (attempt.getWeapon() != weapon)
					{
						continue;
					}
					n++;
					gained += attempt.getTicksSaved();
					if (attempt.isSuccess())
					{
						good++;
					}
					else if (attempt.isMistimed())
					{
						miss++;
					}
				}
			}
			if (n > 0)
			{
				out.append(String.format("  %-11s %-10d %-5d %-10d %d%n",
					weapon.getLabel() + " (" + weapon.getBaseSpeed() + "t)", n, good, miss, gained));
			}
		}

		out.append(String.format("%n  %-7s %-10s %-5s %-10s %s%n",
			"delve", "attempts", "3t", "mistimed", "saved"));

		for (DelveRecord record : records)
		{
			int n = record.getThreeTickAttempts().size();
			if (n == 0)
			{
				continue;
			}
			out.append(String.format("  %-7d %-10d %-5d %-10d %d%n",
				record.getLevel(), n, record.getThreeTickSuccesses(),
				record.getThreeTickMistimed(), record.getTicksSaved()));
		}

		// Per-attempt detail, so a suspicious call can be matched against footage rather than
		// argued about from aggregates.
		out.append(String.format("%n  every attempt, chronological%n"));
		out.append(String.format("  %-8s %-7s %-13s %-5s %-9s %s%n",
			"tick", "delve", "opener", "gap", "saved", "verdict"));

		for (DelveRecord record : records)
		{
			for (ThreeTickAttempt attempt : record.getThreeTickAttempts())
			{
				String verdict = attempt.isSuccess() ? "3t"
					: attempt.isMistimed() ? "mistimed" : "no gain";
				out.append(String.format("  %-8d %-7d %-13s %-5d %-9d %s%n",
					attempt.getTick(), attempt.getDelveLevel(),
					attempt.getWeapon().getLabel(), attempt.getGapTicks(),
					attempt.getTicksSaved(), verdict));
			}
		}
	}

	/**
	 * Every hit taken this run, in the order it happened.
	 *
	 * Includes damage from delves that ended in death -- those are excluded from the *timing*
	 * stats because their segments are partial, but what killed you is the most useful thing
	 * about a failed delve and there is nothing misleading about a hit's amount.
	 */
	private void appendDamageSection(StringBuilder out, List<DelveRecord> records)
	{
		List<DamageInstance> all = new ArrayList<>();
		for (DelveRecord record : records)
		{
			all.addAll(record.getDamageInstances());
		}

		if (all.isEmpty())
		{
			out.append("\nno damage taken this run\n");
			return;
		}

		all.sort(Comparator.comparingInt(DamageInstance::getTick));

		// Per delve, not per hit: "how much do I take in a typical delve" is a different question
		// from "how big is a typical hit", and the per-source table below already answers the
		// latter. Every delve counts, including deaths and zero-damage ones -- a clean delve is a
		// real data point, not a gap.
		List<Integer> takenPerDelve = new ArrayList<>();
		for (DelveRecord record : records)
		{
			takenPerDelve.add(record.getDamageTaken());
		}
		double meanTaken = takenPerDelve.stream().mapToInt(Integer::intValue).average().orElse(0);
		out.append(String.format("%ndamage taken per delve   mean %.1f   median %.1f   (n=%d)%n",
			meanTaken, median(takenPerDelve), takenPerDelve.size()));

		// Rollup by source: this is the "where am I taking damage, and how often" view.
		out.append("\ndamage by source\n");
		for (DamageSource source : SOURCES)
		{
			int total = 0;
			int hits = 0;
			int max = 0;
			for (DamageInstance instance : all)
			{
				if (instance.getSource() == source)
				{
					total += instance.getAmount();
					hits++;
					max = Math.max(max, instance.getAmount());
				}
			}
			if (hits > 0)
			{
				out.append(String.format("  %-14s %4d over %2d hit%s (max %d)%s%n",
					source.getColumn(), total, hits, hits == 1 ? "" : "s", max,
					source.countsAgainstPlayer() ? "" : "   [excluded from totals]"));
			}
		}

		out.append("\ndamage taken, chronological\n");
		out.append(String.format("  %-6s %-8s %-13s %-14s %s%n",
			"delve", "tick", "phase", "source", "amount"));

		for (DamageInstance instance : all)
		{
			out.append(String.format("  %-6d %-8d %-13s %-14s %d%s%n",
				instance.getDelveLevel(),
				instance.getTick(),
				instance.getPhase().getColumn(),
				instance.getSource().getColumn(),
				instance.getAmount(),
				instance.getSource().countsAgainstPlayer() ? "" : "  *"));
		}
	}

	private static String time(int ticks)
	{
		return time((double) ticks);
	}

	private static String time(double ticks)
	{
		double seconds = ticks * TICK_SECONDS;
		return String.format("%d:%05.2f", (int) (seconds / 60), seconds % 60);
	}

	/** Middle value of a list of tick counts. The average of the two middles on an even count. */
	private static double median(List<Integer> values)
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
