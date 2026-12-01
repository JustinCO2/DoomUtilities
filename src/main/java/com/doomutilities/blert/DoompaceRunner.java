package com.doomutilities.blert;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the doom-pace analyser over the local Blert store, so it writes the summaries the panel
 * reads into {@code <store>/summaries}.
 *
 * doom-pace is a Python package (github.com/JustinCO2/doom-pace). Keeping the analysis there
 * means it is written once, not twice in Java and Python.
 */
public class DoompaceRunner
{
	private static final long TIMEOUT_MINUTES = 15;

	private final String python;
	private final Path doompaceDir;

	/**
	 * @param python      python executable, e.g. "python", "python3" or "py"
	 * @param doompaceDir the folder doom-pace was cloned into (holds the "doompace" package)
	 */
	public DoompaceRunner(String python, Path doompaceDir)
	{
		this.python = python;
		this.doompaceDir = doompaceDir;
	}

	public boolean isConfigured()
	{
		return doompaceDir != null && Files.isDirectory(doompaceDir.resolve("doompace"));
	}

	List<String> command(Path store, String player)
	{
		List<String> cmd = new ArrayList<>();
		cmd.add(python);
		cmd.add("-m");
		cmd.add("doompace");
		cmd.add("--cache");
		cmd.add(store.toAbsolutePath().toString());
		cmd.add("export");
		cmd.add("--player");
		cmd.add(player);
		return cmd;
	}

	/**
	 * Runs the export and waits for it. Output goes to {@code <store>/doompace.log}.
	 *
	 * @return the process exit code
	 */
	public int export(Path store, String player) throws IOException, InterruptedException
	{
		Files.createDirectories(store);
		Path log = store.resolve("doompace.log");
		ProcessBuilder pb = new ProcessBuilder(command(store, player))
			.directory(doompaceDir.toFile())
			.redirectErrorStream(true)
			.redirectOutput(log.toFile());
		pb.environment().put("PYTHONPATH", doompaceDir.toAbsolutePath().toString());
		Process p = pb.start();
		if (!p.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES))
		{
			p.destroyForcibly();
			throw new IOException("doom-pace took longer than " + TIMEOUT_MINUTES + " minutes");
		}
		return p.exitValue();
	}
}
