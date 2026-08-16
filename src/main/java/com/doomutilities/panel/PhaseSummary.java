package com.doomutilities.panel;

import com.doomutilities.stats.DelvePhase;
import com.doomutilities.stats.StoredRun;
import com.doomutilities.stats.TickFormat;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * What a typical delve in this run looks like, phase by phase.
 *
 * Sits above the list so the individual rows have something to be read against. A delve's
 * {@code shield 0:31.8} means nothing on its own; against a run median of {@code 0:25.2} it is
 * immediately six seconds of story. Without a reference the per-delve numbers are just digits.
 *
 * Medians rather than means, and a phase only counts in delves it actually occurred in -- a phase
 * the boss never reached is absent, not instant, and averaging in a zero would describe a duration
 * that never happened.
 */
class PhaseSummary extends JPanel
{
	private final JPanel rows = new JPanel();
	private final JLabel title = new JLabel();

	PhaseSummary()
	{
		setLayout(new BorderLayout(0, 2));
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(4, PanelPalette.PAD, 5, PanelPalette.PAD));

		title.setFont(FontManager.getRunescapeSmallFont());
		title.setForeground(ColorScheme.BRAND_ORANGE);

		rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
		rows.setBackground(ColorScheme.DARKER_GRAY_COLOR);

		add(title, BorderLayout.NORTH);
		add(rows, BorderLayout.CENTER);
	}

	@Override
	public Dimension getMaximumSize()
	{
		return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
	}

	void update(StoredRun run)
	{
		rows.removeAll();

		if (run == null || run.kills().isEmpty())
		{
			title.setText("typical wave");
			rows.add(line(null, "no completed delves", "", ColorScheme.LIGHT_GRAY_COLOR));
			revalidate();
			repaint();
			return;
		}

		title.setText("typical wave  -  " + TickFormat.mmss(run.medianDelveTicks()));

		for (DelvePhase phase : DelvePhase.values())
		{
			double median = run.medianPhaseTicks(phase);
			if (median <= 0)
			{
				continue;
			}

			// Share of the median delve, so a phase's weight is visible without arithmetic.
			double share = run.medianDelveTicks() <= 0
				? 0
				: 100 * median / run.medianDelveTicks();

			rows.add(line(
				PanelPalette.of(phase),
				label(phase),
				TickFormat.mmss(median) + String.format("  %2.0f%%", share),
				Color.WHITE));
		}

		revalidate();
		repaint();
	}

	private static String label(DelvePhase phase)
	{
		return phase == DelvePhase.POST_BURROW ? "post" : phase.getColumn();
	}

	private static JPanel line(Color swatch, String name, String value, Color valueColor)
	{
		JPanel row = new JPanel(new BorderLayout(4, 0));
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 13));

		// BorderLayout rather than FlowLayout: a FlowLayout hgap also applies before the first
		// component, which pushed the swatch off the column every other block starts on.
		JPanel left = new JPanel(new BorderLayout(4, 0));
		left.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		if (swatch != null)
		{
			left.add(new Dot(swatch), BorderLayout.WEST);
		}

		JLabel nameLabel = new JLabel(name);
		nameLabel.setFont(FontManager.getRunescapeSmallFont());
		nameLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		left.add(nameLabel, BorderLayout.CENTER);

		JLabel valueLabel = new JLabel(value);
		valueLabel.setFont(FontManager.getRunescapeSmallFont());
		valueLabel.setForeground(valueColor);
		valueLabel.setHorizontalAlignment(JLabel.RIGHT);

		row.add(left, BorderLayout.WEST);
		row.add(valueLabel, BorderLayout.CENTER);
		return row;
	}

	private static class Dot extends JComponent
	{
		private final Color color;

		Dot(Color color)
		{
			this.color = color;
			setPreferredSize(new Dimension(7, 7));
		}

		@Override
		protected void paintComponent(Graphics graphics)
		{
			Graphics2D g = (Graphics2D) graphics.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(color);
			g.fillRoundRect(0, 1, 7, 6, 3, 3);
			g.dispose();
		}
	}
}
