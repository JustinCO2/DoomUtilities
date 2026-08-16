package com.doomutilities.panel;

import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredDelve;
import com.doomutilities.stats.StoredRun;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * The run, delve by delve.
 *
 * The panel's spine: it is always the same list in the same order, and changing lens re-renders
 * the rows rather than replacing them. Newest delve first, because the one a player wants while
 * playing is the one that just happened, and scrolling to the bottom of a 40-delve run to see it
 * would make the live case the most expensive one.
 */
class DelveTimeline extends JPanel
{
	private final PhaseSummary phaseSummary = new PhaseSummary();
	private final Legend legend = new Legend();
	private final JPanel rows = new JPanel();
	private final List<DelveRow> delveRows = new ArrayList<>();

	private Lens lens = Lens.TIME;

	DelveTimeline()
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setBackground(ColorScheme.DARK_GRAY_COLOR);

		rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
		rows.setBackground(ColorScheme.DARK_GRAY_COLOR);

		phaseSummary.setAlignmentX(Component.LEFT_ALIGNMENT);
		legend.setAlignmentX(Component.LEFT_ALIGNMENT);
		rows.setAlignmentX(Component.LEFT_ALIGNMENT);

		add(phaseSummary);
		add(legend);
		add(rows);
	}

	void show(StoredRun run, PaceModel pace)
	{
		rows.removeAll();
		delveRows.clear();

		applyLensChrome();
		phaseSummary.update(run);

		if (run == null || run.getDelves().isEmpty())
		{
			rows.add(placeholder("No delves recorded yet."));
			revalidate();
			repaint();
			return;
		}

		List<StoredDelve> delves = new ArrayList<>(run.getDelves());
		for (int i = delves.size() - 1; i >= 0; i--)
		{
			DelveRow row = new DelveRow(delves.get(i), pace, lens);
			row.setAlignmentX(Component.LEFT_ALIGNMENT);
			delveRows.add(row);
			rows.add(row);
			rows.add(spacer());
		}

		revalidate();
		repaint();
	}

	void setLens(Lens lens)
	{
		this.lens = lens;
		applyLensChrome();
		for (DelveRow row : delveRows)
		{
			row.setLens(lens);
		}
		revalidate();
		repaint();
	}

	Lens getLens()
	{
		return lens;
	}

	/**
	 * Which header the rows are read against.
	 *
	 * On the time lens the phase summary is the key: it already pairs every phase's swatch with its
	 * name and its median, so a separate legend repeated the same five colours and -- at five
	 * entries in a 225px column -- silently clipped the last one off the end. The damage lens has
	 * no such block and only three categories, so it keeps a legend.
	 */
	private void applyLensChrome()
	{
		boolean time = lens == Lens.TIME;
		phaseSummary.setVisible(time);
		legend.setVisible(!time);
		if (!time)
		{
			legend.showLens(lens);
		}
	}

	/**
	 * A gap between rows.
	 *
	 * The alignment is not decoration. BoxLayout reconciles children with differing alignmentX by
	 * lining up their alignment points, so one CENTER-aligned child among LEFT-aligned siblings
	 * shifts the entire column inward -- which is exactly how these rows ended up eleven pixels
	 * right of every other block in the panel.
	 */
	private static Component spacer()
	{
		JPanel spacer = new JPanel();
		spacer.setBackground(ColorScheme.DARK_GRAY_COLOR);
		spacer.setPreferredSize(new Dimension(0, 3));
		spacer.setMaximumSize(new Dimension(Integer.MAX_VALUE, 3));
		spacer.setAlignmentX(Component.LEFT_ALIGNMENT);
		return spacer;
	}

	private static JPanel placeholder(String text)
	{
		JPanel holder = new JPanel();
		holder.setBackground(ColorScheme.DARK_GRAY_COLOR);
		holder.setBorder(BorderFactory.createEmptyBorder(10, 8, 10, 8));

		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		holder.add(label);

		return holder;
	}
}
