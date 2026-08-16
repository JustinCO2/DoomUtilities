package com.doomutilities.stats;

/**
 * Ticks to readable time.
 *
 * Ticks stay the source of truth everywhere and are only formatted at the edge, because a tick is
 * exactly 600ms and averaging formatted strings loses precision.
 */
public final class TickFormat
{
	public static final double TICK_SECONDS = 0.6;

	private TickFormat()
	{
	}

	/** m:ss.f -- how a single delve reads. */
	public static String mmss(double ticks)
	{
		double seconds = ticks * TICK_SECONDS;
		return String.format("%d:%04.1f", (int) (seconds / 60), seconds % 60);
	}

	/** h:mm:ss -- how a whole run reads. */
	public static String hms(double ticks)
	{
		int seconds = (int) Math.round(ticks * TICK_SECONDS);
		return String.format("%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
	}

	/** A signed difference in seconds, always carrying its sign so it reads as a delta. */
	public static String delta(double ticks)
	{
		double seconds = ticks * TICK_SECONDS;
		return String.format("%s%.1f", seconds >= 0 ? "+" : "", seconds);
	}
}
