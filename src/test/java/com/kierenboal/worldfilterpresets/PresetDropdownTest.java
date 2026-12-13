package com.kierenboal.worldfilterpresets;

import java.awt.Rectangle;
import java.lang.reflect.Proxy;
import java.util.*;
import net.runelite.api.Client;
import net.runelite.api.FontTypeFace;
import net.runelite.api.ItemComposition;
import net.runelite.api.Point;
import net.runelite.api.ScriptEvent;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.*;
import net.runelite.client.util.Text;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercise real widget construction/listeners against a small in-memory native widget surface. */
public class PresetDropdownTest
{
	private final Surface surface = new Surface();
	private final PresetRepository repository = new PresetRepository(PresetTestSupport.codec(), null, value -> { });
	private final List<Integer> bulk = new ArrayList<>();
	private final List<String> selected = new ArrayList<>();
	private final List<Integer> managed = new ArrayList<>();
	private final PresetDropdown dropdown = new PresetDropdown(surface.client, surface.frame.api, new PresetDropdown.Actions()
	{
		public void select(String id) { selected.add(id); }
		public void add() { }
		public void manage(String id, int op)
		{
			managed.add(op);
			if (op == 8 || op == 9) { repository.move(id, op == 8 ? -1 : 1, false, false); redraw(); }
			if (op == 10) { repository.toggleCog(id); }
		}
		public void bulk(int op) { bulk.add(op); }
	});

	private W header()
	{
		return surface.frame.live().stream().filter(w -> "Open presets".equals(w.actions.get(0)) || "Close presets".equals(w.actions.get(0))).findFirst().get();
	}
	private void open()
	{
		dropdown.update(repository, false, false);
		header().op(1);
		assertTrue(dropdown.isOpen());
	}
	private void redraw() { dropdown.update(repository, false, false); }

	@Test
	public void clickOpensAndClosesImmediately()
	{
		dropdown.update(repository, false, false);
		header().op(1);
		assertTrue(dropdown.isOpen());
		assertEquals(Collections.singletonList(2266), surface.sounds);
		header().op(1);
		assertFalse(dropdown.isOpen());
		header().op(1);
		dropdown.remove();
		assertFalse(dropdown.isOpen());
	}
	private W row(String name)
	{
		return surface.root.live().stream().filter(w -> w.api.getName() != null && name.equals(Text.removeTags(w.api.getName()))).findFirst().get();
	}

	@Test
	public void iconActionsKeepDropdownOpenWhileSearchingAndAfterRedraw()
	{
		repository.add("A", new int[11]);
		open();
		W target = row("A");
		target.op(4);
		assertEquals(Collections.singletonList(4), managed);
		assertTrue(dropdown.isOpen());
		dropdown.holdOpen();
		surface.mouse = new Point(800, 700);
		surface.press = 1;
		dropdown.tick();
		assertTrue(dropdown.isOpen());
		surface.press = 2;
		dropdown.releaseOpen();
		redraw();
		dropdown.tick();
		assertTrue(dropdown.isOpen());
		row("A").op(5);
		assertEquals(Arrays.asList(4, 5), managed);
		assertTrue(dropdown.isOpen());
	}

	@Test
	public void submenuMoveStaysOpenAndReordersImmediately()
	{
		Preset preset = repository.add("A", new int[11]);
		open();
		Rectangle bounds = row("A").api.getBounds();
		surface.mouse = new Point(bounds.x + 5, bounds.y + 5);
		dropdown.updateHover();
		W move = surface.root.live().stream().filter(w -> "Move up".equals(w.actions.get(0))).findFirst().get();
		Rectangle moveBounds = move.api.getBounds();
		surface.mouse = new Point(moveBounds.x + 5, moveBounds.y + 5);
		surface.press = 1;
		move.op(1);
		assertEquals(1, repository.visibleEntries(false, false).indexOf(preset.id));
		dropdown.tick();
		assertTrue(dropdown.isOpen());
		assertTrue(row("A").api.getOriginalY() < row("No filters").api.getOriginalY());
		dropdown.tick();
		assertTrue(dropdown.isOpen());
	}

