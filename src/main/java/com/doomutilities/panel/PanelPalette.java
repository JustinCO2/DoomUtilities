package com.doomutilities.panel;

import com.doomutilities.stats.DamageCategory;
import com.doomutilities.stats.DelvePhase;
import java.awt.Color;

/**
 * Colours for the panel's charts.
 *
 * Taken from a documented, pre-validated categorical palette rather than picked by eye, and used
 * only in the configurations that palette records as passing:
 *
 * <ul>
 *   <li><b>Phases</b> are a stacked bar, so only adjacent pairs are ever compared. The palette's
 *       first five dark slots pass the adjacent gates in that order, and the phase order here is
 *       fixed to match -- start, shield, burrow, post-burrow, downtime -- so the sequence on screen
 *       is the sequence that was validated.</li>
 *   <li><b>Damage</b> marks are scattered rather than adjacent, so every pair can end up side by
 *       side. Only the palette's first three slots clear the all-pairs floors, which is why marks
 *       are coloured by {@link DamageCategory} -- three meaningful groups -- rather than by
 *       individual source. Colouring nine sources would have needed hues the palette does not
 *       validate for that case.</li>
 * </ul>
 *
 * Two honest caveats. The validator could not be re-run here (no node runtime available), so this
 * relies on the palette's documented results rather than a fresh check. And those results were
 * measured against a #1a1a19 surface, where RuneLite's panel is the slightly lighter #262626 --
 * close, but not identical. Neither is a reason to guess at different colours; both are a reason to
 * re-run the validator against the real surface if the palette is ever changed.
 *
 * Colour is never the only carrier of identity: every chart here is accompanied by a legend or by
 * the same values written out as text.
 */
public final class PanelPalette
{
	/** RuneLite's panel background. Every contrast judgement here is against this. */
	public static final Color SURFACE = new Color(0x26, 0x26, 0x26);

	/** Gap punched between stacked segments so adjacent fills never touch. */
	public static final int SEGMENT_GAP_PX = 2;

	/**
	 * Horizontal margin outside every block, applied once by the view rather than per component.
	 *
	 * Each block setting its own left and right inset is how they drifted apart: the header, the
	 * summary boxes, the delve rows and the history rows each picked a number and none of them
	 * matched. One gutter on the container is the only arrangement that cannot go out of step.
	 */
	public static final int GUTTER = 4;

	/** Padding inside a block, between its edge and its text. Uniform for the same reason. */
	public static final int PAD = 6;

	/** Width of the selection rule down the left of a selectable row. */
	public static final int SELECTION_RULE = 2;

	// Validated dark-mode categorical slots, in their documented order.
	private static final Color SLOT_1_BLUE = new Color(0x39, 0x87, 0xe5);
	private static final Color SLOT_2_ORANGE = new Color(0xd9, 0x59, 0x26);
	private static final Color SLOT_3_AQUA = new Color(0x19, 0x9e, 0x70);
	private static final Color SLOT_4_YELLOW = new Color(0xc9, 0x85, 0x00);
	private static final Color SLOT_5_MAGENTA = new Color(0xd5, 0x51, 0x81);

	/** Neutral, for a value that is genuinely "not known" rather than a category of its own. */
	private static final Color NEUTRAL = new Color(0x8a, 0x8f, 0x98);

	public static final Color AHEAD = new Color(0x4d, 0xb3, 0x6a);
	public static final Color BEHIND = new Color(0xe0, 0x6c, 0x5f);

	private PanelPalette()
	{
	}

	/** Phase fill. Order matters: it is the validated adjacent sequence. */
	public static Color of(DelvePhase phase)
	{
		switch (phase)
		{
			case START:
				return SLOT_1_BLUE;
			case SHIELD:
				return SLOT_2_ORANGE;
			case BURROW:
				return SLOT_3_AQUA;
			case POST_BURROW:
				return SLOT_4_YELLOW;
			case DOWNTIME:
			default:
				return SLOT_5_MAGENTA;
		}
	}

	/** Damage mark fill, by category rather than by source. See the class note. */
	public static Color of(DamageCategory category)
	{
		switch (category)
		{
			case BOSS_ATTACK:
				return SLOT_2_ORANGE;
			case ENVIRONMENTAL:
				return SLOT_3_AQUA;
			case SELF_INFLICTED:
				return SLOT_1_BLUE;
			case UNKNOWN:
			default:
				return NEUTRAL;
		}
	}

	/** Green when under the baseline, red when over. Never the only signal -- the sign is shown. */
	public static Color forDelta(double delta)
	{
		return delta <= 0 ? AHEAD : BEHIND;
	}
}
