package com.kierenboal.worldfilterpresets;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.runelite.api.Client;
import net.runelite.api.FontTypeFace;
import net.runelite.api.SpriteID;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.JavaScriptCallback;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetPositionMode;
import net.runelite.api.widgets.WidgetSizeMode;
import net.runelite.api.widgets.WidgetTextAlignment;
import net.runelite.api.widgets.WidgetType;

final class WorldFilterButtons
{
	private static final int MAX_BUTTON_SIZE = 18;
	private static final int MIN_BUTTON_SIZE = 14;
	// Nine-slice sprites from the native active and inactive world switcher button backgrounds.
	private static final int CORNER_SIZE = 6;
	private static final int RED_BACKGROUND = 1150;
	private static final int GREY_BACKGROUND = 1141;
	private static final int MAGNIFIER_WIDTH = 29;
	private static final int MAGNIFIER_HEIGHT = 22;
	private static final int ACTIVE_RESET_CROSS = 1430;
	private static final int INACTIVE_RESET_CROSS = 1434;
	private final Client client;
	private final Consumer<FilterControl> click;
	private final Map<FilterControl, QuickButton> quick = new EnumMap<>(FilterControl.class);
	private final Map<FilterControl, Widget> badges = new EnumMap<>(FilterControl.class);
	private Widget hopper;
	private Widget popup;
	private CompactTitle compactTitle;

	WorldFilterButtons(Client client, Consumer<FilterControl> click)
	{
		this.client = client;
		this.click = click;
	}

	boolean visible()
	{
		return visibleWidget(InterfaceID.Worldswitcher.TOP) != null || visibleWidget(InterfaceID.WorldswitcherOptions.TOP) != null;
	}

	void update(WorldFilterPresetsConfig config, boolean selectorsSupported, int[] filters, FilterLocks locks)
	{
		updateHopper(config, selectorsSupported, filters, locks);
		updatePopup(locks);
	}

	private void updateHopper(WorldFilterPresetsConfig config, boolean selectorsSupported, int[] filters, FilterLocks locks)
	{
		Widget top = visibleWidget(InterfaceID.Worldswitcher.TOP);
		if (top == null) { clearHopper(); return; }
		List<FilterControl> shown = new ArrayList<>();
		for (FilterControl filter : FilterControl.values())
		{
			if ((!filter.isSelector() || selectorsSupported) && filter.enabled(config)) { shown.add(filter); }
		}
		Widget title = client.getWidget(InterfaceID.Worldswitcher.TITLE);
		Widget cog = client.getWidget(InterfaceID.Worldswitcher.OPTIONS);
		Widget close = client.getWidget(InterfaceID.Worldswitcher.CLOSE);
		int worldId = client.getWorld();
		if (shown.isEmpty() || title == null || cog == null || close == null || worldId <= 0)
		{
			clearHopper();
			return;
		}

		String world = Integer.toString(worldId);
		FontTypeFace font = title.getFont();
		int titleWidth = font == null ? 24 : Math.max(24, font.getTextWidth(world) + 6);
		int left = cog.getRelativeX() + cog.getWidth() + 3;
		int right = close.getRelativeX() - 3;
		int available = right - left - titleWidth;
		int gap = available >= shown.size() * (MAX_BUTTON_SIZE + 4) ? 4 : 2;
		int size = Math.min(Math.min(MAX_BUTTON_SIZE, top.getHeight() - 2), available / shown.size() - gap);
		if (size < MIN_BUTTON_SIZE) { clearHopper(); return; }

		if (hopper != top || compactTitle.widget != title || !quick.keySet().containsAll(shown)
			|| quick.size() != shown.size() || quick.values().stream().anyMatch(button -> !button.attached(top)))
		{
			clearHopper();
			hopper = top;
			compactTitle = new CompactTitle(title);
			for (FilterControl filter : shown) { quick.put(filter, new QuickButton(top, filter)); }
		}
		int x = left;
		int y = (top.getHeight() - size) / 2;
		for (FilterControl filter : shown)
		{
			quick.get(filter).update(x, y, size, filter.configured(filters), locks != null && locks.contains(filter));
			x += size + gap;
		}
		compactTitle.update(world, x, right - x);
	}

