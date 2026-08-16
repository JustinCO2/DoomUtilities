package com.doomutilities.panel;

import com.doomutilities.stats.StoredDelve;
import com.doomutilities.stats.StoredRun;
import com.doomutilities.stats.TickFormat;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * Recent form against all time.
 *
 * Three measures, each chosen because it survives runs reaching different depths. Mean total time
 * across a run is deliberately absent -- a run that stopped at delve 15 posts a better mean than
 * one that reached 33 purely for being shallower, so ranking on it rewards quitting early.
 *
 * <ul>
 *   <li><b>depth</b> -- the result of a run, and the thing the projection is about.</li>
 *   <li><b>delve</b> -- median delve cost, pooled across every delve rather than averaged per run,
 *       so a long run is not given the same weight as a three-delve one.</li>
 *   <li><b>damage</b> -- taken per delve, which is a rate and therefore comparable.</li>
 * </ul>
 *
 * The delta column compares recent to all time, so the question it answers is "am I improving",
 * not "how am I doing".
 */
class HistoryTrends extends JPanel
{
	/** What counts as "recent". Small enough to track form, large enough not to be one bad night. */
	private static final int RECENT_RUNS = 5;

	private final JPanel rows = new JPanel();

	HistoryTrends()
	{
		setLayout(new BorderLayout(0, 2));
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(4, PanelPalette.PAD, 5, PanelPalette.PAD));

		JLabel title = new JLabel("last " + RECENT_RUNS + " runs  vs  all time");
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

	void update(List<StoredRun> runs)
	{
		rows.removeAll();

		if (runs == null || runs.isEmpty())
		{
			rows.add(row("", "no runs", "", ColorScheme.LIGHT_GRAY_COLOR));
			revalidate();
			repaint();
			return;
		}

		// Runs arrive newest first, so "recent" is simply the head of the list.
		List<StoredRun> recent = runs.subList(0, Math.min(RECENT_RUNS, runs.size()));

		rows.add(header());

		double recentDepth = meanDepth(recent);
		double allDepth = meanDepth(runs);
		// Deeper is better, so the sign is flipped to keep "green means improvement" consistent
		// with every other delta in the panel, where lower is better.
		rows.add(row("final wave",
			String.format("%.1f", recentDepth),
			String.format("%.1f", allDepth),
			PanelPalette.forDelta(allDepth - recentDepth)));

		double recentDelve = medianDelveTicks(recent);
		double allDelve = medianDelveTicks(runs);
		rows.add(row("wave time",
			TickFormat.mmss(recentDelve),
			TickFormat.mmss(allDelve),
			PanelPalette.forDelta(recentDelve - allDelve)));

		double recentDamage = damagePerDelve(recent);
		double allDamage = damagePerDelve(runs);
		rows.add(row("dmg/wave",
			String.format("%.1f", recentDamage),
			String.format("%.1f", allDamage),
			PanelPalette.forDelta(recentDamage - allDamage)));

		revalidate();
		repaint();
	}

	private static double meanDepth(List<StoredRun> runs)
	{
		if (runs.isEmpty())
		{
			return 0;
		}

		int total = 0;
		for (StoredRun run : runs)
		{
			total += run.lastCompletedLevel();
		}
		return (double) total / runs.size();
	}

	/**
	 * Median pooled over every completed delve in the set.
	 *
	 * Pooled rather than an average of per-run medians, so a twenty-delve run counts for more than
	 * a two-delve one. Averaging medians would let a single short run swing the figure as hard as
	 * a full session.
	 */
	private static double medianDelveTicks(List<StoredRun> runs)
	{
		List<Integer> totals = new ArrayList<>();
		for (StoredRun run : runs)
		{
			for (StoredDelve delve : run.kills())
			{
				totals.add(delve.getTotalTicks());
			}
		}

		if (totals.isEmpty())
		{
			return 0;
		}

		Collections.sort(totals);
		int n = totals.size();
		return n % 2 == 1
			? totals.get(n / 2)
			: (totals.get(n / 2 - 1) + totals.get(n / 2)) / 2.0;
	}

	private static double damagePerDelve(List<StoredRun> runs)
	{
		int damage = 0;
		int delves = 0;
		for (StoredRun run : runs)
		{
			damage += run.damageTaken();
			delves += run.completedCount();
		}
		return delves == 0 ? 0 : (double) damage / delves;
	}

	private static JPanel header()
	{
		return row("", "recent", "all", ColorScheme.LIGHT_GRAY_COLOR);
	}

	private static JPanel row(String name, String recent, String all, Color recentColor)
	{
		JPanel row = new JPanel(new GridLayout(1, 3, 2, 0));
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 13));

		row.add(cell(name, ColorScheme.LIGHT_GRAY_COLOR, JLabel.LEFT));
		row.add(cell(recent, recentColor, JLabel.RIGHT));
		row.add(cell(all, ColorScheme.LIGHT_GRAY_COLOR, JLabel.RIGHT));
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
}
