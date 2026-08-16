package com.doomutilities.panel;

import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredRun;
import com.doomutilities.stats.TickFormat;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * Every recorded run, compared on the measures that survive a depth difference.
 *
 * Notably absent: mean total time across a run. A run that stopped at delve 15 posts a better mean
 * than one that reached 33 purely for being shallower, so ranking runs on it would reward quitting
 * early. Depth, a median delve cost and damage per delve all stay meaningful whatever depth a run
 * reached.
 */
class RunHistoryList extends JPanel
{
	private final Consumer<StoredRun> onSelect;
	private final HistoryTrends trends = new HistoryTrends();

	RunHistoryList(Consumer<StoredRun> onSelect)
	{
		this.onSelect = onSelect;
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setBackground(ColorScheme.DARK_GRAY_COLOR);
	}

	void show(List<StoredRun> runs, String selectedRunId)
	{
		removeAll();

		// Trend first: how form is moving is the reason to open this tab at all, and it should not
		// have to be reconstructed by reading a list of runs top to bottom.
		trends.update(runs);
		trends.setAlignmentX(Component.LEFT_ALIGNMENT);
		add(trends);
		add(spacer());

		if (runs == null || runs.isEmpty())
		{
			JLabel empty = new JLabel("No runs recorded yet.");
			empty.setFont(FontManager.getRunescapeSmallFont());
			empty.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			empty.setBorder(BorderFactory.createEmptyBorder(
				10, PanelPalette.PAD, 10, PanelPalette.PAD));
			empty.setAlignmentX(Component.LEFT_ALIGNMENT);
			add(empty);
		}
		else
		{
			for (StoredRun run : runs)
			{
				JPanel row = row(run, run.getRunId().equals(selectedRunId));
				row.setAlignmentX(Component.LEFT_ALIGNMENT);
				add(row);
				add(spacer());
			}
		}

		revalidate();
		repaint();
	}

	private JPanel row(StoredRun run, boolean selected)
	{
		JPanel row = new JPanel(new BorderLayout(0, 1));
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setCursor(new Cursor(Cursor.HAND_CURSOR));
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
		// The selection rule is part of the inset, not extra to it: padding is reduced by its width
		// so text lands on the same column as every other block, selected or not.
		row.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, PanelPalette.SELECTION_RULE, 0, 0,
				selected ? ColorScheme.BRAND_ORANGE : ColorScheme.DARKER_GRAY_COLOR),
			BorderFactory.createEmptyBorder(3, PanelPalette.PAD - PanelPalette.SELECTION_RULE,
				3, PanelPalette.PAD)));

		// Named by result rather than by date. Where a run finished against where it was heading
		// says more about it than a timestamp, and the list is already newest-first for ordering.
		PaceModel pace = new PaceModel(run);
		String projected = pace.hasProjection()
			? String.valueOf(pace.getProjectedLevel())
			: "--";
		row.add(line("wave " + run.lastCompletedLevel() + " / " + projected,
			String.format("%.1ft/wave", run.ticksSavedPerDelve()), Color.WHITE),
			BorderLayout.NORTH);

		String detail = TickFormat.mmss(run.medianDelveTicks()) + " med";
		String damage = String.format("%.1f dmg/wave", run.damagePerDelve());
		row.add(line(detail, damage, ColorScheme.LIGHT_GRAY_COLOR), BorderLayout.SOUTH);

		row.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent event)
			{
				onSelect.accept(run);
			}
		});

		return row;
	}

	private static JPanel line(String left, String right, Color color)
	{
		JPanel line = new JPanel(new BorderLayout());
		line.setBackground(ColorScheme.DARKER_GRAY_COLOR);

		JLabel leftLabel = new JLabel(left);
		leftLabel.setFont(FontManager.getRunescapeSmallFont());
		leftLabel.setForeground(color);

		JLabel rightLabel = new JLabel(right);
		rightLabel.setFont(FontManager.getRunescapeSmallFont());
		rightLabel.setForeground(color);
		rightLabel.setHorizontalAlignment(JLabel.RIGHT);

		line.add(leftLabel, BorderLayout.WEST);
		line.add(rightLabel, BorderLayout.EAST);
		return line;
	}

	/** Left-aligned like its siblings; a stray CENTER child shifts the whole BoxLayout column. */
	private static Component spacer()
	{
		JPanel spacer = new JPanel();
		spacer.setBackground(ColorScheme.DARK_GRAY_COLOR);
		spacer.setMaximumSize(new Dimension(Integer.MAX_VALUE, 3));
		spacer.setPreferredSize(new Dimension(0, 3));
		spacer.setAlignmentX(Component.LEFT_ALIGNMENT);
		return spacer;
	}
}
