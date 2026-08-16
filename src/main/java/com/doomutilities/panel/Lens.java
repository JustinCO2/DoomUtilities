package com.doomutilities.panel;

/**
 * Which question the delve timeline is answering right now.
 *
 * The timeline is the panel's spine and never goes away; the widgets above it choose what its rows
 * render. That keeps one list and one scroll position at a fixed 225px rather than duplicating the
 * run in two places that can disagree.
 */
public enum Lens
{
	/** Where the time went. */
	TIME,

	/** Where the damage came from, and when. */
	DAMAGE
}
