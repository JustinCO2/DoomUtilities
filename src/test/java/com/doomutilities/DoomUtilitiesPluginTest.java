package com.doomutilities;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/**
 * Run this main method to launch RuneLite with the plugin loaded.
 * This is how the plugin is used locally -- no plugin hub submission involved.
 */
public class DoomUtilitiesPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(DoomUtilitiesPlugin.class);
		RuneLite.main(args);
	}
}