	@Test
	public void selectedRowIsHighlightedWithoutExtraMarker()
	{
		Preset preset = repository.add("A", new int[11]);
		repository.select(preset.id);
		open();
		W selectedRow = row("A");
		assertTrue(surface.root.live().stream().anyMatch(w -> "A*".equals(w.api.getText())));
		assertEquals(repository.visibleEntries(false, false).size(),
			surface.root.live().stream().filter(w -> ">".equals(w.api.getText())).count());
		assertEquals(0x514830, selectedRow.api.getTextColor());
	}

	@Test
	public void dirtyPresetUsesUnsavedNameInTheCaptionAndSelectedRow()
	{
		int[] saved = new int[11];
		Preset preset = repository.add("A", saved);
		int[] edited = saved.clone();
		edited[1] = 2;
		repository.edit(edited);
		open();
		assertTrue(surface.frame.live().stream().anyMatch(w -> "Unsaved A".equals(w.api.getText())));
		assertEquals(0x514830, row("Unsaved A").api.getTextColor());
		assertEquals("A", repository.find(preset.id).name);
		assertArrayEquals(saved, repository.find(preset.id).filters());

		repository.edit(saved);
		redraw();
		assertEquals(0x514830, row("A").api.getTextColor());
		assertTrue(surface.frame.live().stream().anyMatch(w -> "A".equals(w.api.getText())));

		repository.edit(edited);
		repository.update(repository.find(preset.id).withFilters(edited));
		redraw();
		assertFalse(repository.dirty());
		assertEquals(0x514830, row("A").api.getTextColor());

		repository.edit(saved);
		repository.select(PresetRepository.CLIENT);
		repository.select(preset.id);
		redraw();
		assertEquals(0x514830, row("A").api.getTextColor());
		assertArrayEquals(edited, repository.working());
	}

	@Test
	public void saveAndUpdateActionsAgreeInBothMenus()
	{
		repository.add("Other", new int[11]);
		repository.add("Selected", new int[11]);
		open();
		assertFilterAction("Selected", null);
		assertFilterAction("In-game filter", null);
		assertFilterAction("No filters", null);
		assertFilterAction("Other", "Update with current filters");

		repository.editSortOrder(WorldSortOrder.PLAYERS_DESC);
		redraw();
		assertFilterAction("Unsaved Selected", "Save changes");
		surface.root.live().stream().filter(w -> "Save changes".equals(w.actions.get(0))).findFirst().get().op(1);
		assertEquals(Collections.singletonList(2), managed);
		open();
		row("Other").op(2);
		assertEquals(Arrays.asList(2, 2), managed);
	}

	private void assertFilterAction(String name, String action)
	{
		W row = row(name);
		assertEquals(action, row.actions.get(1));
		row.listener("OnMouseOverListener", 0, 0);
		for (String label : Arrays.asList("Save changes", "Update with current filters"))
		{
			assertEquals(label.equals(action), surface.root.live().stream().anyMatch(w -> label.equals(w.actions.get(0))));
		}
	}

