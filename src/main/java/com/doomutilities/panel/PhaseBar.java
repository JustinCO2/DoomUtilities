package com.doomutilities.panel;

import com.doomutilities.stats.DelvePhase;
import com.doomutilities.stats.StoredDelve;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JComponent;

/**
 * One delve's phase composition as a stacked bar.
 *
 * Proportional rather than absolute width, so rows align and the question the bar answers is
 * "where did this delve's time go" rather than "how long was it" -- the latter is already stated in
 * figures beside it, and encoding it twice would waste the row's only horizontal axis.
 */
class PhaseBar extends JComponent
{
	private static final int HEIGHT = 8;
	private static final int ARC = 4;

	private StoredDelve delve;

	PhaseBar()
	{
		setPreferredSize(new Dimension(0, HEIGHT));
		setMinimumSize(new Dimension(0, HEIGHT));
	}

	void setDelve(StoredDelve delve)
	{
		this.delve = delve;
		repaint();
	}

	@Override
	protected void paintComponent(Graphics graphics)
	{
		if (delve == null)
		{
			return;
		}

		int total = 0;
		for (DelvePhase phase : DelvePhase.values())
		{
			total += delve.ticksIn(phase);
		}
		if (total <= 0)
		{
			return;
		}

		Graphics2D g = (Graphics2D) graphics.create();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		int width = getWidth();
		double x = 0;

		for (DelvePhase phase : DelvePhase.values())
		{
			int ticks = delve.ticksIn(phase);
			if (ticks <= 0)
			{
				continue;
			}

			double span = (double) ticks / total * width;
			// A gap of surface between fills, so two adjacent phases never read as one block.
			double drawn = Math.max(1, span - PanelPalette.SEGMENT_GAP_PX);

			g.setColor(PanelPalette.of(phase));
			g.fill(new RoundRectangle2D.Double(x, 0, drawn, HEIGHT, ARC, ARC));
			x += span;
		}

		g.dispose();
	}
}
