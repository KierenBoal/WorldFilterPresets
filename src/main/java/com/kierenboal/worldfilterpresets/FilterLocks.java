package com.kierenboal.worldfilterpresets;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

final class FilterLocks
{
	private final Map<FilterControl, int[]> values = new EnumMap<>(FilterControl.class);

	boolean isEmpty() { return values.isEmpty(); }
	boolean contains(FilterControl filter) { return values.containsKey(filter); }

	void lock(FilterControl filter, int[] applied)
	{
		values.put(filter, Arrays.copyOfRange(applied, filter.offset, filter.offset + filter.length));
	}

	void unlock(FilterControl filter) { values.remove(filter); }

	int[] apply(int[] filters)
	{
		int[] applied = filters.clone();
		values.forEach((filter, value) -> System.arraycopy(value, 0, applied, filter.offset, filter.length));
		return applied;
	}

	String store()
	{
		JsonObject document = new JsonObject();
		values.forEach((filter, value) ->
		{
			JsonArray array = new JsonArray();
			for (int component : value) { array.add(component); }
			document.add(key(filter), array);
		});
		return document.toString();
	}

	static FilterLocks load(String stored)
	{
		FilterLocks locks = new FilterLocks();
		if (stored == null || stored.isBlank()) { return locks; }
		JsonObject document = new JsonParser().parse(stored).getAsJsonObject();
		for (FilterControl filter : FilterControl.values())
		{
			if (filter == FilterControl.RESET || !document.has(key(filter))) { continue; }
			JsonArray array = document.get(key(filter)).getAsJsonArray();
			if (array.size() != filter.length) { throw new IllegalArgumentException("Incorrect filter lock length"); }
			int[] value = new int[filter.length];
			for (int i = 0; i < value.length; i++)
			{
				JsonElement component = array.get(i);
				if (!component.isJsonPrimitive() || !component.getAsJsonPrimitive().isNumber())
				{
					throw new IllegalArgumentException("Invalid filter lock value");
				}
				value[i] = component.getAsBigDecimal().intValueExact();
				if (value[i] < 0) { throw new IllegalArgumentException("Negative filter lock value"); }
			}
			locks.values.put(filter, value);
		}
		return locks;
	}

	private static String key(FilterControl filter) { return filter.name().toLowerCase(Locale.ROOT); }
}