	@Test
	public void hoverSubmenuOpensImmediatelyAndUsesTheSameActions()
	{
		Preset preset = repository.add("A", new int[11]);
		repository.select(PresetRepository.CLIENT);
		open();
		W row = row("A");
		assertTrue(surface.root.live().stream().anyMatch(w -> ">".equals(w.api.getText())));
		Rectangle bounds = row.api.getBounds();
		surface.mouse = new Point(bounds.x + 5, bounds.y + 5);
		assertFalse(surface.root.live().stream().anyMatch(w -> "Rename".equals(w.actions.get(0))));
		row.listener("OnMouseOverListener", 0, 0);
		W rename = surface.root.live().stream().filter(w -> "Rename".equals(w.actions.get(0))).findFirst().get();
		assertTrue(surface.root.live().stream().anyMatch(w -> "Move up".equals(w.actions.get(0))));
		assertTrue(surface.root.live().stream().anyMatch(w -> "Export to clipboard".equals(w.actions.get(0))));
		assertTrue(surface.root.live().stream().anyMatch(w -> "Update with current filters".equals(w.actions.get(0))));
		assertFalse(surface.root.live().stream().anyMatch(w -> "Move down".equals(w.actions.get(0))));
		Rectangle menuRow = rename.api.getBounds();
		surface.mouse = new Point(menuRow.x + 5, menuRow.y + 5);
		row.listener("OnMouseLeaveListener", 0, 0);
		assertEquals(0x625539, row.api.getTextColor());
		dropdown.updateHover();
		surface.mouse = new Point(menuRow.x + menuRow.width + 10, menuRow.y + 5);
		dropdown.updateHover();
		assertTrue(surface.root.live().stream().anyMatch(w -> "Rename".equals(w.actions.get(0))));
		surface.mouse = new Point(menuRow.x + menuRow.width + 50, menuRow.y + 5);
		dropdown.updateHover();
		assertFalse(surface.root.live().stream().anyMatch(w -> "Rename".equals(w.actions.get(0))));
		assertEquals(0x302b22, row.api.getTextColor());
		surface.mouse = new Point(bounds.x + 5, bounds.y + 5);
		dropdown.updateHover();
		W use = surface.root.live().stream().filter(w -> "Use".equals(w.actions.get(0)) && w.api.getName() == null).findFirst().get();
		use.op(1);
		assertEquals(Collections.singletonList(preset.id), selected);
		assertFalse(dropdown.isOpen());
		assertFalse(surface.root.live().stream().anyMatch(w -> "Rename".equals(w.actions.get(0))));
	}

	@Test
	public void changingHoveredRowSwitchesSubmenuAndRedrawRemovesIt()
	{
		open();
		Rectangle first = row("In-game filter").api.getBounds();
		Rectangle second = row("No filters").api.getBounds();
		surface.mouse = new Point(first.x + 5, first.y + 5);
		dropdown.updateHover();
		surface.mouse = new Point(second.x + 5, second.y + 5);
		row("No filters").listener("OnMouseOverListener", 0, 0);
		assertTrue(surface.root.live().stream().anyMatch(w -> "Show in cog menu: <col=00ff00>On</col>".equals(w.actions.get(0))));
		assertEquals(0x514830, row("In-game filter").api.getTextColor());
		assertEquals(0x625539, row("No filters").api.getTextColor());
		dropdown.update(repository, false, false);
		assertFalse(surface.root.live().stream().anyMatch(w -> "Show in cog menu: <col=00ff00>On</col>".equals(w.actions.get(0))));
	}

	@Test
	public void expandedHeaderRetainsManagementActionsAndClose()
	{
		repository.add("A", new int[11]);
		open();
		assertEquals("", header().api.getName());
		assertEquals("Close presets", header().actions.get(0));
		assertEquals("Import from clipboard", header().actions.get(1));
		assertEquals("Export all presets", header().actions.get(2));
		assertEquals("Delete all presets", header().actions.get(3));
		header().op(2);
		assertFalse(dropdown.isOpen());
		assertEquals("Open presets", header().actions.get(0));
		assertEquals("", header().api.getName());
		assertEquals(Collections.singletonList(2), bulk);
	}

	@Test
	public void builtInsAndCustomsRespectTenNativeActionSlots()
	{
		Preset preset = repository.add("A", new int[11]);
		open();
		W builtIn = row("In-game filter");
		assertNull(builtIn.actions.get(1)); // No Save/Rename/Icon/Export/Delete for built-ins.
		assertNull(builtIn.actions.get(6));
		assertNull(builtIn.actions.get(7)); // First visible row cannot move up.
		assertEquals("Move down", builtIn.actions.get(8));
		assertTrue(builtIn.actions.get(9).contains("On"));
		W custom = row("A");
		assertEquals("<col=ffff00>A</col>", custom.api.getName());
		assertEquals("<col=ffff00>In-game filter</col>", builtIn.api.getName());
		assertEquals("Delete", custom.actions.get(6));
		assertEquals("Move up", custom.actions.get(7));
		assertNull(custom.actions.get(8));
		assertTrue(custom.actions.keySet().stream().allMatch(i -> i >= 0 && i < 10));
		custom.op(10);
		assertFalse(repository.showInCogMenu(preset.id));
		assertTrue(dropdown.isOpen());
		builtIn.op(1);
		assertEquals(Collections.singletonList(PresetRepository.CLIENT), selected);
		assertFalse(dropdown.isOpen());
	}

