package com.doomutilities.panel;

import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredRun;
import com.doomutilities.stats.TickFormat;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * The projected final delve, and the two numbers that produce it.
 *
 * For a finished run this is the projection as it stood at the last completed delve -- what the run
 * was on course for when it ended. For a live one it is the current projection, which is the same
 * calculation asked at an earlier moment.
 *
 * The average and the last delve's delta sit underneath because the projection is
 * {@code level + remaining / average}: the average is its only lever, and beating it is exactly
 * what moves the headline. Without them the number is an oracle; with them it is an argument.
 */
class PaceSummary extends JPanel
{
	private final JLabel value = new JLabel();
	private final JLabel caption = new JLabel();
	private final JLabel threeTick = new JLabel();
	private final JLabel rampUp = new JLabel();

	PaceSummary()
	{
		setLayout(new BorderLayout(0, 1));
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(5, PanelPalette.PAD, 6, PanelPalette.PAD));

		JLabel title = new JLabel("projected final wave");
		title.setFont(FontManager.getRunescapeSmallFont());
		title.setForeground(ColorScheme.BRAND_ORANGE);

		value.setFont(FontManager.getRunescapeBoldFont());
		value.setForeground(Color.WHITE);

		caption.setFont(FontManager.getRunescapeSmallFont());
		caption.setForeground(ColorScheme.LIGHT_GRAY_COLOR);

		threeTick.setFont(FontManager.getRunescapeSmallFont());
		threeTick.setForeground(ColorScheme.LIGHT_GRAY_COLOR);

		rampUp.setFont(FontManager.getRunescapeSmallFont());
		rampUp.setForeground(ColorScheme.LIGHT_GRAY_COLOR);

		JPanel lines = new JPanel();
		lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
		lines.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		for (JLabel line : new JLabel[]{caption, threeTick, rampUp})
		{
			line.setAlignmentX(Component.LEFT_ALIGNMENT);
			lines.add(line);
		}

		JPanel bottom = new JPanel(new BorderLayout());
		bottom.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		bottom.add(lines, BorderLayout.CENTER);

		add(title, BorderLayout.NORTH);
		add(value, BorderLayout.CENTER);
		add(bottom, BorderLayout.SOUTH);
	}

	/**
	 * 3t execution, stated as saved ticks first.
	 *
	 * It sits on the pace block rather than in a section of its own because saved ticks are a
	 * direct reduction in what a delve costs -- the same lever the projection divides by. The hit
	 * rate is the secondary number: a 60% rate over forty attempts banks more time than a perfect
	 * one over five, so the total leads and the accuracy qualifies it.
	 */
	void updateThreeTick(StoredRun run)
	{
		if (run == null || run.threeTickAttempts() == 0)
		{
			threeTick.setText("3t  none attempted");
			return;
		}

		int attempts = run.threeTickAttempts();
		int good = run.threeTickSuccesses();
		threeTick.setText(String.format("3t  %dt saved  -  %d/%d (%d%%)",
			run.ticksSaved(), good, attempts, Math.round(100.0 * good / attempts)));
	}

	/**
	 * What it cost to reach wave 9, and whether that was measured or assumed.
	 *
	 * Shown because it is the one part of the six-hour budget spent before any wave that counts,
	 * and because an estimate that is not labelled as one gets read as a measurement.
	 */
	void updateRampUp(StoredRun run)
	{
		if (run == null)
		{
			rampUp.setText("");
			return;
		}

		rampUp.setText("to wave 9  " + TickFormat.mmss(run.rampUpTicks())
			+ (run.rampUpMeasured() ? "" : "  (est)"));
	}

	@Override
	public Dimension getMaximumSize()
	{
		return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
	}

	void update(PaceModel pace)
	{
		if (pace == null || !pace.hasData())
		{
			value.setText("--");
			caption.setText("no completed delves");
			caption.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			return;
		}

		if (!pace.hasProjection())
		{
			// The six-hour clock runs from login, so enabling the plugin mid-session leaves the
			// anchor genuinely unknown. Saying so beats inventing one and being confidently wrong.
			value.setText("--");
			caption.setText("login not seen - no projection");
			caption.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			return;
		}

		value.setText(String.valueOf(pace.getProjectedLevel()));
		caption.setText("avg " + TickFormat.mmss(pace.getAverageDelveTicks())
			+ "   last " + TickFormat.delta(pace.lastDelveDeltaTicks()));
		caption.setForeground(PanelPalette.forDelta(pace.lastDelveDeltaTicks()));
	}
}
