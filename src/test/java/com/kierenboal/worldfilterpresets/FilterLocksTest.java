package com.kierenboal.worldfilterpresets;

import org.junit.Test;
import static org.junit.Assert.*;

public class FilterLocksTest
{
	@Test
	public void profileRoundTripPreservesAnEmptyMaskAndAllSearchPositions()
	{
		int[] captured = {0, 0, 0, 17, 25, 30, 28, 38, 29, 20, 32};
		FilterLocks locks = new FilterLocks();
		locks.lock(FilterControl.LOCATION, captured);
		locks.lock(FilterControl.SEARCH, captured);
		captured[1] = 1503;
		captured[3] = 1;

		FilterLocks restored = FilterLocks.load(locks.store());
		assertTrue(restored.contains(FilterControl.LOCATION));
		assertTrue(restored.contains(FilterControl.SEARCH));
		assertArrayEquals(new int[]{0, 0, 0, 17, 25, 30, 28, 38, 29, 20, 32}, restored.apply(captured));
		assertTrue(FilterLocks.load(null).isEmpty());
		assertEquals(1503, captured[1]);
		assertEquals(1, captured[3]);

		restored.unlock(FilterControl.LOCATION);
		restored.unlock(FilterControl.SEARCH);
		assertTrue(FilterLocks.load(restored.store()).isEmpty());
		assertArrayEquals(captured, restored.apply(captured));
	}

	@Test
	public void buttonActivityUsesTheAppliedMasksAndSearch()
	{
		FilterLocks locks = new FilterLocks();
		int[] filters = {0, 1503, 0, 17, 0, 0, 0, 0, 0, 0, 0};
		assertTrue(FilterControl.LOCATION.configured(filters));
		assertTrue(FilterControl.SEARCH.configured(filters));
		assertTrue(FilterControl.RESET.configured(filters));

		locks.lock(FilterControl.LOCATION, new int[11]);
		assertTrue(FilterControl.RESET.configured(locks.apply(filters)));
		locks.lock(FilterControl.SEARCH, new int[11]);
		assertFalse(FilterControl.RESET.configured(locks.apply(filters)));
	}
}