	@Test
	public void keepsCompactHeaderAndPopupTheSameWidthAndRestoresNativeTitleOnRemoval()
	{
		open();
		assertEquals(210, header().api.getWidth());
		assertEquals(7, header().api.getOriginalX());
		assertEquals(7, header().api.getOriginalY());
		assertEquals(21, header().api.getHeight());
		assertEquals("World Switcher/Filter Config", surface.title.api.getText());
		assertEquals(WidgetTextAlignment.CENTER, surface.title.api.getXTextAlignment());
		assertEquals(header().api.getOriginalX() + header().api.getWidth() + 10, surface.title.api.getOriginalX());
		assertEquals(surface.frame.api.getWidth() - 36,
			surface.title.api.getOriginalX() + surface.title.api.getOriginalWidth());
		W popup = surface.root.live().stream().filter(w -> w.api.getType() == WidgetType.RECTANGLE).findFirst().get();
		assertEquals(header().api.getWidth(), popup.api.getWidth());
		assertTrue(popup.api.getNoClickThrough());
		assertTrue(surface.root.api.getBounds().contains(popup.api.getBounds()));
		assertTrue(row("No filters").api.getNoClickThrough());
		assertEquals(17, row("No filters").api.getHeight());
		dropdown.remove();
		assertEquals("Configure World Switcher", surface.title.api.getText());
		assertEquals(480, surface.title.api.getOriginalWidth());
		assertEquals(0, surface.title.api.getOriginalX());
		assertEquals(1, surface.frame.live().size());
		assertEquals(1, surface.root.live().size()); // The native frame remains.
	}

	@Test
	public void addNewHasAlignedTextAndFullRowHoverHighlight()
	{
		open();
		W add = surface.root.live().stream().filter(w -> "Add new preset".equals(w.actions.get(0))).findFirst().get();
		W label = surface.root.live().stream().filter(w -> "+ Add new".equals(w.api.getText())).findFirst().get();
		W normalLabel = surface.root.live().stream().filter(w -> "In-game filter*".equals(w.api.getText())).findFirst().get();
		assertEquals(4, label.api.getOriginalX() - add.api.getOriginalX());
		assertEquals(normalLabel.api.getOriginalX(), label.api.getOriginalX());
		assertEquals(0x302b22, add.api.getTextColor());
		add.listener("OnMouseOverListener", 0, 0);
		assertEquals(0x625539, add.api.getTextColor());
		add.listener("OnMouseLeaveListener", 0, 0);
		assertEquals(0x302b22, add.api.getTextColor());
	}

	@Test
	public void scrollingHundredsOfPresetsDoesNotGrowWidgetArrayOrMoveAddRow()
	{
		List<Preset> incoming = new ArrayList<>();
		Preset seed = repository.add("Seed", new int[11]);
		for (int i = 0; i < 500; i++) { incoming.add(seed.withName("Preset " + i)); }
		repository.applyImport(repository.previewImport(incoming));
		open();
		int length = surface.root.children.length;
		int addY = surface.root.live().stream().filter(w -> "+ Add new".equals(w.api.getText())).findFirst().get().api.getOriginalY();
		for (int i = 0; i < 100; i++)
		{
			W target = surface.root.live().stream().filter(w -> "Use".equals(w.actions.get(0))).findFirst().get();
			target.wheel(1);
		}
		assertEquals(length, surface.root.children.length);
		assertEquals(addY, surface.root.live().stream().filter(w -> "+ Add new".equals(w.api.getText())).findFirst().get().api.getOriginalY());
		assertTrue(surface.root.live().size() < 40);
		dropdown.close();
		assertEquals(1, surface.root.live().size());
	}