	private void updatePopup(FilterLocks locks)
	{
		Widget top = locks == null ? null : visibleWidget(InterfaceID.WorldswitcherOptions.TOP);
		if (popup != top)
		{
			badges.values().forEach(widget -> remove(popup, widget));
			badges.clear();
			popup = top;
		}
		if (popup == null) { return; }
		for (FilterControl filter : FilterControl.values())
		{
			Widget badge = badges.get(filter);
			Widget button = locks.contains(filter) ? visibleWidget(filter.popupWidget) : null;
			if (button == null)
			{
				if (badge != null) { badge.setHidden(true); }
				continue;
			}
			if (badge == null || popup.getChild(badge.getIndex()) != badge)
			{
				badge = graphic(popup, SpriteID.BANK_PLACEHOLDERS_LOCK);
				badges.put(filter, badge);
			}
			bounds(badge, button.getRelativeX() + button.getWidth() - 17, button.getRelativeY() + 1, 17, 13);
			badge.setHidden(false);
		}
	}

	FilterControl quickControl(int childIndex)
	{
		if (hopper == null || childIndex < 0 || hopper != visibleWidget(InterfaceID.Worldswitcher.TOP)) { return null; }
		for (Map.Entry<FilterControl, QuickButton> entry : quick.entrySet())
		{
			Widget hit = entry.getValue().hit;
			if (hit.getIndex() == childIndex && hopper.getChild(childIndex) == hit) { return entry.getKey(); }
		}
		return null;
	}

	void clear()
	{
		clearHopper();
		updatePopup(null);
	}

	private void clearHopper()
	{
		if (hopper == null) { return; }
		quick.values().forEach(button -> button.removeFrom(hopper));
		quick.clear();
		// An interface can have been replaced between ticks. Restore the title only on its original widget.
		if (client.getWidget(InterfaceID.Worldswitcher.TITLE) == compactTitle.widget) { compactTitle.restore(); }
		compactTitle = null;
		hopper = null;
	}

	private Widget visibleWidget(int id)
	{
		Widget widget = client.getWidget(id);
		return widget == null || widget.isHidden() ? null : widget;
	}

	private static Widget child(Widget parent, int type)
	{
		Widget[] children = parent.getChildren();
		int index = 0;
		while (children != null && index < children.length && children[index] != null) { index++; }
		return parent.createChild(index, type);
	}

	private static Widget graphic(Widget parent, int sprite)
	{
		return child(parent, WidgetType.GRAPHIC).setSpriteId(sprite);
	}

	private static void remove(Widget parent, Widget widget)
	{
		Widget[] children = parent.getChildren();
		if (children != null && widget.getIndex() < children.length && children[widget.getIndex()] == widget)
		{
			children[widget.getIndex()] = null;
		}
	}

	private static void bounds(Widget widget, int x, int y, int width, int height)
	{
		if (widget.getOriginalX() != x || widget.getOriginalY() != y
			|| widget.getOriginalWidth() != width || widget.getOriginalHeight() != height)
		{
			widget.setOriginalX(x).setOriginalY(y).setOriginalWidth(width).setOriginalHeight(height).revalidate();
		}
	}

	private final class QuickButton
	{
		final Widget hit;
		private final List<Widget> sprites = new ArrayList<>();
		private final Widget[] background = new Widget[9];
		private final Widget icon;
		private final Widget cross;
		private final Widget lock;
		private int lastX;
		private int lastY;
		private int lastSize;
		private boolean lastActive;
		private boolean lastLocked;

		QuickButton(Widget parent, FilterControl filter)
		{
			for (int i = 0; i < background.length; i++)
			{
				background[i] = sprite(parent, GREY_BACKGROUND + i);
				// The center and edges tile at native resolution, including at narrow header widths.
				background[i].setSpriteTiling(i / 3 == 1 || i % 3 == 1);
			}
			icon = sprite(parent, filter == FilterControl.SEARCH ? SpriteID.BANK_SEARCH : net.runelite.api.gameval.SpriteID.WORLDSWITCHER_FILTER);
			cross = filter == FilterControl.RESET ? sprite(parent, INACTIVE_RESET_CROSS) : null;
			lock = filter == FilterControl.RESET ? null : sprite(parent, SpriteID.BANK_PLACEHOLDERS_LOCK);
			hit = child(parent, WidgetType.RECTANGLE);
			hit.setOpacity(255).setHasListener(true).setName(filter.isSelector() ? filter.label : "");
			hit.setAction(0, filter.action());
			hit.setOnOpListener((JavaScriptCallback) event -> click.accept(filter));
		}

