package com.doomutilities;

import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.util.Text;

/**
 * Hides the black fade-to-transparent overlay the game plays on a region/instance transition --
 * including the descent between delves -- by neutering the client script that drives it.
 *
 * The mechanism and the script id/argument indices are lifted from Tombs of Amascut's
 * {@code FadeDisabler} (https://github.com/LlemonDuck/tombs-of-amascut), which hides the same
 * overlay between raid rooms. {@code [clientscript,fade_overlay]} (id 948) is a generic engine
 * script with no ToA-specific logic -- it just animates a widget's colour and transparency over
 * a duration -- so the same hook applies here unchanged.
 *
 * <p>Purely visual. The overlay is a rendered rectangle with no bearing on the loading it
 * accompanies, so this changes nothing about tick timing -- downtime in the delve stats is
 * identical whether this is on or off. It only removes the flash to black.
 *
 * <h2>Why this is not gated on {@link DoomData#DELVE_REGION_ID} alone</h2>
 * That constant is borrowed from Deep Delve Pacer, where it is named {@code DEEP_DELVE_REGION_ID}
 * for a reason: it was only ever confirmed for delve 9+. Logged data shows it is in fact entered
 * earlier than that, but not from delve 1 -- {@link com.doomutilities.DiscoveryLogger}'s
 * region-gated TICK heartbeat is absent for delves 1-5 and begins exactly at delve 6, identically
 * in two independent runs. So gating purely on that region, as an earlier version of this class
 * did, left the first five delves of every run with the fade untouched. Rather than hardcode a
 * second, unverified region id for the early game, this instead arms on the "Delve level: N" chat
 * message itself -- the one signal that is present at every transition regardless of area -- and
 * stays armed for a short window around it. The region check is kept as a belt-and-braces second
 * trigger for delve 6+, where it is already proven reliable.
 */
@Slf4j
@Singleton
class FadeTransitionHider
{
	private static final int FADE_OVERLAY_SCRIPT_ID = 948;

	/** Argument indices within the script call, found empirically by the ToA plugin author. */
	private static final int ARG_TRANSPARENCY = 4;
	private static final int ARG_DURATION = 5;

	/** Matches both "Delve level: N" (start) and "Delve level: N duration: ..." (complete). */
	private static final Pattern DELVE_MESSAGE = Pattern.compile("^Delve level: \\d+");

	/** How long the hider stays armed after a delve message, independent of region. */
	private static final int TRANSITION_WINDOW_TICKS = 20;

	private final Client client;

	private int windowUntilTick = -1;

	@Inject
	FadeTransitionHider(Client client)
	{
		this.client = client;
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		String message = Text.removeTags(event.getMessage());
		if (DELVE_MESSAGE.matcher(message).find())
		{
			windowUntilTick = client.getTickCount() + TRANSITION_WINDOW_TICKS;
		}
	}

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event)
	{
		if (event.getScriptId() != FADE_OVERLAY_SCRIPT_ID)
		{
			return;
		}

		if (!inDelveRegion() && client.getTickCount() > windowUntilTick)
		{
			return;
		}

		Object[] args = event.getScriptEvent().getArguments();
		args[ARG_TRANSPARENCY] = 255; // fully see-through, instead of opaque black
		args[ARG_DURATION] = 0; // instant, instead of animated

		log.debug("Doom Utilities: suppressed fade transition at tick {}", client.getTickCount());
	}

	/** Reliable for delve 6+; see the class doc for why it is not relied on alone. */
	private boolean inDelveRegion()
	{
		int[] regions = client.getTopLevelWorldView().getMapRegions();
		if (regions == null)
		{
			return false;
		}
		for (int region : regions)
		{
			if (region == DoomData.DELVE_REGION_ID)
			{
				return true;
			}
		}
		return false;
	}
}