	@Test
	public void resizesClosedHeaderAndRejectsCallbacksAfterRemoval()
	{
		open();
		W old = row("No filters");
		dropdown.close();
		surface.frame.api.setOriginalWidth(300);
		dropdown.tick();
		assertTrue(header().api.getWidth() < 210);
		dropdown.remove();
		old.op(1);
		assertTrue(selected.isEmpty());
	}

	@Test
	public void itemIconsUseInventorySpriteDimensionsAndSearchNonTradeables()
	{
		W icon = new W(null);
		PresetItemIcons.configure(icon.api, 4151, 32);
		assertEquals(WidgetType.GRAPHIC, icon.api.getType());
		assertEquals(36, icon.api.getWidth());
		assertEquals(32, icon.api.getHeight());
		assertEquals(4151, icon.api.getItemId());
		assertEquals(ItemQuantityMode.NEVER, icon.api.getItemQuantityMode());
		PresetItemIcons.configure(icon.api, 4151, 20);
		assertEquals(22, icon.api.getWidth());
		ItemComposition item = proxy(ItemComposition.class, (method, args) ->
		{
			if (method.equals("getName")) { return "Fire cape"; }
			if (method.equals("getNote") || method.equals("getPlaceholderTemplateId")) { return -1; }
			return null; // isGeTradeable defaults false.
		});
		assertTrue(PresetItemIcons.searchable(item, "cape"));
		ItemComposition placeholder = proxy(ItemComposition.class, (method, args) -> method.equals("getName") ? "Fire cape" : method.equals("getNote") ? -1 : null);
		assertFalse(PresetItemIcons.searchable(placeholder, "cape"));
	}

	@Test
	public void quickButtonsFitBesideTheCogWorldNumberAndCloseAtFixedWidth()
	{
		HopperSurface hopper = new HopperSurface();
		List<FilterControl> clicked = new ArrayList<>();
		WorldFilterButtons buttons = new WorldFilterButtons(hopper.client, clicked::add);
		WorldFilterPresetsConfig defaults = new WorldFilterPresetsConfig() { };
		buttons.update(defaults, true, new int[11], null);
		assertEquals(Arrays.asList(FilterControl.LOCATION, FilterControl.MODE, FilterControl.SEARCH, FilterControl.RESET), hopper.quickControls(buttons));
		assertEquals("302", hopper.title.api.getText());
		W search = hopper.hits().get(2);
		int searchX = search.api.getOriginalX();
		W magnifier = hopper.top.live().stream().filter(w -> w.api.getSpriteId() == net.runelite.api.SpriteID.BANK_SEARCH).findFirst().get();
		assertEquals(18, search.api.getWidth());
		assertEquals(searchX, magnifier.api.getOriginalX());
		assertEquals(search.api.getOriginalY() + 2, magnifier.api.getOriginalY());
		assertEquals(16, magnifier.api.getWidth());
		assertEquals(12, magnifier.api.getHeight());
		W location = hopper.hits().get(0);
		W funnel = hopper.top.live().stream().filter(w -> w.api.getSpriteId() == net.runelite.api.gameval.SpriteID.WORLDSWITCHER_FILTER
			&& w.api.getOriginalX() == location.api.getOriginalX() + 1).findFirst().get();
		assertEquals(18, location.api.getWidth());
		assertEquals(15, funnel.api.getWidth());
		assertEquals(15, funnel.api.getHeight());
		W corner = hopper.top.live().stream().filter(w -> w.api.getSpriteId() == 1141 && w.api.getOriginalX() == searchX).findFirst().get();
		assertEquals(6, corner.api.getWidth());
		assertEquals(6, corner.api.getHeight());
		assertFalse(corner.api.getSpriteTiling());
		W edge = hopper.top.live().stream().filter(w -> w.api.getSpriteId() == 1142 && w.api.getOriginalX() == searchX + 6).findFirst().get();
		assertTrue(edge.api.getSpriteTiling());

		buttons.update(new WorldFilterPresetsConfig()
		{
			@Override public boolean quickFilterMembership() { return true; }
		}, true, new int[11], null);
		assertEquals(Arrays.asList(FilterControl.values()), hopper.quickControls(buttons));
		int previousRight = hopper.cog.api.getWidth();
		for (W control : hopper.hits())
		{
			assertTrue(control.api.getOriginalX() > previousRight);
			previousRight = control.api.getOriginalX() + control.api.getWidth();
			control.op(1);
		}
		assertEquals(Arrays.asList(FilterControl.values()), clicked);
		assertTrue(previousRight < hopper.title.api.getOriginalX());
		assertTrue(hopper.title.api.getOriginalX() + hopper.title.api.getWidth() < hopper.close.api.getRelativeX());

		hopper.close.api.setOriginalX(124);
		buttons.update(defaults, true, new int[11], null);
		W narrowMagnifier = hopper.top.live().stream().filter(w -> w.api.getSpriteId() == net.runelite.api.SpriteID.BANK_SEARCH).findFirst().get();
		assertEquals(11, narrowMagnifier.api.getHeight());
		assertTrue(hopper.top.live().stream().anyMatch(w -> w.api.getSpriteId() == net.runelite.api.gameval.SpriteID.WORLDSWITCHER_FILTER
			&& w.api.getHeight() == narrowMagnifier.api.getHeight() + 3));

		hopper.world = 327;
		buttons.update(defaults, true, new int[11], null);
		assertEquals("327", hopper.title.api.getText());
		buttons.update(new WorldFilterPresetsConfig()
		{
			@Override public boolean quickFilterLocation() { return false; }
			@Override public boolean quickFilterMode() { return false; }
			@Override public boolean quickFilterSearch() { return false; }
			@Override public boolean quickFilterReset() { return false; }
		}, true, new int[11], null);
		assertEquals("Current world - 327", hopper.title.api.getText());
		assertEquals(1, hopper.top.live().size());
		assertSame(hopper.other.api, hopper.top.api.getChild(0));
	}

