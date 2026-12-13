package com.kierenboal.worldfilterpresets;

import java.util.function.Predicate;
import net.runelite.api.gameval.InterfaceID;

enum FilterControl
{
	MEMBERSHIP("Membership", InterfaceID.WorldswitcherOptions.FILTER_MEMBER, 0, 1,
		WorldFilterPresetsConfig::quickFilterMembership),
	LOCATION("Location", InterfaceID.WorldswitcherOptions.FILTER_COUNTRY, 1, 1,
		WorldFilterPresetsConfig::quickFilterLocation),
	MODE("Mode", InterfaceID.WorldswitcherOptions.FILTER_THEME, 2, 1,
		WorldFilterPresetsConfig::quickFilterMode),
	SEARCH("Search", InterfaceID.WorldswitcherOptions.SEARCH, 3, PresetCodec.SEARCH_LENGTH,
		WorldFilterPresetsConfig::quickFilterSearch),
	RESET("Clear filters", InterfaceID.WorldswitcherOptions.RESET, 0, 0,
		WorldFilterPresetsConfig::quickFilterReset);

	final String label;
	final int popupWidget;
	final int offset;
	final int length;
	private final Predicate<WorldFilterPresetsConfig> enabled;

	FilterControl(String label, int popupWidget, int offset, int length, Predicate<WorldFilterPresetsConfig> enabled)
	{
		this.label = label;
		this.popupWidget = popupWidget;
		this.offset = offset;
		this.length = length;
		this.enabled = enabled;
	}

	boolean isSelector() { return this == MEMBERSHIP || this == LOCATION || this == MODE; }
	int selectorCategory() { return offset + 1; }
	boolean enabled(WorldFilterPresetsConfig config) { return enabled.test(config); }
	String action() { return isSelector() ? "Filter" : label; }

	boolean configured(int[] filters)
	{
		switch (this)
		{
			case SEARCH: return !WorldActivitySearch.decode(filters).isEmpty();
			case RESET: return MEMBERSHIP.configured(filters) || LOCATION.configured(filters)
				|| MODE.configured(filters) || SEARCH.configured(filters);
			default: return filters[offset] != 0;
		}
	}

	static FilterControl forPopup(int widgetId)
	{
		for (FilterControl control : values())
		{
			if (control.popupWidget == widgetId) { return control; }
		}
		return null;
	}

	static FilterControl forSelector(int category)
	{
		switch (category)
		{
			case 1: return MEMBERSHIP;
			case 2: return LOCATION;
			case 3: return MODE;
			default: return null;
		}
	}
}
