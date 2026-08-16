package com.doomutilities.panel;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicScrollBarUI;
import net.runelite.client.ui.ColorScheme;

/**
 * A scrollbar that gets out of the way.
 *
 * The default is a full-width control with stepper arrows at both ends, drawn in the platform's own
 * colours -- which in a 225px dark column is both the widest thing on screen and the brightest.
 * This replaces it with a narrow rounded thumb on a flat track and no buttons at all.
 *
 * The arrows are removed rather than hidden: {@link BasicScrollBarUI} lays out and reserves space
 * for whatever those factory methods return, so a zero-sized button is the supported way to say
 * "there is no button here".
 */
class ThinScrollBarUI extends BasicScrollBarUI
{
	private static final int THICKNESS = 6;
	private static final int ARC = 6;

	/** Light enough to find, dark enough not to be the first thing the eye lands on. */
	private static final Color THUMB = new Color(0x5A, 0x5A, 0x5A);
	private static final Color THUMB_ACTIVE = new Color(0x7A, 0x7A, 0x7A);

	@Override
	protected JButton createDecreaseButton(int orientation)
	{
		return zeroSizedButton();
	}

	@Override
	protected JButton createIncreaseButton(int orientation)
	{
		return zeroSizedButton();
	}

	private static JButton zeroSizedButton()
	{
		JButton button = new JButton();
		Dimension none = new Dimension(0, 0);
		button.setPreferredSize(none);
		button.setMinimumSize(none);
		button.setMaximumSize(none);
		return button;
	}

	@Override
	protected void paintTrack(Graphics graphics, JComponent component, Rectangle bounds)
	{
		graphics.setColor(ColorScheme.DARK_GRAY_COLOR);
		graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
	}

	@Override
	protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds)
	{
		if (bounds.isEmpty() || !scrollbar.isEnabled())
		{
			return;
		}

		Graphics2D g = (Graphics2D) graphics.create();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(isDragging || isThumbRollover() ? THUMB_ACTIVE : THUMB);
		g.fillRoundRect(bounds.x, bounds.y, bounds.width, bounds.height, ARC, ARC);
		g.dispose();
	}

	@Override
	public Dimension getPreferredSize(JComponent component)
	{
		return new Dimension(THICKNESS, THICKNESS);
	}
}
