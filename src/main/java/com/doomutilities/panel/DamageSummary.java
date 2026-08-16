package com.doomutilities.panel;

import com.doomutilities.stats.DamageCategory;
import com.doomutilities.stats.DamageSource;
import com.doomutilities.stats.StoredRun;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * Where the run's damage came from, by source.
 *
 * Three columns, because two of them are the same question asked differently and the answer is
 * usually not the same: total damage says how much a source cost, hit count says how often it
 * landed, and the average between them separates a few heavy hits from a steady drip. A source
 * that is 30% of your damage across 45 small hits is a different problem from one that is 30%
 * across four, and a single total cannot tell them apart.
 *
 * Self-inflicted damage is excluded entirely -- it is a cost chosen, not damage the fight landed.
 * The recovery line at the bottom is the only figure here that connects to pace, which is why it
 * is the one kept even when it reads zero.
 */
class DamageSummary extends JPanel
{
	private final JPanel rows = new JPanel();
	private final JLabel title = new JLabel();

	DamageSummary()
	{
		setLayout(new BorderLayout(0, 2));
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(5, PanelPalette.PAD, 6, PanelPalette.PAD));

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

		if (run == null || run.getDelves().isEmpty())
		{
			title.setText("damage taken");
			rows.add(row(null, "no delves recorded", "", "", ColorScheme.LIGHT_GRAY_COLOR));
			revalidate();
			repaint();
			return;
		}

		title.setText("damage taken  -  " + run.damageTaken() + " over " + run.hitsTaken() + " hits");

		rows.add(row(null, "", "dmg", "hits", ColorScheme.LIGHT_GRAY_COLOR));

		boolean any = false;
		for (DamageSource source : DamageSource.values())
		{
			if (source.getCategory() == DamageCategory.SELF_INFLICTED)
			{
				continue;
			}

			int hits = run.hitsFrom(source);
			if (hits == 0)
			{
				// A source that never fired is not a row of zeroes; it is simply absent.
				continue;
			}

			any = true;
			int damage = run.damageFrom(source);
			rows.add(row(
				PanelPalette.of(source.getCategory()),
				label(source),
				String.valueOf(damage),
				hits + "  (" + String.format("%.1f", damage / (double) hits) + ")",
				Color.WHITE));
		}

		if (!any)
		{
			rows.add(row(null, "clean run", "", "", ColorScheme.LIGHT_GRAY_COLOR));
		}

		rows.add(row(null, "per wave",
			String.format("%.1f", run.damagePerDelve()), "",
			ColorScheme.LIGHT_GRAY_COLOR));

		// The bridge to pace: damage costs time through recovery and through death, nothing else.
		rows.add(row(null, "recovery", run.recoveryTicks() + "t", "",
			run.recoveryTicks() == 0 ? ColorScheme.LIGHT_GRAY_COLOR : PanelPalette.BEHIND));

		revalidate();
		repaint();
	}

	/** Venom is the only environmental source seen in practice, so it is named rather than grouped. */
	private static String label(DamageSource source)
	{
		return source.getColumn().replace('_', ' ');
	}

	private static JPanel row(Color swatch, String name, String middle, String right, Color color)
	{
		JPanel row = new JPanel(new BorderLayout(3, 0));
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 13));

		// Matches PhaseSummary: BorderLayout so no gap is inserted before the swatch, keeping both
		// blocks' dot column on the same pixel.
		JPanel left = new JPanel(new BorderLayout(4, 0));
		left.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		left.setPreferredSize(new Dimension(78, 13));
		if (swatch != null)
		{
			left.add(new Dot(swatch), BorderLayout.WEST);
		}
		left.add(cell(name, ColorScheme.LIGHT_GRAY_COLOR, JLabel.LEFT), BorderLayout.CENTER);

		JPanel numbers = new JPanel(new GridLayout(1, 2, 2, 0));
		numbers.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		numbers.add(cell(middle, color, JLabel.RIGHT));
		numbers.add(cell(right, color, JLabel.RIGHT));

		row.add(left, BorderLayout.WEST);
		row.add(numbers, BorderLayout.CENTER);
		return row;
	}

	private static JLabel cell(String text, Color color, int alignment)
	{
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(color);
		label.setHorizontalAlignment(alignment);
		return label;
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
