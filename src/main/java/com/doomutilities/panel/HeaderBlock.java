package com.doomutilities.panel;

import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredRun;
import com.doomutilities.stats.TickFormat;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * What the selected run is, in two lines.
 *
 * Deliberately only the four figures worth reading at a glance: how deep the run got and how long
 * it took, then how much punishment it absorbed and in how many hits. Everything else is a
 * breakdown of one of these and lives below, where it can be asked for rather than imposed.
 */
class HeaderBlock extends JPanel
{
	private final JLabel title = new JLabel();
	private final JLabel depth = new JLabel();
	private final JLabel elapsed = new JLabel();
	private final JLabel damage = new JLabel();
	private final JLabel hits = new JLabel();

	HeaderBlock()
	{
		setLayout(new GridLayout(3, 1, 0, 2));
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(6, PanelPalette.PAD, 6, PanelPalette.PAD));

		title.setFont(FontManager.getRunescapeSmallFont());
		title.setForeground(ColorScheme.BRAND_ORANGE);

		add(title);
		add(pair(depth, elapsed));
		add(pair(damage, hits));
	}

	/**
	 * Identifies the run by what it achieved rather than when it happened.
	 *
	 * A timestamp says nothing a player cares about comparing. Where the run finished against
	 * where it was heading is the run in two numbers -- and the gap between them is the whole
	 * story of whether it ended early.
	 */
	void update(StoredRun run, PaceModel pace)
	{
		if (run == null)
		{
			title.setText("");
			depth.setText("no runs recorded");
			elapsed.setText("");
			damage.setText("");
			hits.setText("");
			return;
		}

		title.setText(describe(run, pace));
		// Not the wave number again -- the title already carries that. How many waves the run
		// actually contains is the different fact, and it is what the averages divide by.
		depth.setText(run.completedCount() + " waves");
		elapsed.setText(TickFormat.hms(run.elapsedTicks()));
		damage.setText(run.damageTaken() + " dmg");
		hits.setText(run.hitsTaken() + " hits");
	}

	private static String describe(StoredRun run, PaceModel pace)
	{
		String projected = pace != null && pace.hasProjection()
			? String.valueOf(pace.getProjectedLevel())
			: "--";
		// The last wave FINISHED, not the one entered and lost. A wave you died twenty seconds into
		// was not reached in any sense worth reporting, and counting it flatters the run.
		return "wave " + run.lastCompletedLevel() + "  /  proj " + projected
			+ (run.endedInDeath() ? "   (died)" : "");
	}

	private JPanel pair(JLabel left, JLabel right)
	{
		JPanel row = new JPanel(new BorderLayout());
		row.setBackground(ColorScheme.DARK_GRAY_COLOR);

		style(left, Color.WHITE, JLabel.LEFT);
		style(right, ColorScheme.LIGHT_GRAY_COLOR, JLabel.RIGHT);

		row.add(left, BorderLayout.WEST);
		row.add(right, BorderLayout.EAST);
		return row;
	}

	private static void style(JLabel label, Color color, int alignment)
	{
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(color);
		label.setHorizontalAlignment(alignment);
	}
}
