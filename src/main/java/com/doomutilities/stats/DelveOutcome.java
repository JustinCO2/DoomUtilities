package com.doomutilities.stats;

/**
 * How a delve ended.
 *
 * A delve that did not end in a kill must never be averaged in with kills -- and its recovery
 * time must not be counted as downtime.
 */
public enum DelveOutcome
{
	IN_PROGRESS,
	KILLED,
	PLAYER_DIED,
	ABANDONED
}
