package com.doomutilities;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.Shape;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

class PredictedDeathOverlay extends Overlay
{
	private final Client client;
	private final DoomUtilitiesPlugin plugin;
	private final DoomUtilitiesConfig config;

	@Inject
	PredictedDeathOverlay(Client client, DoomUtilitiesPlugin plugin, DoomUtilitiesConfig config)
	{
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.predictedDeathEnabled() || plugin.getTracked().isEmpty())
		{
			return null;
		}

		BasicStroke stroke = new BasicStroke(config.borderWidth());
		DoomUtilitiesConfig.RenderStyle style = config.renderStyle();

		for (TrackedNpc tracked : plugin.getTracked().values())
		{
			NPC npc = tracked.getNpc();
			if (npc == null || npc.getName() == null)
			{
				continue;
			}

			Color color = tracked.isDead() ? config.deadColor() : config.aliveColor();
			Color fill = new Color(
				color.getRed(), color.getGreen(), color.getBlue(),
				Math.max(0, Math.min(255, config.fillOpacity())));

			boolean drewHull = false;
			if (style == DoomUtilitiesConfig.RenderStyle.HULL
				|| style == DoomUtilitiesConfig.RenderStyle.BOTH)
			{
				Shape hull = npc.getConvexHull();
				if (hull != null)
				{
					drawShape(graphics, hull, color, fill, stroke);
					drewHull = true;
				}
			}

			// The burrowed form can have no usable convex hull, which would leave the highlight
			// invisible exactly when the boss is hardest to read. Fall back to the tile so the
			// colour is always shown, rather than silently drawing nothing.
			if (!drewHull && style == DoomUtilitiesConfig.RenderStyle.HULL)
			{
				Polygon fallback = tilePoly(npc);
				if (fallback != null)
				{
					drawShape(graphics, fallback, color, fill, stroke);
				}
			}

			if (style == DoomUtilitiesConfig.RenderStyle.TILE
				|| style == DoomUtilitiesConfig.RenderStyle.BOTH)
			{
				Polygon tile = tilePoly(npc);
				if (tile != null)
				{
					drawShape(graphics, tile, color, fill, stroke);
				}
			}

			if (config.showHpText())
			{
				String text = tracked.getMaxHp() > 0
					? tracked.getHp() + "/" + tracked.getMaxHp()
					: "?";
				if (tracked.getQueuedDamage() > 0)
				{
					text += " (-" + tracked.getQueuedDamage() + ")";
				}

				Point location = npc.getCanvasTextLocation(
					graphics, text, npc.getLogicalHeight() + 40);
				if (location != null)
				{
					OverlayUtil.renderTextLocation(graphics, location, text, color);
				}
			}
		}

		return null;
	}

	private void drawShape(Graphics2D graphics, Shape shape, Color outline, Color fill, BasicStroke stroke)
	{
		graphics.setStroke(stroke);
		graphics.setColor(outline);
		graphics.draw(shape);

		if (fill.getAlpha() > 0)
		{
			graphics.setColor(fill);
			graphics.fill(shape);
		}
	}

	private Polygon tilePoly(NPC npc)
	{
		NPCComposition composition = npc.getTransformedComposition();
		int size = composition == null ? 1 : composition.getSize();
		return Perspective.getCanvasTileAreaPoly(client, npc.getLocalLocation(), size);
	}
}