		private Widget sprite(Widget parent, int id)
		{
			Widget sprite = graphic(parent, id);
			sprites.add(sprite);
			return sprite;
		}

		void update(int x, int y, int size, boolean active, boolean locked)
		{
			if (x == lastX && y == lastY && size == lastSize && active == lastActive && locked == lastLocked) { return; }
			lastX = x;
			lastY = y;
			lastSize = size;
			lastActive = active;
			lastLocked = locked;
			int base = active ? RED_BACKGROUND : GREY_BACKGROUND;
			int edge = CORNER_SIZE;
			int middle = size - edge * 2;
			for (int row = 0; row < 3; row++)
			{
				int offsetY = row == 2 ? size - edge : row * edge;
				for (int column = 0; column < 3; column++)
				{
					int index = row * 3 + column;
					int offsetX = column == 2 ? size - edge : column * edge;
					background[index].setSpriteId(base + index);
					bounds(background[index], x + offsetX, y + offsetY, column == 1 ? middle : edge, row == 1 ? middle : edge);
				}
			}
			int iconSize = ((size - 2) * 9 + 5) / 10;
			int inset = (size - iconSize) / 2;
			if (icon.getSpriteId() == SpriteID.BANK_SEARCH)
			{
				// The sprite has a wide transparent canvas around the round magnifying glass.
				int height = iconSize - 2;
				int width = (height * MAGNIFIER_WIDTH + MAGNIFIER_HEIGHT / 2) / MAGNIFIER_HEIGHT;
				bounds(icon, x + (size - width) / 2 - 1, y + inset, width, height);
			}
			else { bounds(icon, x + inset - 1, y + inset, iconSize + 1, iconSize + 1); }
			if (cross != null)
			{
				cross.setSpriteId(active ? ACTIVE_RESET_CROSS : INACTIVE_RESET_CROSS);
				bounds(cross, x + size - 10, y + size - 10, 10, 10);
			}
			if (lock != null)
			{
				lock.setHidden(!locked);
				bounds(lock, x + size - 13, y, 14, 11);
			}
			bounds(hit, x, y, size, size);
		}

		boolean attached(Widget parent)
		{
			return parent.getChild(hit.getIndex()) == hit && sprites.stream().allMatch(sprite -> parent.getChild(sprite.getIndex()) == sprite);
		}

		void removeFrom(Widget parent)
		{
			remove(parent, hit);
			sprites.forEach(sprite -> remove(parent, sprite));
		}
	}

	private static final class CompactTitle
	{
		final Widget widget;
		private final int x;
		private final int width;
		private final int xMode;
		private final int widthMode;
		private final int alignment;
		private String nativeText;
		private String displayed;

		CompactTitle(Widget widget)
		{
			this.widget = widget;
			x = widget.getOriginalX();
			width = widget.getOriginalWidth();
			xMode = widget.getXPositionMode();
			widthMode = widget.getWidthMode();
			alignment = widget.getXTextAlignment();
			nativeText = widget.getText();
		}

		void update(String text, int start, int available)
		{
			String observed = widget.getText();
			if (!observed.equals(displayed)) { nativeText = observed; }
			displayed = text;
			if (!observed.equals(text)) { widget.setText(text); }
			if (widget.getOriginalX() != start || widget.getOriginalWidth() != available
				|| widget.getXPositionMode() != WidgetPositionMode.ABSOLUTE_LEFT || widget.getWidthMode() != WidgetSizeMode.ABSOLUTE)
			{
				widget.setXPositionMode(WidgetPositionMode.ABSOLUTE_LEFT).setWidthMode(WidgetSizeMode.ABSOLUTE)
					.setOriginalX(start).setOriginalWidth(available).setXTextAlignment(WidgetTextAlignment.CENTER).revalidate();
			}
		}

		void restore()
		{
			if (widget.getText().equals(displayed)) { widget.setText(nativeText.replaceFirst("\\d+(?=\\D*$)", displayed)); }
			widget.setOriginalX(x).setOriginalWidth(width).setXPositionMode(xMode).setWidthMode(widthMode)
				.setXTextAlignment(alignment).revalidate();
		}
	}
}