	@Test
	public void resetColorAndPadlocksUpdateOnBothWidgetSurfaces()
	{
		HopperSurface hopper = new HopperSurface();
		WorldFilterButtons buttons = new WorldFilterButtons(hopper.client, ignored -> { });
		WorldFilterPresetsConfig settings = new WorldFilterPresetsConfig() { };
		int[] location = {0, 7, 0, 0, 0, 0, 0, 0, 0, 0, 0};
		FilterLocks locks = new FilterLocks();
		locks.lock(FilterControl.LOCATION, location);
		buttons.update(settings, true, location, locks);
		List<W> hits = hopper.hits();
		W reset = hits.get(3);
		assertTrue(hopper.hasSpriteAt(hopper.top, 1150, hits.get(0).api.getOriginalX()));
		assertTrue(hopper.hasSpriteAt(hopper.top, 1141, hits.get(1).api.getOriginalX()));
		assertTrue(hopper.hasSpriteAt(hopper.top, 1141, hits.get(2).api.getOriginalX()));
		assertTrue(hopper.hasSpriteAt(hopper.top, 1150, reset.api.getOriginalX()));
		assertTrue(hopper.hasSpriteAt(hopper.top, 1430, reset.api.getOriginalX() + reset.api.getWidth() - 10));
		assertTrue(hopper.hasVisiblePadlock(hopper.top));
		assertTrue(hopper.hasVisiblePadlock(hopper.popup));

		// The cache rebuilds each popup button's children when a filter changes.
		hopper.popupLocation.children = new Widget[0];
		buttons.update(settings, true, location, locks);
		assertTrue(hopper.hasVisiblePadlock(hopper.popup));
		buttons.update(settings, true, new int[11], null);
		assertTrue(hopper.hasSpriteAt(hopper.top, 1141, hits.get(0).api.getOriginalX()));
		assertTrue(hopper.hasSpriteAt(hopper.top, 1141, reset.api.getOriginalX()));
		assertTrue(hopper.hasSpriteAt(hopper.top, 1434, reset.api.getOriginalX() + reset.api.getWidth() - 10));
		assertFalse(hopper.hasVisiblePadlock(hopper.top));
		assertFalse(hopper.hasVisiblePadlock(hopper.popup));
	}

