package com.kierenboal.worldfilterpresets;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("worldfilterpresets")
public interface WorldFilterPresetsConfig extends Config
{
	@ConfigItem(keyName = "hideNoFilters", name = "Hide No filters preset", description = "Hide the built-in No filters entry", position = 0)
	default boolean hideNoFilters() { return false; }

	@ConfigItem(keyName = "hideInGameFilter", name = "Hide In-game filter preset", description = "Hide the built-in In-game filter entry from the dropdown", position = 1)
	default boolean hideInGameFilter() { return false; }

	@ConfigItem(keyName = "hideCogPresetMenu", name = "Hide cog preset menu", description = "Hide preset shortcuts from the world-switcher cog's right-click menu", position = 2)
	default boolean hideCogPresetMenu() { return false; }

	@ConfigItem(keyName = "enableSubmenusOnHover", name = "Enable submenus on hover", description = "Show preset actions in a submenu when hovering over a preset", position = 3)
	default boolean enableSubmenusOnHover() { return true; }

	@ConfigItem(keyName = "allowFuzzySearch", name = "Allow fuzzy search",
		description = "Also match activity initials, such as gotr for Guardians of the Rift or tt for Temple Trekking", position = 4)
	default boolean allowFuzzySearch() { return true; }

	@ConfigItem(keyName = "quickFilterMembership", name = "Quick filter membership button",
		description = "Show the membership filter in the world hopper header", position = 5)
	default boolean quickFilterMembership() { return false; }

	@ConfigItem(keyName = "quickFilterLocation", name = "Quick filter location button",
		description = "Show the location filter in the world hopper header", position = 6)
	default boolean quickFilterLocation() { return true; }

	@ConfigItem(keyName = "quickFilterMode", name = "Quick filter mode button",
		description = "Show the mode filter in the world hopper header", position = 7)
	default boolean quickFilterMode() { return true; }

	@ConfigItem(keyName = "quickFilterSearch", name = "Quick filter search button",
		description = "Show the search button in the world hopper header", position = 8)
	default boolean quickFilterSearch() { return true; }

	@ConfigItem(keyName = "quickFilterReset", name = "Quick filter reset button",
		description = "Show the clear filters button in the world hopper header", position = 9)
	default boolean quickFilterReset() { return true; }

	@ConfigItem(keyName = "confirmClearingFilters", name = "Confirm clearing filters",
		description = "Ask before clearing filters with the world hopper header button", position = 10)
	default boolean confirmClearingFilters() { return true; }

	@ConfigItem(keyName = "enableFilterLocks", name = "Enable filter locks",
		description = "Right-click filters to lock their values across presets", position = 11)
	default boolean enableFilterLocks() { return true; }
}
