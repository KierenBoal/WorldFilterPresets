package com.kierenboal.worldfilterpresets;

import java.util.Comparator;
import net.runelite.api.World;
import net.runelite.api.WorldType;
import net.runelite.api.gameval.InterfaceID;

/** Compact representation of the world's active sort column and direction. */
enum WorldSortOrder
{
	MEMBERS_ASC(0, 0, false),
	MEMBERS_DESC(1, 0, true),
	NUMBER_ASC(2, 1, false),
	NUMBER_DESC(3, 1, true),
	COUNTRY_ASC(4, 2, false),
	COUNTRY_DESC(5, 2, true),
	PLAYERS_ASC(6, 3, false),
	PLAYERS_DESC(7, 3, true),
	ACTIVITY_ASC(8, 4, false),
	ACTIVITY_DESC(9, 4, true);

	static final WorldSortOrder DEFAULT = NUMBER_ASC;

	private final int value;
	private final int column;
	private final boolean descending;

	WorldSortOrder(int value, int column, boolean descending)
	{
		this.value = value;
		this.column = column;
		this.descending = descending;
	}

	int value() { return value; }
	int column() { return column; }
	boolean descending() { return descending; }

	static WorldSortOrder fromValue(int value)
	{
		for (WorldSortOrder order : values()) { if (order.value == value) { return order; } }
		throw new IllegalArgumentException("sort must be a valid world sort value.");
	}

	static int columnForWidget(int id)
	{
		if (id == InterfaceID.Worldswitcher.SORT_MEMBER || id == InterfaceID.WorldswitcherOptions.SORT_MEMBER) { return 0; }
		if (id == InterfaceID.Worldswitcher.SORT_NUMBER || id == InterfaceID.WorldswitcherOptions.SORT_NUMBER) { return 1; }
		if (id == InterfaceID.Worldswitcher.SORT_COUNTRY || id == InterfaceID.WorldswitcherOptions.SORT_COUNTRY) { return 2; }
		if (id == InterfaceID.Worldswitcher.SORT_PLAYERS || id == InterfaceID.WorldswitcherOptions.SORT_PLAYERS) { return 3; }
		if (id == InterfaceID.Worldswitcher.SORT_THEME || id == InterfaceID.WorldswitcherOptions.SORT_THEME) { return 4; }
		return -1;
	}

	static WorldSortOrder afterClick(WorldSortOrder current, int column)
	{
		return fromValue(column * 2 + (current.column == column && !current.descending ? 1 : 0));
	}

	static WorldSortOrder detect(World[] worlds)
	{
		if (worlds == null || worlds.length < 2) { return null; }
		int bestEvidence = 0;
		WorldSortOrder best = null;
		for (int column = 0; column < 5; column++)
		{
			for (boolean descending : new boolean[]{false, true})
			{
				Comparator<World> comparator = comparator(column);
				if (descending) { comparator = comparator.reversed(); }
				int evidence = 0;
				boolean sorted = true;
				for (int i = 1; i < worlds.length; i++)
				{
					World previous = worlds[i - 1];
					World next = worlds[i];
					if (previous == null || next == null) { continue; }
					int comparison = comparator.compare(previous, next);
					if (comparison != 0) { evidence++; }
					if (comparison > 0) { sorted = false; break; }
				}
				if (sorted && evidence > bestEvidence)
				{
					bestEvidence = evidence;
					best = fromValue(column * 2 + (descending ? 1 : 0));
				}
			}
		}
		return best;
	}

	private static Comparator<World> comparator(int column)
	{
		switch (column)
		{
			case 0: return Comparator.comparingInt(world -> world.getTypes() != null && world.getTypes().contains(WorldType.MEMBERS) ? 1 : 0);
			case 1: return Comparator.comparingInt(World::getId);
			case 2: return Comparator.comparingInt(World::getLocation);
			case 3: return Comparator.comparingInt(World::getPlayerCount);
			case 4: return Comparator.comparing(world -> world.getActivity() == null ? "" : world.getActivity(), String.CASE_INSENSITIVE_ORDER);
			default: throw new IllegalArgumentException("Unknown world sort column.");
		}
	}
}