	private static final class HopperSurface
	{
		final W top = new W(null);
		final W title = new W(top);
		final W cog = new W(top);
		final W close = new W(top);
		final W other = top.create(0, WidgetType.GRAPHIC);
		final W popup = new W(null);
		final W popupLocation = new W(popup);
		final Map<Integer, W> widgets = new HashMap<>();
		final Client client;
		int world = 302;

		HopperSurface()
		{
			top.api.setOriginalWidth(187).setOriginalHeight(22);
			title.api.setText("Current world - 302");
			cog.api.setOriginalWidth(22);
			close.api.setOriginalX(165).setOriginalWidth(22);
			popupLocation.api.setOriginalX(98).setOriginalWidth(34);
			widgets.put(InterfaceID.Worldswitcher.TOP, top);
			widgets.put(InterfaceID.Worldswitcher.TITLE, title);
			widgets.put(InterfaceID.Worldswitcher.OPTIONS, cog);
			widgets.put(InterfaceID.Worldswitcher.CLOSE, close);
			widgets.put(InterfaceID.WorldswitcherOptions.TOP, popup);
			widgets.put(InterfaceID.WorldswitcherOptions.FILTER_COUNTRY, popupLocation);
			client = proxy(Client.class, (method, args) ->
			{
				if (method.equals("getWorld")) { return world; }
				W widget = method.equals("getWidget") ? widgets.get((int) args[0]) : null;
				return widget == null ? null : widget.api;
			});
		}

		List<W> hits()
		{
			List<W> hits = new ArrayList<>();
			for (W widget : top.live()) { if (widget.actions.containsKey(0)) { hits.add(widget); } }
			return hits;
		}

		List<FilterControl> quickControls(WorldFilterButtons buttons)
		{
			List<FilterControl> controls = new ArrayList<>();
			for (W hit : hits()) { controls.add(buttons.quickControl(hit.index)); }
			return controls;
		}

		boolean hasVisiblePadlock(W row)
		{
			return row.live().stream().anyMatch(widget -> widget.api.getSpriteId() == net.runelite.api.SpriteID.BANK_PLACEHOLDERS_LOCK
				&& !widget.api.isHidden());
		}

		boolean hasSpriteAt(W row, int sprite, int x)
		{
			return row.live().stream().anyMatch(widget -> widget.api.getSpriteId() == sprite && widget.api.getOriginalX() == x);
		}
	}

