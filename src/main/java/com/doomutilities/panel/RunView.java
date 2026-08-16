package com.doomutilities.panel;

import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredRun;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * One run, under three tabs.
 *
 * Each tab is a summary block over the same delve list: the run tab answers "how deep is this
 * heading and where is the time going", the damage tab "what is hurting me and when", and history
 * "am I improving". The delve list itself is a single component switched between lenses rather than
 * built twice, so the two views of a delve can never disagree about it.
 *
 * An earlier design offered this arrangement alongside a widget-driven single scroll and a flat
 * list. Both are gone: the flat list read as an undifferentiated wall at 225px, and once each tab
 * carried its own summary block the single-scroll version had nowhere to put them.
 */
class RunView extends JPanel
{
	private static final String RUN = "RUN";
	private static final String DAMAGE = "DAMAGE";
	private static final String HISTORY = "HISTORY";

	private final HeaderBlock header = new HeaderBlock();
	private final DelveTimeline timeline = new DelveTimeline();
	private final PaceSummary paceSummary = new PaceSummary();
	private final DamageSummary damageSummary = new DamageSummary();
	private final RunHistoryList history;

	/**
	 * Swapped by add/remove rather than by a CardLayout.
	 *
	 * A CardLayout sizes itself to its tallest card whatever is showing, so the history tab would
	 * reserve the full height of a thirty-delve timeline and sit above a screen of dead space.
	 */
	private final JPanel summaries = new JPanel(new BorderLayout());
	private final JPanel content = new JPanel(new BorderLayout());

	private final List<TabButton> tabs = new ArrayList<>();

	private StoredRun run;
	private PaceModel pace;
	private String active = RUN;

	RunView(Consumer<StoredRun> onSelectRun)
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		// The one place a horizontal margin is set. Every block below inherits the same left and
		// right edge from it, so none of them can disagree about where the column starts.
		setBorder(BorderFactory.createEmptyBorder(0, PanelPalette.GUTTER, 0, PanelPalette.GUTTER));

		history = new RunHistoryList(onSelectRun);

		JPanel tabBar = new JPanel(new GridLayout(1, 3, 2, 0));
		tabBar.setBackground(ColorScheme.DARK_GRAY_COLOR);
		tabBar.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
		tabBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));

		for (String name : new String[]{RUN, DAMAGE, HISTORY})
		{
			TabButton tab = new TabButton(name, () -> select(name));
			tabs.add(tab);
			tabBar.add(tab);
		}

		summaries.setBackground(ColorScheme.DARK_GRAY_COLOR);
		summaries.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
		content.setBackground(ColorScheme.DARK_GRAY_COLOR);

		header.setAlignmentX(Component.LEFT_ALIGNMENT);
		tabBar.setAlignmentX(Component.LEFT_ALIGNMENT);
		summaries.setAlignmentX(Component.LEFT_ALIGNMENT);
		content.setAlignmentX(Component.LEFT_ALIGNMENT);

		add(header);
		add(tabBar);
		add(summaries);
		add(content);

		select(RUN);
	}

	void update(StoredRun run, PaceModel pace, List<StoredRun> allRuns)
	{
		this.run = run;
		this.pace = pace;

		header.update(run, pace);
		paceSummary.update(pace);
		paceSummary.updateThreeTick(run);
		paceSummary.updateRampUp(run);
		damageSummary.update(run);
		history.show(allRuns, run == null ? "" : run.getRunId());
		timeline.show(run, pace);

		// The timeline was just rebuilt and defaults to its time lens; put the active tab back.
		select(active);
	}

	/** Only for the offscreen render preview, which has no way to click a tab. */
	void showTabForPreview(String tab)
	{
		select(tab);
	}

	private void select(String name)
	{
		active = name;

		summaries.removeAll();
		content.removeAll();

		if (HISTORY.equals(name))
		{
			// History carries its own trend block, so it needs no summary above the list.
			content.add(history, BorderLayout.CENTER);
		}
		else
		{
			boolean isRun = RUN.equals(name);
			timeline.setLens(isRun ? Lens.TIME : Lens.DAMAGE);
			summaries.add(isRun ? paceSummary : damageSummary, BorderLayout.CENTER);
			content.add(timeline, BorderLayout.CENTER);
		}

		for (TabButton tab : tabs)
		{
			tab.setSelected(tab.name.equals(name));
		}

		summaries.revalidate();
		content.revalidate();
		revalidate();
		repaint();
	}

	private static class TabButton extends JPanel
	{
		private final String name;
		private final JLabel label;

		TabButton(String name, Runnable onClick)
		{
			this.name = name;
			setBackground(ColorScheme.DARKER_GRAY_COLOR);
			setCursor(new Cursor(Cursor.HAND_CURSOR));

			label = new JLabel(name);
			label.setFont(FontManager.getRunescapeSmallFont());
			label.setHorizontalAlignment(JLabel.CENTER);
			add(label);

			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent event)
				{
					onClick.run();
				}
			});
		}

		void setSelected(boolean selected)
		{
			label.setForeground(selected ? ColorScheme.BRAND_ORANGE : ColorScheme.LIGHT_GRAY_COLOR);
			setBorder(BorderFactory.createMatteBorder(0, 0, 2, 0,
				selected ? ColorScheme.BRAND_ORANGE : ColorScheme.DARKER_GRAY_COLOR));
		}
	}
}
