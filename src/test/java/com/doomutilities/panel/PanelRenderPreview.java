package com.doomutilities.panel;

import com.doomutilities.stats.PaceModel;
import com.doomutilities.stats.StoredDelve;
import com.doomutilities.stats.StoredRun;
import com.google.gson.Gson;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;

/**
 * Renders the panel offscreen to a PNG so its layout can be inspected without launching the client.
 *
 * Not a test -- it asserts nothing and is not run by the build. It exists because every layout
 * problem so far (clipped labels, a white viewport, a platform scrollbar) was invisible in a green
 * build and only showed up in a screenshot. Checking a render costs seconds; another round trip
 * through "build, launch, look, describe" costs a great deal more.
 *
 * Usage: {@code gradlew renderPanel}
 */
public final class PanelRenderPreview
{
	private static final int PANEL_WIDTH = 225;

	private PanelRenderPreview()
	{
	}

	public static void main(String[] args) throws Exception
	{
		Path source = Paths.get(args.length > 0 ? args[0] : "");
		Path out = Paths.get(args.length > 1 ? args[1] : "panel-preview.png");

		StoredRun run = load(source);
		List<StoredRun> all = new ArrayList<>();
		if (run != null)
		{
			all.add(run);
		}

		// Each tab rendered separately, since only one is on screen at a time.
		writeTab(run, all, "RUN", out.resolveSibling("panel-run.png"));
		writeTab(run, all, "DAMAGE", out.resolveSibling("panel-damage.png"));
		writeTab(run, all, "HISTORY", out.resolveSibling("panel-history.png"));

		System.out.println("wrote previews beside " + out.toAbsolutePath());
	}

	private static void writeTab(StoredRun run, List<StoredRun> all, String tab, Path out)
		throws Exception
	{
		RunView view = new RunView(picked -> { });
		view.update(run, run == null ? null : new PaceModel(run), all);
		view.showTabForPreview(tab);

		// Wrapped exactly as the live panel wraps it, so the scrollbar is part of what is checked.
		ScrollableColumn body = new ScrollableColumn();
		body.add(view, java.awt.BorderLayout.NORTH);

		JScrollPane scroll = new JScrollPane(body,
			ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,
			ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(null);
		scroll.getViewport().setBackground(new Color(0x26, 0x26, 0x26));

		JScrollBar vertical = scroll.getVerticalScrollBar();
		vertical.setUI(new ThinScrollBarUI());
		vertical.setPreferredSize(new Dimension(6, 0));

		int height = Math.min(760, Math.max(240, view.getPreferredSize().height + 8));
		scroll.setSize(PANEL_WIDTH, height);
		layOut(scroll);

		BufferedImage image =
			new BufferedImage(PANEL_WIDTH, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setColor(new Color(0x26, 0x26, 0x26));
		g.fillRect(0, 0, PANEL_WIDTH, height);
		scroll.printAll(g);
		g.dispose();

		ImageIO.write(image, "png", new File(out.toString()));
	}

	/** Swing only lays out inside a realised window, so the tree is walked and laid out by hand. */
	private static void layOut(java.awt.Component component)
	{
		component.doLayout();
		if (component instanceof java.awt.Container)
		{
			for (java.awt.Component child : ((java.awt.Container) component).getComponents())
			{
				child.setSize(child.getPreferredSize());
				layOut(child);
			}
			component.doLayout();
			for (java.awt.Component child : ((java.awt.Container) component).getComponents())
			{
				layOut(child);
			}
		}
	}

	private static StoredRun load(Path file) throws Exception
	{
		if (!Files.isRegularFile(file))
		{
			System.out.println("no run file at " + file + "; rendering an empty panel");
			return null;
		}

		Gson gson = new Gson();
		StoredRun run = null;
		for (String line : Files.readAllLines(file, StandardCharsets.UTF_8))
		{
			if (line.trim().isEmpty())
			{
				continue;
			}
			StoredDelve delve = gson.fromJson(line, StoredDelve.class);
			if (run == null)
			{
				run = new StoredRun(delve.getRunId());
			}
			run.add(delve);
		}
		return run;
	}
}
