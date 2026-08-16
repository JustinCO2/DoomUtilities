package com.doomutilities.panel;

import com.doomutilities.stats.DamageCategory;
import com.doomutilities.stats.DelvePhase;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * The key for whichever lens is active.
 *
 * Always present, because colour is never allowed to be the only thing carrying identity -- a
 * reader who cannot separate two hues still has the names here, and the expanded rows repeat every
 * value as text.
 */
class Legend extends JPanel
{
	Legend()
	{
		// Leading hgap equals the shared padding, so the first swatch sits on the same column as
		// every block's text rather than one gap further in.
		setLayout(new FlowLayout(FlowLayout.LEFT, PanelPalette.PAD, 2));
		setBackground(ColorScheme.DARK_GRAY_COLOR);
	}

	void showLens(Lens lens)
	{
		removeAll();

		if (lens == Lens.TIME)
		{
			for (DelvePhase phase : DelvePhase.values())
			{
				add(entry(PanelPalette.of(phase), label(phase)));
			}
		}
		else
		{
			// Marks are coloured by category, not by source. Named "venom" rather than by the
			// category because venom is the only environmental source that actually occurs, and a
			// key should say what is on screen rather than what the taxonomy allows.
			add(entry(PanelPalette.of(DamageCategory.BOSS_ATTACK), "boss"));
			add(entry(PanelPalette.of(DamageCategory.ENVIRONMENTAL), "venom"));
			add(entry(PanelPalette.of(DamageCategory.UNKNOWN), "unknown"));
		}

		revalidate();
		repaint();
	}

	private static String label(DelvePhase phase)
	{
		return phase == DelvePhase.POST_BURROW ? "post" : phase.getColumn();
	}

	private static JPanel entry(Color color, String text)
	{
		// No leading gap of its own; the outer layout already provides the margin.
		JPanel row = new JPanel(new BorderLayout(3, 0));
		row.setBackground(ColorScheme.DARK_GRAY_COLOR);

		row.add(new Swatch(color), BorderLayout.WEST);

		JLabel name = new JLabel(text);
		name.setFont(FontManager.getRunescapeSmallFont());
		name.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		row.add(name, BorderLayout.CENTER);

		return row;
	}

	private static class Swatch extends JComponent
	{
		private final Color color;

		Swatch(Color color)
		{
			this.color = color;
			setPreferredSize(new Dimension(8, 8));
		}

		@Override
		protected void paintComponent(Graphics graphics)
		{
			Graphics2D g = (Graphics2D) graphics.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(color);
			g.fillRoundRect(0, 1, 8, 7, 3, 3);
			g.dispose();
		}
	}
}
