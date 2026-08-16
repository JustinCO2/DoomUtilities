package com.doomutilities.panel;

import com.doomutilities.stats.DelveStore;
import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredRun;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import javax.inject.Singleton;
import javax.swing.BorderFactory;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.PluginPanel;

/**
 * The plugin's side panel.
 *
 * Reads from the stored runs rather than from the live tracker, so what it shows is exactly what
 * was recorded -- a panel keeping its own parallel idea of the run would be a second thing to keep
 * correct, and the two would eventually disagree. The cost is that a delve appears once it has been
 * written, which is the moment it finishes anyway.
 *
 * Scrolls through its own pane rather than {@link PluginPanel}'s wrapper, because that wrapper
 * leaves the scrollbar in the platform's default dress -- full width, stepper arrows at both ends,
 * and brighter than anything else in a dark 225px column. {@link ThinScrollBarUI} replaces it.
 */
@Singleton
public class DoomUtilitiesPanel extends PluginPanel
{
	private final DelveStore store;
	private final RunView view;
	private final ScrollableColumn body = new ScrollableColumn();

	private List<StoredRun> runs = new ArrayList<>();
	private StoredRun selected;

	/**
	 * The run the player explicitly chose from the history tab, or null while they are watching
	 * the latest.
	 *
	 * Without this the panel either always jumps to the newest run -- discarding a deliberate
	 * choice to look at an older one -- or never does, which during play means starting a second
	 * descent and watching the panel keep reporting the first. Remembering whether the selection
	 * was chosen or merely defaulted is what lets both cases be right.
	 */
	private String pinnedRunId;

	@Inject
	DoomUtilitiesPanel(DelveStore store)
	{
		super(false);
		this.store = store;
		this.view = new RunView(this::select);

		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);

		body.add(view, BorderLayout.NORTH);

		JScrollPane scroll = new JScrollPane(body,
			ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
			ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createEmptyBorder());
		scroll.setBackground(ColorScheme.DARK_GRAY_COLOR);
		// The content is only as tall as the run it shows, so everything below it is bare viewport,
		// which paints in the Swing default white unless told otherwise.
		scroll.getViewport().setBackground(ColorScheme.DARK_GRAY_COLOR);

		JScrollBar vertical = scroll.getVerticalScrollBar();
		vertical.setUI(new ThinScrollBarUI());
		vertical.setPreferredSize(new Dimension(6, 0));
		vertical.setUnitIncrement(16);
		vertical.setBackground(ColorScheme.DARK_GRAY_COLOR);

		add(scroll, BorderLayout.CENTER);
	}

	/**
	 * Opening the panel re-reads from disk.
	 *
	 * Cheap -- a few hundred lines -- and it means the panel can never be showing a stale or empty
	 * view because of whatever happened to be true at the moment it was constructed. Loading once
	 * at startup is what made a fresh session look like it had lost every previous run.
	 */
	@Override
	public void onActivate()
	{
		super.onActivate();
		reload();
	}

	/** Re-read from disk and redraw. Safe to call from any thread. */
	public void reload()
	{
		SwingUtilities.invokeLater(() ->
		{
			runs = store.readRuns();
			selected = resolveSelection();
			render();
		});
	}

	/**
	 * The pinned run if it still exists, otherwise the most recent.
	 *
	 * Runs arrive newest first, so the default is simply the head of the list -- which is what a
	 * player wants on opening the panel during or just after a session.
	 */
	private StoredRun resolveSelection()
	{
		if (runs.isEmpty())
		{
			return null;
		}

		if (pinnedRunId != null)
		{
			for (StoredRun run : runs)
			{
				if (run.getRunId().equals(pinnedRunId))
				{
					return run;
				}
			}
			// The pin points at something no longer on disk; fall back rather than showing nothing.
			pinnedRunId = null;
		}

		return runs.get(0);
	}

	/** Chosen from the history tab. Picking the newest pins nothing, so live play keeps following. */
	private void select(StoredRun run)
	{
		selected = run;
		pinnedRunId = runs.isEmpty() || runs.get(0).getRunId().equals(run.getRunId())
			? null
			: run.getRunId();
		render();
	}

	private void render()
	{
		PaceModel pace = selected == null ? null : new PaceModel(selected);

		view.update(selected, pace, runs);
		view.revalidate();
		view.repaint();
	}
}
