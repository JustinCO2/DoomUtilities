package com.doomutilities.stats;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * The canonical record of every delve, as newline-delimited JSON.
 *
 * One file per run rather than per session, because a session routinely holds several runs and the
 * panel's central act is picking one. Listing runs is then listing files, and loading one is
 * reading a single file instead of scanning and filtering everything ever recorded.
 *
 * NDJSON rather than a single JSON document for the same reason the CSVs were appended: a line is
 * complete the moment it is flushed, so a crash or the six-hour logout costs at most the delve in
 * progress. A JSON array would need its closing bracket to be readable at all.
 */
@Slf4j
@Singleton
public class DelveStore
{
	private static final String PREFIX = "run-";
	private static final String SUFFIX = ".ndjson";

	private final PlayerDirectory playerDirectory;
	private final Gson gson;

	@Inject
	DelveStore(PlayerDirectory playerDirectory, Gson gson)
	{
		this.playerDirectory = playerDirectory;
		this.gson = gson;
	}

	public void append(DelveRecord record)
	{
		String runId = record.getRunId();
		if (runId == null || runId.isEmpty())
		{
			// Without a run identity the row could never be attached to anything, which is the
			// exact failure the CSVs had. Dropping it is better than writing an orphan.
			log.debug("Delve had no run id; not stored");
			return;
		}

		try
		{
			Path target = playerDirectory.dir().resolve(PREFIX + runId + SUFFIX);
			String line = gson.toJson(StoredDelve.from(record)) + "\n";
			Files.write(target, line.getBytes(StandardCharsets.UTF_8),
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
		catch (IOException e)
		{
			log.warn("Could not store delve", e);
		}
	}

	/**
	 * Every recorded run, newest first, each holding its delves in the order they were played.
	 *
	 * Read from disk on demand rather than cached: runs only change when a delve completes, the
	 * volume is small, and a stale cache behind a panel the player just refreshed is worse than
	 * re-reading a few hundred lines.
	 */
	public List<StoredRun> readRuns()
	{
		Path dir = playerDirectory.existingDir();
		if (dir == null)
		{
			return new ArrayList<>();
		}

		Map<String, StoredRun> runs = new LinkedHashMap<>();

		try (Stream<Path> files = Files.list(dir))
		{
			List<Path> candidates = new ArrayList<>();
			files.filter(path -> path.getFileName().toString().startsWith(PREFIX)
					&& path.getFileName().toString().endsWith(SUFFIX))
				.forEach(candidates::add);

			for (Path file : candidates)
			{
				readInto(file, runs);
			}
		}
		catch (IOException e)
		{
			log.warn("Could not list stored runs", e);
			return new ArrayList<>();
		}

		List<StoredRun> out = new ArrayList<>(runs.values());
		// Newest first: the run a player wants is almost always the one just played.
		out.sort(Comparator.comparing(StoredRun::getRunId).reversed());
		return out;
	}

	private void readInto(Path file, Map<String, StoredRun> runs)
	{
		List<String> lines;
		try
		{
			lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			log.warn("Could not read {}", file.getFileName(), e);
			return;
		}

		for (String line : lines)
		{
			if (line.trim().isEmpty())
			{
				continue;
			}

			try
			{
				StoredDelve delve = gson.fromJson(line, StoredDelve.class);
				if (delve == null || delve.getRunId() == null || delve.getRunId().isEmpty())
				{
					continue;
				}
				runs.computeIfAbsent(delve.getRunId(), StoredRun::new).add(delve);
			}
			catch (JsonSyntaxException e)
			{
				// A half-written final line is expected after a hard crash. Skipping it keeps the
				// rest of the run readable, which is the whole point of line-delimited storage.
				log.debug("Skipping unparseable delve line in {}", file.getFileName());
			}
		}
	}
}
