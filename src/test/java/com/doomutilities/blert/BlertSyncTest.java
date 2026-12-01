package com.doomutilities.blert;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Runs BlertSync against a fake Blert API on localhost. */
public class BlertSyncTest
{
	private HttpServer server;
	private Path store;
	private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
	private volatile int doneStatus = 1;

	@Before
	public void setUp() throws Exception
	{
		store = Files.createTempDirectory("blert-sync-test");
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange ->
		{
			String uri = exchange.getRequestURI().toString();
			requests.add(uri);
			String body;
			String path = exchange.getRequestURI().getPath();
			if (path.equals("/api/v1/challenges"))
			{
				body = "[{\"uuid\":\"run-done\",\"startTime\":\"2026-11-30T10:00:00.000Z\"},"
					+ "{\"uuid\":\"run-live\",\"startTime\":\"2026-11-30T09:00:00.000Z\"}]";
			}
			else if (path.equals("/api/v1/challenges/mokhaiotl/run-done"))
			{
				body = "{\"uuid\":\"run-done\",\"status\":" + doneStatus + ",\"mokhaiotl\":{\"delves\":["
					+ "{\"delve\":8},{\"delve\":9},{\"delve\":10}]}}";
			}
			else if (path.equals("/api/v1/challenges/mokhaiotl/run-live"))
			{
				body = "{\"uuid\":\"run-live\",\"status\":0,\"mokhaiotl\":{\"delves\":[{\"delve\":9}]}}";
			}
			else if (path.endsWith("/events"))
			{
				body = "[{\"type\":4,\"tick\":0}]";
			}
			else
			{
				exchange.sendResponseHeaders(404, -1);
				exchange.close();
				return;
			}
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, bytes.length);
			try (OutputStream os = exchange.getResponseBody())
			{
				os.write(bytes);
			}
		});
		server.start();
	}

	@After
	public void tearDown()
	{
		server.stop(0);
	}

	private BlertSync sync()
	{
		return new BlertSync(store, "http://127.0.0.1:" + server.getAddress().getPort(), new Gson(), 0);
	}

	@Test
	public void downloadsDeepDelvesOfFinishedRunsOnly() throws Exception
	{
		BlertSync.Result r = sync().sync("Some Name", 9, 100, true);

		assertEquals(2, r.runsSeen);
		assertEquals(1, r.runsNew);
		assertEquals(1, r.runsInProgress);
		assertEquals(2, r.delvesDownloaded);
		assertTrue(Files.exists(store.resolve("challenges/run-done.json")));
		assertTrue(Files.exists(store.resolve("events/run-done/9.json")));
		assertTrue(Files.exists(store.resolve("events/run-done/10.json")));
		assertFalse(Files.exists(store.resolve("events/run-done/8.json")));
		assertFalse(Files.exists(store.resolve("challenges/run-live.json")));

		String search = requests.get(0);
		assertTrue(search, search.contains("type=6"));
		assertTrue(search, search.contains("party=Some+Name"));
		assertTrue(search, search.contains("mok.maxCompletedDelve=ge9"));
	}

	@Test
	public void secondSyncDownloadsNothingNew() throws Exception
	{
		sync().sync("me", 9, 100, true);
		requests.clear();
		BlertSync.Result r = sync().sync("me", 9, 100, true);

		assertEquals(0, r.runsNew);
		assertEquals(0, r.delvesDownloaded);
		assertFalse(requests.stream().anyMatch(u -> u.contains("run-done/events")));
	}

	@Test
	public void parsesTimestamps()
	{
		assertEquals(Long.valueOf(1764496800000L),
			BlertSync.epochMillis(new Gson().toJsonTree("2025-11-30T10:00:00Z")));
		assertEquals(Long.valueOf(5L), BlertSync.epochMillis(new Gson().toJsonTree(5)));
	}
}
