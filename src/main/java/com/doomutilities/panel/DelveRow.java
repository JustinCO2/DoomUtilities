package com.doomutilities.panel;

import com.doomutilities.stats.DelvePhase;
import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredDelve;
import com.doomutilities.stats.TickFormat;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * One delve in the timeline.
 *
 * Collapsed it answers "was this delve good"; expanded it answers "why". Which version of both
 * questions gets asked depends on the active lens, but the row identity, ordering and scroll
 * position never move -- switching lens re-renders in place rather than navigating somewhere else.
 */
class DelveRow extends JPanel
{
	private final StoredDelve delve;
	private final PaceModel pace;

	private final JPanel detail = new JPanel();
	private final PhaseBar phaseBar = new PhaseBar();
	private final DamageMarks damageMarks = new DamageMarks();
	private final JLabel summary = new JLabel();

	private Lens lens;
	private boolean expanded;

	DelveRow(StoredDelve delve, PaceModel pace, Lens lens)
	{
		this.delve = delve;
		this.pace = pace;
		this.lens = lens;

		setLayout(new BorderLayout(0, 3));
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(4, PanelPalette.PAD, 4, PanelPalette.PAD));
		setCursor(new Cursor(Cursor.HAND_CURSOR));

		add(header(), BorderLayout.NORTH);
		add(chartHolder(), BorderLayout.CENTER);

		detail.setLayout(new BoxLayout(detail, BoxLayout.Y_AXIS));
		detail.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		detail.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
		detail.setVisible(false);
		add(detail, BorderLayout.SOUTH);

		addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent event)
			{
				toggle();
			}
		});

		applyLens();
	}

	/**
	 * Height tracks content rather than being pinned at construction.
	 *
	 * BoxLayout honours maximum size, so a fixed one taken while the row was collapsed would clip
	 * the detail the moment it expands -- and the amount of detail varies per delve, so there is no
	 * single fixed height that is right. Width stays unbounded so rows fill the column.
	 */
	@Override
	public Dimension getMaximumSize()
	{
		return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
	}

	private JPanel header()
	{
		JPanel header = new JPanel(new BorderLayout(4, 0));
		header.setBackground(ColorScheme.DARKER_GRAY_COLOR);

		JLabel level = new JLabel(String.valueOf(delve.getLevel()));
		level.setFont(FontManager.getRunescapeSmallFont());
		level.setForeground(ColorScheme.BRAND_ORANGE);
		level.setPreferredSize(new Dimension(20, 14));
		header.add(level, BorderLayout.WEST);

		// Left-aligned so it sits beside the level and reads as one phrase -- "15  1:15.0 (-3.2)"
		// -- rather than being flung to the far edge with a gap of nothing in between.
		summary.setFont(FontManager.getRunescapeSmallFont());
		summary.setHorizontalAlignment(JLabel.LEFT);
		header.add(summary, BorderLayout.CENTER);

		return header;
	}

	private JPanel chartHolder()
	{
		JPanel holder = new JPanel(new BorderLayout());
		holder.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		holder.add(phaseBar, BorderLayout.NORTH);
		holder.add(damageMarks, BorderLayout.SOUTH);
		return holder;
	}

	void setLens(Lens lens)
	{
		this.lens = lens;
		applyLens();
	}

	private void applyLens()
	{
		boolean showTime = lens == Lens.TIME;

		phaseBar.setVisible(showTime);
		damageMarks.setVisible(!showTime);
		phaseBar.setDelve(showTime ? delve : null);
		damageMarks.setDelve(showTime ? null : delve);

		if (showTime && !delve.isKill())
		{
			// Shown, but never scored. The wave was cut short, so its duration is not a time to
			// compare against anything -- printing a delta beside it would invite exactly the
			// comparison the averages deliberately refuse to make. Its damage still reads normally
			// in the other lens, because what killed you is not truncated by dying.
			summary.setText(TickFormat.mmss(delve.getTotalTicks()) + "   died - not counted");
			summary.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		}
		else if (showTime)
		{
			double delta = pace.deltaFor(delve);
			summary.setText(TickFormat.mmss(delve.getTotalTicks())
				+ " (" + TickFormat.delta(delta) + ")");
			summary.setForeground(PanelPalette.forDelta(delta));
		}
		else
		{
			summary.setText(delve.damageTaken() + " dmg  -  " + delve.hitsTaken() + " hits"
				+ (delve.isKill() ? "" : "  (died)"));
			summary.setForeground(delve.damageTaken() == 0
				? ColorScheme.LIGHT_GRAY_COLOR
				: PanelPalette.forDelta(delve.damageTaken()));
		}

		if (expanded)
		{
			buildDetail();
		}

		revalidate();
		repaint();
	}

	private void toggle()
	{
		expanded = !expanded;
		detail.setVisible(expanded);
		if (expanded)
		{
			buildDetail();
		}
		revalidate();
		repaint();
	}

	private void buildDetail()
	{
		detail.removeAll();
		if (lens == Lens.TIME)
		{
			buildTimeDetail();
		}
		else
		{
			buildDamageDetail();
		}
		detail.revalidate();
		detail.repaint();
	}

	/** Per-phase splits against the run's median for that phase -- where this delve's time went. */
	private void buildTimeDetail()
	{
		for (DelvePhase phase : DelvePhase.values())
		{
			if (delve.occurrencesOf(phase) == 0)
			{
				// A phase the boss never reached is absent, not instant. Showing 0:00 here would
				// read as an impossibly fast phase and its delta would be meaningless.
				continue;
			}

			double delta = pace.phaseDeltaFor(delve, phase);
			detail.add(line(
				label(phase),
				TickFormat.mmss(delve.ticksIn(phase)),
				TickFormat.delta(delta),
				PanelPalette.forDelta(delta)));
		}

		int saved = delve.ticksSaved();
		if (saved > 0)
		{
			// Why a phase was fast, rather than a stat of its own.
			detail.add(line("3t saved", saved + "t", "", ColorScheme.LIGHT_GRAY_COLOR));
		}
	}

	/**
	 * Every hit, and then the only number that connects them to pace.
	 *
	 * Recovery is shown even when it is zero: "this cost you nothing" is a real answer, and its
	 * absence would leave the reader assuming the bridge simply was not measured.
	 */
	private void buildDamageDetail()
	{
		for (StoredDelve.Damage hit : delve.getDamage())
		{
			detail.add(line(
				label(hit.phase()),
				hit.getSource().replace('_', ' '),
				String.valueOf(hit.getAmount()),
				PanelPalette.of(hit.category())));
		}

		if (delve.getDamage().isEmpty())
		{
			detail.add(line("clean", "no hits taken", "", ColorScheme.LIGHT_GRAY_COLOR));
		}

		int recovery = delve.recoveryTicks();
		detail.add(line("recovery", recovery + "t", "", recovery == 0
			? ColorScheme.LIGHT_GRAY_COLOR
			: PanelPalette.BEHIND));
	}

	private static String label(DelvePhase phase)
	{
		return phase == DelvePhase.POST_BURROW ? "post" : phase.getColumn();
	}

	private static JPanel line(String left, String middle, String right, java.awt.Color accent)
	{
		JPanel row = new JPanel(new GridLayout(1, 3, 2, 0));
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 14));
		row.setAlignmentX(Component.LEFT_ALIGNMENT);

		row.add(cell(left, ColorScheme.LIGHT_GRAY_COLOR, JLabel.LEFT));
		row.add(cell(middle, accent, JLabel.LEFT));
		row.add(cell(right, accent, JLabel.RIGHT));

		return row;
	}

	private static JLabel cell(String text, java.awt.Color color, int alignment)
	{
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(color);
		label.setHorizontalAlignment(alignment);
		return label;
	}
}
