package com.doomutilities.panel;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Rectangle;
import javax.swing.JPanel;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import net.runelite.client.ui.ColorScheme;

/**
 * A scroll-pane body exactly as wide as the viewport and as tall as its content.
 *
 * Without the width tracking, rows lay themselves out at their own preferred width, which in a
 * fixed 225px column means labels past the first are simply drawn past the right edge with no
 * horizontal scrollbar to reach them.
 */
class ScrollableColumn extends JPanel implements Scrollable
{
	ScrollableColumn()
	{
		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);
	}

	@Override
	public Dimension getPreferredScrollableViewportSize()
	{
		return getPreferredSize();
	}

	@Override
	public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
	{
		return 16;
	}

	@Override
	public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
	{
		return orientation == SwingConstants.VERTICAL ? visible.height : visible.width;
	}

	/** Never wider than the column. */
	@Override
	public boolean getScrollableTracksViewportWidth()
	{
		return true;
	}

	/** But free to be taller, so the list scrolls rather than compressing. */
	@Override
	public boolean getScrollableTracksViewportHeight()
	{
		return false;
	}
}
