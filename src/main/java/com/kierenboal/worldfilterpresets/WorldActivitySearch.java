package com.kierenboal.worldfilterpresets;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class WorldActivitySearch
{
	private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz _-";
	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

	private WorldActivitySearch() { }

	static boolean accepts(int character)
	{
		return character < 128 && ALPHABET.indexOf(Character.toLowerCase(character)) >= 0;
	}

	static String decode(int[] filters)
	{
		StringBuilder term = new StringBuilder();
		for (int i = filters.length - PresetCodec.SEARCH_LENGTH; i < filters.length; i++)
		{
			int index = filters[i] - 1;
			if (index >= 0 && index < ALPHABET.length()) { term.append(ALPHABET.charAt(index)); }
		}
		return term.toString();
	}

	static boolean matchesInitials(String term, String activity)
	{
		if (term.isEmpty() || !term.chars().allMatch(c -> c >= 'a' && c <= 'z')) { return false; }
		String lower = activity.toLowerCase(Locale.ROOT);
		Matcher words = WORD.matcher(lower);
		StringBuilder initials = new StringBuilder();
		while (words.find()) { initials.appendCodePoint(lower.codePointAt(words.start())); }
		return initials.indexOf(term) >= 0;
	}
}