	private interface Call { Object invoke(String method, Object[] args); }
	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Call call)
	{
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) ->
		{
			if (method.getName().equals("equals")) { return object == args[0]; }
			if (method.getName().equals("hashCode")) { return System.identityHashCode(object); }
			Object value = call.invoke(method.getName(), args == null ? new Object[0] : args);
			if (method.getReturnType() == void.class) { return null; }
			if (value != null) { return value; }
			if (method.getReturnType() == boolean.class) { return false; }
			if (method.getReturnType() == int.class) { return 0; }
			if (method.getReturnType() == long.class) { return 0L; }
			return null;
		});
	}

	private static final class Surface
	{
		final W root = new W(null);
		final W frame;
		final W title;
		final Client client;
		Point mouse = new Point(0, 0);
		long press;
		final List<Integer> sounds = new ArrayList<>();
		Surface()
		{
			root.api.setOriginalX(20).setOriginalY(30).setOriginalWidth(480).setOriginalHeight(300);
			frame = root.create(0, WidgetType.LAYER);
			frame.api.setOriginalWidth(480).setOriginalHeight(300);
			title = frame.create(0, WidgetType.TEXT);
			title.api.setText("Configure World Switcher").setOriginalWidth(480).setOriginalHeight(32);
			client = proxy(Client.class, (method, args) ->
			{
				if (method.equals("playSoundEffect")) { sounds.add((int) args[0]); }
				if (method.equals("getWidget")) { return (int) args[0] == InterfaceID.WorldswitcherOptions.FRAME ? frame.api : root.api; }
				if (method.equals("getCanvasWidth")) { return 1000; }
				if (method.equals("getCanvasHeight")) { return 800; }
				if (method.equals("getItemCount")) { return 40000; }
				if (method.equals("getMouseCanvasPosition")) { return mouse; }
				if (method.equals("getMouseLastPressedMillis")) { return press; }
				return null;
			});
		}
	}

	private static final class W
	{
		final Widget api;
		final W parent;
		final Map<String, Object> props = new HashMap<>();
		final Map<Integer, String> actions = new HashMap<>();
		Widget[] children = new Widget[0];
		final List<W> created = new ArrayList<>();
		int index;
		W(W parent)
		{
			this.parent = parent;
			api = proxy(Widget.class, this::call);
		}
		W create(int index, int type)
		{
			if (index < 0) { index = children.length; }
			if (index >= children.length) { children = Arrays.copyOf(children, index + 1); }
			W child = new W(this); child.index = index; child.props.put("Type", type);
			children[index] = child.api; created.add(child); return child;
		}
		List<W> live()
		{
			List<W> result = new ArrayList<>();
			for (W child : created) { if (child.index < children.length && children[child.index] == child.api) { result.add(child); } }
			return result;
		}
		void op(int op) { listener("OnOpListener", op, 0); }
		void wheel(int delta) { listener("OnScrollWheelListener", 0, delta); }
		void listener(String name, int op, int delta)
		{
			Object[] args = (Object[]) props.get(name);
			((JavaScriptCallback) args[0]).run(proxy(ScriptEvent.class, (method, values) -> method.equals("getOp") ? op : method.equals("getMouseY") ? delta : null));
		}
		private Object call(String method, Object[] args)
		{
			if (method.equals("createChild")) { return create((int) args[0], (int) args[1]).api; }
			if (method.equals("getChildren")) { return children; }
			if (method.equals("getDynamicChildren")) { return Arrays.stream(children).filter(Objects::nonNull).toArray(Widget[]::new); }
			if (method.equals("getChild")) { int i = (int) args[0]; return i < children.length ? children[i] : null; }
			if (method.equals("getIndex")) { return index; }
			if (method.equals("setAction")) { actions.put((int) args[0], (String) args[1]); return api; }
			if (method.startsWith("set") && args.length == 1) { props.put(method.substring(3), args[0]); return api; }
			if (method.equals("getWidth")) { return props.get("OriginalWidth"); }
			if (method.equals("getHeight")) { return props.get("OriginalHeight"); }
			if (method.equals("getRelativeX")) { return props.get("OriginalX"); }
			if (method.equals("getRelativeY")) { return props.get("OriginalY"); }
			if (method.equals("isHidden")) { return props.get("Hidden"); }
			if (method.equals("getText")) { return props.getOrDefault("Text", ""); }
			if (method.equals("getCanvasLocation"))
			{
				Point origin = parent == null ? new Point(0, 0) : parent.api.getCanvasLocation();
				return new Point(origin.getX() + (int) props.getOrDefault("OriginalX", 0), origin.getY() + (int) props.getOrDefault("OriginalY", 0));
			}
			if (method.equals("getBounds")) { Point p = api.getCanvasLocation(); return new Rectangle(p.getX(), p.getY(), api.getWidth(), api.getHeight()); }
			if (method.equals("contains")) { Point p = (Point) args[0]; return api.getBounds().contains(p.getX(), p.getY()); }
			if (method.equals("getFont")) { return proxy(FontTypeFace.class, (m, a) -> m.equals("getTextWidth") ? ((String) a[0]).length() * 6 : null); }
			if (method.startsWith("get")) { return props.get(method.substring(3)); }
			return null;
		}
	}
}
