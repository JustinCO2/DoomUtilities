package com.doomutilities.panel;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * The toolbar icon, drawn rather than shipped.
 *
 * A generated image avoids carrying a binary asset for sixteen pixels of chevron, and it stays
 * legible against RuneLite's toolbar without needing a second file to keep in step with the
 * palette. Three chevrons descending: the shape of a delve.
 */
public final class PanelIcon
{
	private static final int SIZE = 16;

	private PanelIcon()
	{
	}

	public static BufferedImage create()
	{
		BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

		// Each chevron fainter than the one above it, so the icon reads as depth rather than as
		// three unrelated marks.
		int[] tops = {2, 7, 12};
		int[] alphas = {255, 190, 120};

		for (int i = 0; i < tops.length; i++)
		{
			g.setColor(new Color(0xEF, 0xA0, 0x3B, alphas[i]));
			g.drawLine(3, tops[i], SIZE / 2, tops[i] + 3);
			g.drawLine(SIZE / 2, tops[i] + 3, SIZE - 3, tops[i]);
		}

		g.dispose();
		return image;
	}
}
