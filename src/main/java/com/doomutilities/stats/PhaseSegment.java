package com.doomutilities.stats;

import lombok.Getter;
import lombok.Setter;

/** One occurrence of one phase. A delve holds a list of these, in the order observed. */
@Getter
public class PhaseSegment
{
	private final DelvePhase phase;
	private final int startTick;

	@Setter
	private int endTick = -1;

	PhaseSegment(DelvePhase phase, int startTick)
	{
		this.phase = phase;
		this.startTick = startTick;
	}

	public boolean isOpen()
	{
		return endTick < 0;
	}

	/** Length in ticks, or 0 while still open. */
	public int getTicks()
	{
		return isOpen() ? 0 : Math.max(0, endTick - startTick);
	}
}
