package com.doomutilities.blert;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Downloads Doom runs from Blert's public API into a local folder.
 *
 * The folder layout matches the doom-pace analyser's cache exactly, so both tools read the same
 * files and each delve is downloaded once:
 *
 * <pre>
 *   challenges/&lt;uuid&gt;.json          the run (only once it has finished)
 *   events/&lt;uuid&gt;/&lt;delve&gt;.json      every event of one delve
 * </pre>
 *
 * Plain Java with no RuneLite dependency, so it can be tested and reused outside the client.
 * All methods block, so call them off the client thread.
 */
public class BlertSync
{
	public static final int CHALLENGE_MOKHAIOTL = 6;
	public static final int STATUS_IN_PROGRESS = 0;
	public static final int FIRST_DEEP_DELVE = 9;

	private static final String USER_AGENT = "doom-utilities (RuneLite plugin)";
	private static final int PAGE_SIZE = 100;

	private final Path store;
	private final String baseUrl;
	private final Gson gson;
	private final HttpClient http;
	private final long minIntervalMillis;
	private long lastRequest;

	public BlertSync(Path store, String baseUrl, Gson gson, long minIntervalMillis)
	{
		this.store = store;
		this.baseUrl = baseUrl.replaceAll("/+$", "");
		this.gson = gson;
		this.minIntervalMillis = minIntervalMillis;
		this.http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(20))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	}

	/** What one sync did. */
	public static final class Result
	{
		public int runsSeen;
		public int runsNew;
		public int delvesDownloaded;
		public int runsInProgress;

		@Override
		public String toString()
		{
			return runsNew + " new runs, " + delvesDownloaded + " delves downloaded"
				+ (runsInProgress > 0 ? ", " + runsInProgress + " still in progress" : "");
		}
	}

	/**
	 * Downloads every finished run, newest first, that reached {@code minDelve}.
	 *
	 * @param party     a username to limit the search to, or null for everyone
	 * @param minDelve  deepest delve the run must have completed
	 * @param maxRuns   stop after this many runs
	 * @param stopAtKnown stop paging once a whole page is already downloaded (incremental sync)
	 */
	public Result sync(String party, int minDelve, int maxRuns, boolean stopAtKnown)
		throws IOException, InterruptedException
	{
		Result result = new Result();
		Long cursor = null;
		List<String> seen = new ArrayList<>();
		while (seen.size() < maxRuns)
		{
			JsonArray page = search(party, minDelve, cursor);
			if (page == null || page.size() == 0)
			{
				break;
			}
			boolean anyNew = false;
			Long last = null;
			for (JsonElement el : page)
			{
				JsonObject ov = el.getAsJsonObject();
				String uuid = ov.get("uuid").getAsString();
				if (seen.contains(uuid))
				{
					continue;
				}
				seen.add(uuid);
				result.runsSeen++;
				last = epochMillis(ov.get("startTime"));

				boolean known = Files.exists(challengePath(uuid));
				int got = downloadRun(uuid);
				if (got < 0)
				{
					result.runsInProgress++;
				}
				else
				{
					result.delvesDownloaded += got;
					if (!known)
					{
						result.runsNew++;
						anyNew = true;
					}
				}
				if (seen.size() >= maxRuns)
				{
					break;
				}
			}
			if ((stopAtKnown && !anyNew) || last == null || page.size() < PAGE_SIZE)
			{
				break;
			}
			cursor = last;
		}
		return result;
	}

	/**
	 * Downloads one run's deep delves that are not on disk yet.
	 *
	 * @return delves downloaded, or -1 if the run is still in progress (nothing is saved)
	 */
	public int downloadRun(String uuid) throws IOException, InterruptedException
	{
		Path chPath = challengePath(uuid);
		JsonObject challenge;
		if (Files.exists(chPath))
		{
			challenge = gson.fromJson(Files.readString(chPath), JsonObject.class);
		}
		else
		{
			String body = get("/api/v1/challenges/mokhaiotl/" + uuid, null);
			if (body == null)
			{
				return 0;
			}
			challenge = gson.fromJson(body, JsonObject.class);
			if (challenge.has("status") && challenge.get("status").getAsInt() == STATUS_IN_PROGRESS)
			{
				return -1;
			}
		}

		int downloaded = 0;
		for (int delve : delves(challenge))
		{
			if (delve < FIRST_DEEP_DELVE)
			{
				continue;
			}
			Path evPath = store.resolve("events").resolve(uuid).resolve(delve + ".json");
			if (Files.exists(evPath))
			{
				continue;
			}
			Map<String, String> params = new LinkedHashMap<>();
			params.put("delve", Integer.toString(delve));
			String events = get("/api/v1/challenges/mokhaiotl/" + uuid + "/events", params);
			if (events != null)
			{
				writeAtomically(evPath, events);
				downloaded++;
			}
		}

		// Written last, so a half-finished download is retried next time.
		if (!Files.exists(chPath))
		{
			writeAtomically(chPath, gson.toJson(challenge));
		}
		return downloaded;
	}

	public Path challengePath(String uuid)
	{
		return store.resolve("challenges").resolve(uuid + ".json");
	}

	static List<Integer> delves(JsonObject challenge)
	{
		List<Integer> out = new ArrayList<>();
		JsonElement mok = challenge.get("mokhaiotl");
		if (mok == null || !mok.isJsonObject() || !mok.getAsJsonObject().has("delves"))
		{
			return out;
		}
		for (JsonElement d : mok.getAsJsonObject().getAsJsonArray("delves"))
		{
			out.add(d.getAsJsonObject().get("delve").getAsInt());
		}
		return out;
	}

	private JsonArray search(String party, int minDelve, Long after) throws IOException, InterruptedException
	{
		Map<String, String> params = new LinkedHashMap<>();
		params.put("type", Integer.toString(CHALLENGE_MOKHAIOTL));
		params.put("scale", "1");
		params.put("mok.maxCompletedDelve", "ge" + minDelve);
		params.put("sort", "-startTime");
		params.put("limit", Integer.toString(PAGE_SIZE));
		if (party != null && !party.isEmpty())
		{
			params.put("party", party);
		}
		if (after != null)
		{
			params.put("after", Long.toString(after));
		}
		String body = get("/api/v1/challenges", params);
		return body == null ? null : gson.fromJson(body, JsonArray.class);
	}

	static Long epochMillis(JsonElement value)
	{
		if (value == null || value.isJsonNull())
		{
			return null;
		}
		if (value.getAsJsonPrimitive().isNumber())
		{
			return value.getAsLong();
		}
		return Instant.parse(value.getAsString()).toEpochMilli();
	}

	static String query(Map<String, String> params)
	{
		StringJoiner j = new StringJoiner("&");
		for (Map.Entry<String, String> e : params.entrySet())
		{
			j.add(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
				+ URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
		}
		return j.toString();
	}

	private String get(String path, Map<String, String> params) throws IOException, InterruptedException
	{
		String url = baseUrl + path + (params == null || params.isEmpty() ? "" : "?" + query(params));
		for (int attempt = 0; attempt < 4; attempt++)
		{
			long wait = minIntervalMillis - (System.currentTimeMillis() - lastRequest);
			if (wait > 0)
			{
				Thread.sleep(wait);
			}
			HttpRequest req = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(60))
				.header("User-Agent", USER_AGENT)
				.GET()
				.build();
			HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
			lastRequest = System.currentTimeMillis();
			int code = resp.statusCode();
			if (code == 200)
			{
				return resp.body();
			}
			if (code == 404)
			{
				return null;
			}
			if (code == 429 || code >= 500)
			{
				Thread.sleep(2000L << attempt);
				continue;
			}
			throw new IOException("Blert returned " + code + " for " + url);
		}
		throw new IOException("Giving up on " + url);
	}

	private static void writeAtomically(Path path, String content) throws IOException
	{
		Files.createDirectories(path.getParent());
		Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
		Files.writeString(tmp, content);
		Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
