package com.doomutilities.panel;

import com.doomutilities.stats.DamageCategory;
import com.doomutilities.stats.DelvePhase;
import com.doomutilities.stats.StoredDelve;
import java.awt.BasicStroke;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JComponent;

/**
 * One delve's hits, placed where in the delve they landed.
 *
 * The point of the row: a bare total cannot distinguish one heavy hit from five small ones, and
 * cannot say when in the fight they arrived. Position carries when, area carries how much, colour
 * carries what kind. The phase bar is drawn underneath at low emphasis so a mark's position is
 * readable against the fight rather than against an empty strip.
 *
 * Area is scaled by the square root of the amount, which keeps a 61 clearly dominant over a 5
 * without letting it take twelve times the space and crowd everything else off the row.
 */
class DamageMarks extends JComponent
{
	private static final int HEIGHT = 14;
	private static final int RAIL_HEIGHT = 3;

	/**
	 * Deliberately small.
	 *
	 * A delve packs several hits into 200-odd pixels, so at any larger size the marks merge into
	 * one blob and the row stops saying anything. The usual argument for bigger marks is that they
	 * need to be hover targets; here they do not, because expanding the row lists every hit as
	 * text.
	 */
	private static final int MIN_DIAMETER = 2;
	private static final int MAX_DIAMETER = 7;

	/**
	 * Venom and other floor damage is capped smaller still.
	 *
	 * It arrives in bursts a tick or two apart -- gaps of one and two ticks are common -- so it is
	 * the one source that reliably collides with itself. Sizing it by amount alone would not help,
	 * because the problem is how close together the marks are, not how big any one of them is.
	 */
	private static final int ENVIRONMENTAL_MAX_DIAMETER = 4;

	private StoredDelve delve;

	DamageMarks()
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
		if (delve == null || delve.getTotalTicks() <= 0)
		{
			return;
		}

		Graphics2D g = (Graphics2D) graphics.create();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		int width = getWidth();
		int total = delve.getTotalTicks();
		int railY = HEIGHT - RAIL_HEIGHT;

		// The fight underneath, dimmed: context for where a mark sits, never competing with it.
		double x = 0;
		for (DelvePhase phase : DelvePhase.values())
		{
			int ticks = delve.ticksIn(phase);
			if (ticks <= 0)
			{
				continue;
			}

			double span = (double) ticks / total * width;
			double drawn = Math.max(1, span - PanelPalette.SEGMENT_GAP_PX);
			g.setColor(dim(PanelPalette.of(phase)));
			g.fill(new RoundRectangle2D.Double(x, railY, drawn, RAIL_HEIGHT, 2, 2));
			x += span;
		}

		int biggest = 1;
		for (StoredDelve.Damage hit : delve.getDamage())
		{
			if (countsHere(hit))
			{
				biggest = Math.max(biggest, hit.getAmount());
			}
		}

		for (StoredDelve.Damage hit : delve.getDamage())
		{
			// Self-inflicted damage is a cost chosen, not something the fight did. Drawing it here
			// puts a mark on the timeline that reads as a mistake and competes with the ones that
			// are; its tick cost is already reported as recovery, which is where it belongs.
			if (!countsHere(hit))
			{
				continue;
			}

			int offset = hit.getTick() - delve.getStartTick();
			double centreX = clamp((double) offset / total * width, 0, width);
			double diameter = diameterFor(hit, biggest);
			double centreY = (HEIGHT - RAIL_HEIGHT) / 2.0;

			Ellipse2D.Double dot = new Ellipse2D.Double(
				centreX - diameter / 2, centreY - diameter / 2, diameter, diameter);

			// A surface-coloured ring, so marks that do land on top of one another stay countable.
			// Thinner than the usual 2px, because at this mark size 2px would be most of the dot.
			g.setColor(PanelPalette.SURFACE);
			g.setStroke(new BasicStroke(1f));
			g.draw(dot);

			g.setColor(PanelPalette.of(hit.category()));
			g.fill(dot);
		}

		g.dispose();
	}

	private static boolean countsHere(StoredDelve.Damage hit)
	{
		return hit.category() != DamageCategory.SELF_INFLICTED;
	}

	private static double diameterFor(StoredDelve.Damage hit, int biggest)
	{
		int max = hit.category() == DamageCategory.ENVIRONMENTAL
			? ENVIRONMENTAL_MAX_DIAMETER
			: MAX_DIAMETER;

		double scaled = Math.sqrt(Math.max(1, hit.getAmount())) / Math.sqrt(biggest);
		return MIN_DIAMETER + scaled * (max - MIN_DIAMETER);
	}

	private static double clamp(double value, double min, double max)
	{
		return Math.max(min, Math.min(max, value));
	}

	private static java.awt.Color dim(java.awt.Color color)
	{
		return new java.awt.Color(color.getRed(), color.getGreen(), color.getBlue(), 90);
	}
}
