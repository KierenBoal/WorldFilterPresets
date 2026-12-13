package com.kierenboal.worldfilterpresets;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Collections;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.Provides;
import net.runelite.api.ChatMessageType;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.KeyListener;
import java.awt.event.KeyEvent;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.MenuAction;
import net.runelite.api.Menu;
import net.runelite.api.MenuEntry;
import net.runelite.api.Player;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.WidgetNode;
import net.runelite.api.events.*;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.*;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.chatbox.ChatboxPanelManager;
import net.runelite.client.game.chatbox.ChatboxTextInput;
import net.runelite.client.game.chatbox.ChatboxTextMenuInput;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.util.Text;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;

@Slf4j
@PluginDescriptor(name = "World Filter Presets")
public class WorldFilterPresetsPlugin extends Plugin
{
	private static final String GROUP = "worldfilterpresets";
	private static final String LOCKS_KEY = "filterLocks";
	private static final int[] MASKS = {VarbitID.WORLDSWITCHER_FILTER_MEMBER, VarbitID.WORLDSWITCHER_FILTER_COUNTRY,
		VarbitID.WORLDSWITCHER_FILTER_THEME};
	// The sixth character uses legacy varc 212 in the native search scripts.
	private static final int[] SEARCH = {1157, 1158, 1159, 1160, 1161, 212, 1162, 1163};
	private static final int REBUILD = 892;
	private static final int REFRESH = 891;
	private static final int CHECKBOX = 7292;
	private static final int COMMIT_SEARCH = 7330;
	private static final int SELECTOR = 7288;
	private static final int SELECTOR_REFRESH = 7287;
	private static final int SELECTOR_INIT = 7286;
	private static final int INIT_MODAL_FADER = 4206;
	private static final int NATIVE_FILTER_PREDICATE = 7295;
	private static final int FILTER_BUTTON = 7283;
	private static final int WORLD_SWITCHER_FILTERS_INIT_BUTTON = 7279;
	private static final int WORLD_SWITCHER_FILTER_SEARCH_REFRESH = 7280;
	private static final int WORLD_SWITCHER_LIST_SEARCH_REFRESH = 7272;
	// Cache signatures for scripts whose arguments or filter semantics this plugin relies on.
	private static final int[][] SCRIPT_SIGNATURES = {
		{REBUILD, 0xec9da9f3}, {REFRESH, 0x1929244a}, {CHECKBOX, 0xd97607c5},
		{COMMIT_SEARCH, 0x150f610e}, {SELECTOR, 0xeb371911}, {FILTER_BUTTON, 0x93e47447},
		{7282, 0x2d339af9}, {SELECTOR_REFRESH, 0x5ea87359},
		{WORLD_SWITCHER_FILTERS_INIT_BUTTON, 0x3ac93dce},
		{WORLD_SWITCHER_FILTER_SEARCH_REFRESH, 0xb858bfe8},
		{WORLD_SWITCHER_LIST_SEARCH_REFRESH, 0xb887ad54}
	};

	@Inject private Client client;
	@Inject private Gson gson;
	@Inject private ClientThread clientThread;
	@Inject private ConfigManager config;
	@Inject private ChatboxPanelManager chatbox;
	@Inject private ItemManager items;

	@Inject private WorldFilterPresetsConfig settings;
	@Inject private KeyManager keyManager;
	@Inject private TooltipManager tooltipManager;
	private PresetCodec codec;
	private final PresetClipboard clipboard = new PresetClipboard();
	private final PresetPrompts prompts = new PresetPrompts();
	private PresetRepository repository;
	private FilterLocks filterLocks = new FilterLocks();
	private WorldFilterButtons filterButtons;
	private volatile PresetDropdown dropdown;
	private volatile WidgetNode quickSelector;
	private int quickSelectorHost;
	private int quickCategory;
	private int originalQuickCategory = -1;
	private boolean openingQuickSelector;
	private boolean quickSelectorSupported;
	private boolean fuzzySearchSupported;
	private String fuzzyTerm = "";
	private ChatboxTextInput quickSearch;
	private ChatboxTextMenuInput resetPrompt;
	private LocalPoint resetOrigin;
	private final KeyListener escapeListener = new KeyListener()
	{
		public void keyTyped(KeyEvent event) { }
		public void keyReleased(KeyEvent event) { }
		public void keyPressed(KeyEvent event)
		{
			PresetDropdown current = dropdown;
			WidgetNode selector = quickSelector;
			if (event.getKeyCode() != KeyEvent.VK_ESCAPE) { return; }
			if (selector != null)
			{
				event.consume();
				dispatch(session, () -> { if (quickSelector == selector) { closeQuickSelector(); } });
			}
			else if (current != null && current.isOpen())
			{
				event.consume();
				dispatch(session, () -> { if (dropdown == current) { current.close(); } });
			}
		}
	};
	private volatile boolean running;
	private boolean supported;
	private boolean refreshQueued;
	private volatile int session;
	private WorldSortOrder currentWorldSort = WorldSortOrder.DEFAULT;
	private boolean worldSortKnown;
	private boolean worldSortPending;
	// Unlike prompt sessions, startup notifications survive the initial LOGIN_SCREEN transition.
	private volatile int messageSession;
	private int scopedScript = -1;
	private int[] scopedFilters;
	private int[] originalMasks;
	private final Map<Integer, Object> originalSearch = new HashMap<>();

	@Provides
	WorldFilterPresetsConfig provideConfig(ConfigManager manager)
	{
		return manager.getConfig(WorldFilterPresetsConfig.class);
	}

	@Override
	protected void startUp()
	{
		codec = new PresetCodec(gson);
		running = true;
		keyManager.registerKeyListener(escapeListener);
		clientThread.invokeLater(() ->
		{
			if (!running)
			{
				return true;
			}
			if (client.getIndexScripts() == null)
			{
				return false;
			}
			for (int[] signature : SCRIPT_SIGNATURES)
			{
				byte[] script = client.getIndexScripts().loadData(signature[0], 0);
				if (script == null)
				{
					return false;
				}
				if (Arrays.hashCode(script) != signature[1])
				{
					log.warn("Unsupported world switcher script {}", signature[0]);
					return true;
				}
			}
			quickSelectorSupported = hasScriptSignature(SELECTOR_INIT, 0xb0ea3875)
				&& hasScriptSignature(INIT_MODAL_FADER, 0x8532645d) && hasScriptSignature(612, 0x869f1458);
			fuzzySearchSupported = hasScriptSignature(NATIVE_FILTER_PREDICATE, 0xfea377c)
				&& hasScriptSignature(7329, 0x958a3744);
			supported = true;
			filterButtons = new WorldFilterButtons(client, this::clickQuickButton);
			restoreSelection();
			refresh();
			return true;
		});
	}

	private boolean hasScriptSignature(int id, int expected)
	{
		byte[] script = client.getIndexScripts().loadData(id, 0);
		if (script != null && Arrays.hashCode(script) == expected) { return true; }
		log.warn("Unsupported optional world switcher script {}", id);
		return false;
	}

	@Override
	protected void shutDown()
	{
		running = false;
		keyManager.unregisterKeyListener(escapeListener);
		clientThread.invoke(() ->
		{
			reset();
			filterButtons = null;
			refresh();
			supported = false;
		});
	}

	private void reset()
	{
		restoreScope();
		refreshQueued = false;
		closeQuickFilters();
		messageSession++;
		prompts.invalidate();
		removeHeader();
		if (filterButtons != null) { filterButtons.clear(); }
		session++;
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged event)
	{
		clientThread.invokeLater(() ->
		{
			reset();
			restoreSelection();
			refresh();
		});
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			refreshQueued = false;
			closeQuickFilters();
			prompts.invalidate();
			session++;
			removeHeader();
			if (filterButtons != null) { filterButtons.clear(); }
		}
		else if (event.getGameState() == GameState.LOGGED_IN)
		{
			queueRefresh();
		}
	}

	private void restoreSelection()
	{
		try
		{
			filterLocks = FilterLocks.load(config.getConfiguration(GROUP, LOCKS_KEY));
		}
		catch (IllegalArgumentException | IllegalStateException | ArithmeticException | JsonParseException ex)
		{
			filterLocks = new FilterLocks();
			log.warn("Unable to read saved world filter locks", ex);
		}
		try
		{
			repository = new PresetRepository(codec, config.getConfiguration(GROUP, "presets"),
				value -> config.setConfiguration(GROUP, "presets", value), currentWorldSort());
			worldSortPending = repository.find(repository.selected()) != null;
		}
		catch (IllegalArgumentException ex)
		{
			// Keep the damaged document available for recovery; do not overwrite it on load.
			log.warn("Unable to read world presets", ex);
			repository = new PresetRepository(codec, null, value -> config.setConfiguration(GROUP, "presets", value), currentWorldSort());
			worldSortPending = false;
			message("Unable to load saved presets: " + ex.getMessage());
		}
	}

	private int[] baseFilters()
	{
		int[] working = repository.working();
		return working == null ? readFilters() : working;
	}

	private int[] effectiveFilters()
	{
		int[] base = baseFilters();
		return hasActiveLocks() ? filterLocks.apply(base) : base;
	}

	private boolean hasActiveLocks()
	{
		return !filterLocks.isEmpty() && settings.enableFilterLocks();
	}

	private boolean isLocked(FilterControl filter)
	{
		return filterLocks.contains(filter) && settings.enableFilterLocks();
	}

	private boolean canEdit(FilterControl filter)
	{
		if (!isLocked(filter)) { return true; }
		reportLocked(filter);
		return false;
	}

	private void reportLocked(FilterControl filter)
	{
		String name = filter == FilterControl.SEARCH ? "Search" : filter.label + " filter";
		message(name + " is locked. Right-click the filter and choose Unlock.");
	}

	private void setFilterLocked(FilterControl filter, boolean locked)
	{
		if (!settings.enableFilterLocks() || isLocked(filter) == locked) { return; }
		if (locked) { filterLocks.lock(filter, effectiveFilters()); }
		else { filterLocks.unlock(filter); }
		config.setConfiguration(GROUP, LOCKS_KEY, filterLocks.store());
		queueRefresh();
	}

	private void save(String id)
	{
		Preset preset = repository.find(id);
		if (preset != null)
		{
			repository.update(preset.withFilters(baseFilters()).withSortOrder(repository.workingSortOrder()));
			updateHeader();
		}
	}

	private void select(String id)
	{
		client.playSoundEffect(2266);
		if (prompts.pending()) { return; }
		if (repository.selected().equals(id)) { return; }
		PresetRepository current = repository;
		leave(() ->
		{
			if (repository == current && (PresetRepository.CLIENT.equals(id) || PresetRepository.NONE.equals(id)
				|| repository.find(id) != null))
			{
				repository.select(id);
				worldSortPending = repository.find(id) != null;
				updateHeader();
				queueRefresh();
			}
		});
	}

	private void leave(Runnable change)
	{
		if (prompts.pending()) { return; }
		if (!repository.dirty()) { change.run(); return; }
		String previous = repository.selected();
		long ticket = prompts.begin();
		chatbox.openTextMenuInput(escaped(repository.selectedName()) + " has unsaved changes.")
			.option("Save", () -> finish(ticket, () -> PresetDecision.SAVE.apply(() -> save(previous), change)))
			.option("Discard", () -> finish(ticket, () -> PresetDecision.DISCARD.apply(() -> save(previous), change)))
			.option("Cancel", () -> finish(ticket, () -> { }))
			.onClose(() -> prompts.close(ticket)).build();
	}

	private void confirm(String title, boolean secondStage, Runnable yes)
	{
		long ticket = prompts.begin();
		var input = chatbox.openTextMenuInput(title);
		for (String option : PresetPrompts.confirmationOptions(secondStage))
		{
			input.option(option, () -> finish(ticket, "Yes".equals(option) ? yes : () -> { }));
		}
		input.onClose(() -> prompts.close(ticket)).build();
	}

	private void confirmUpdateFromCurrentFilters(Preset target)
	{
		int[] filters = effectiveFilters();
		WorldSortOrder sortOrder = currentWorldSort();
		confirm("Update \"" + escaped(target.name) + "\" with the current filters?", false, () ->
		{
			Preset current = repository.find(target.id);
			if (current == null || target.id.equals(repository.selected())) { return; }
			repository.update(current.withFilters(filters).withSortOrder(sortOrder));
			updateHeader();
		});
	}

	private void nameInput(String title, String initial, String exceptId, java.util.function.Consumer<String> done)
	{
		long ticket = prompts.begin();
		chatbox.openTextInput(title).value(initial)
			.onDone((java.util.function.Predicate<String>) value ->
			{
				if (value.strip().length() > 80) { message("Names can contain up to 80 characters."); return false; }
				finish(ticket, () ->
				{
					String name = PresetRepository.normalizeName(value, initial);
					try { repository.validateName(name, exceptId); done.accept(name); }
					catch (IllegalArgumentException ex)
					{
						message(ex.getMessage());
						nameInput(title, name, exceptId, done);
					}
				});
				return true;
			}).onClose(() -> prompts.close(ticket)).build();
	}

	private void finish(long ticket, Runnable action)
	{
		clientThread.invokeLater(() ->
		{
			if (running && prompts.complete(ticket)) { action.run(); }
		});
	}

	private void dispatch(int generation, Runnable action)
	{
		clientThread.invokeLater(() -> { if (running && generation == session) { action.run(); } });
	}

	private static String escaped(String value) { return Text.escapeJagex(value); }
	private void message(String value)
	{
		message(value, false);
	}

	private void message(String value, boolean red)
	{
		int generation = messageSession;
		String text = "World Filter Presets: " + escaped(value);
		String formatted = red ? "<col=ff0000>" + text + "</col>" : text;
		clientThread.invokeLater(() ->
		{
			if (!running || generation != messageSession) { return true; }
			// addChatMessage synchronously notifies other plugins, some of which require a player.
			if (client.getGameState() != GameState.LOGGED_IN || client.getLocalPlayer() == null) { return false; }
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", formatted, null);
			return true;
		});
	}

	private int[] readFilters()
	{
		int[] values = new int[11];
		for (int i = 0; i < MASKS.length; i++)
		{
			values[i] = client.getVarbitValue(MASKS[i]);
		}
		for (int i = 0; i < SEARCH.length; i++)
		{
			values[i + MASKS.length] = Math.max(0, client.getVarcIntValue(SEARCH[i]));
		}
		return values;
	}

	private void writeFilterEdits(int[] previous, int[] updated)
	{
		int[] working = repository.working();
		for (FilterControl filter : FilterControl.values())
		{
			int end = filter.offset + filter.length;
			if (isLocked(filter))
			{
				if (!Arrays.equals(previous, filter.offset, end, updated, filter.offset, end)) { reportLocked(filter); }
				continue;
			}
			for (int i = filter.offset; i < end; i++)
			{
				if (updated[i] == previous[i]) { continue; }
				if (working != null) { working[i] = updated[i]; }
				else if (i < MASKS.length) { client.setVarbit(MASKS[i], updated[i]); }
				else { client.setVarcIntValue(SEARCH[i - MASKS.length], updated[i]); }
			}
		}
		if (working != null) { repository.edit(working); }
	}

	private void clearFilters(FilterControl filter)
	{
		int[] previous = effectiveFilters();
		int[] updated = previous.clone();
		boolean keptLockedFilters = false;
		for (FilterControl control : FilterControl.values())
		{
			if (control == FilterControl.RESET || filter != FilterControl.RESET && filter != control) { continue; }
			if (isLocked(control)) { keptLockedFilters |= control.configured(previous); }
			else { Arrays.fill(updated, control.offset, control.offset + control.length, 0); }
		}
		writeFilterEdits(previous, updated);
		if (keptLockedFilters)
		{
			message("Some filters are locked. Right-click a locked filter and choose Unlock to clear it.");
		}
	}

	private void resetFilters()
	{
		client.playSoundEffect(2266);
		clearFilters(FilterControl.RESET);
		queueRefresh();
	}

	private WorldSortOrder currentWorldSort()
	{
		if (!worldSortKnown)
		{
			WorldSortOrder detected = WorldSortOrder.detect(client.getWorldList());
			if (detected != null)
			{
				currentWorldSort = detected;
				worldSortKnown = true;
			}
		}
		return currentWorldSort;
	}

	private void applyPendingWorldSort()
	{
		if (!worldSortPending || repository == null) { return; }
		WorldSortOrder target = repository.workingSortOrder();
		if (target == null || repository.find(repository.selected()) == null) { worldSortPending = false; return; }
		WorldSortOrder current = currentWorldSort();
		if (!worldSortKnown) { return; }
		if (current == target) { worldSortPending = false; return; }
		for (int i = 0; i < 2 && current != target; i++)
		{
			if (!clickWorldSortColumn(target.column())) { return; }
			WorldSortOrder previous = current;
			WorldSortOrder predicted = WorldSortOrder.afterClick(current, target.column());
			WorldSortOrder detected = WorldSortOrder.detect(client.getWorldList());
			current = detected == null || detected == previous ? predicted : detected;
			currentWorldSort = current;
			worldSortKnown = true;
		}
		worldSortPending = current != target;
	}

	private boolean clickWorldSortColumn(int column)
	{
		int optionWidget;
		int mainWidget;
		switch (column)
		{
			case 0: optionWidget = InterfaceID.WorldswitcherOptions.SORT_MEMBER; mainWidget = InterfaceID.Worldswitcher.SORT_MEMBER; break;
			case 1: optionWidget = InterfaceID.WorldswitcherOptions.SORT_NUMBER; mainWidget = InterfaceID.Worldswitcher.SORT_NUMBER; break;
			case 2: optionWidget = InterfaceID.WorldswitcherOptions.SORT_COUNTRY; mainWidget = InterfaceID.Worldswitcher.SORT_COUNTRY; break;
			case 3: optionWidget = InterfaceID.WorldswitcherOptions.SORT_PLAYERS; mainWidget = InterfaceID.Worldswitcher.SORT_PLAYERS; break;
			case 4: optionWidget = InterfaceID.WorldswitcherOptions.SORT_THEME; mainWidget = InterfaceID.Worldswitcher.SORT_THEME; break;
			default: return false;
		}
		for (int id : new int[]{optionWidget, mainWidget})
		{
			Widget widget = client.getWidget(id);
			Object[] args = widget == null ? null : widget.getOnOpListener();
			if (widget != null && !widget.isHidden() && args != null)
			{
				runListener(widget, args, 1);
				return true;
			}
		}
		return false;
	}

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event)
	{
		if (!running || !supported || repository == null) { return; }
		int id = event.getScriptId();
		if (openingQuickSelector && id == INIT_MODAL_FADER)
		{
			int index = client.getIntStackSize() - 1;
			int[] stack = client.getIntStack();
			// The native initializer normally attaches dismissal listeners to the Options popup.
			if (index >= 4 && index < stack.length && stack[index] == InterfaceID.WorldswitcherOptions.POPUP)
			{
				stack[index] = InterfaceID.WorldswitcherFilter.UNIVERSE;
			}
		}
		if ((openingQuickSelector || quickSelector != null) && id == SELECTOR)
		{
			originalQuickCategory = client.getVarbitValue(VarbitID.WORLDSWITCHER_FILTEROPEN);
			client.setVarbit(VarbitID.WORLDSWITCHER_FILTEROPEN, quickCategory);
		}
		if (id == REBUILD && fuzzySearchSupported && settings.allowFuzzySearch())
		{
			fuzzyTerm = WorldActivitySearch.decode(effectiveFilters());
		}
		else if (id == NATIVE_FILTER_PREDICATE && !fuzzyTerm.isEmpty())
		{
			int index = client.getObjectStackSize() - 1;
			Object[] stack = client.getObjectStack();
			if (index >= 0 && index < stack.length && stack[index] instanceof String
				&& WorldActivitySearch.matchesInitials(fuzzyTerm, (String) stack[index]))
			{
				// The caller retains the original activity in a local for drawing the row.
				stack[index] = fuzzyTerm;
			}
		}
		if (scopedScript != -1) { return; }
		if (id == REBUILD || id == CHECKBOX || id == COMMIT_SEARCH || id == SELECTOR
			|| id == FILTER_BUTTON || id == WORLD_SWITCHER_FILTERS_INIT_BUTTON
			|| id == WORLD_SWITCHER_FILTER_SEARCH_REFRESH || id == WORLD_SWITCHER_LIST_SEARCH_REFRESH)
		{
			int[] working = repository.working();
			boolean locked = hasActiveLocks();
			if (working == null && !locked) { return; }
			int[] nativeFilters = readFilters();
			int[] base = working == null ? nativeFilters : working;
			int[] values = locked ? filterLocks.apply(base) : base;
			scopedScript = id;
			scopedFilters = values;
			originalMasks = Arrays.copyOf(nativeFilters, MASKS.length);
			for (int i = 0; i < MASKS.length; i++)
			{
				client.setVarbit(MASKS[i], values[i]);
			}
			Map<Integer, Object> varcs = client.getVarcMap();
			for (int i = 0; i < SEARCH.length; i++)
			{
				originalSearch.put(SEARCH[i], varcs.put(SEARCH[i], values[i + MASKS.length]));
			}
		}
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		int id = event.getScriptId();
		if (id == SELECTOR) { restoreQuickCategory(); }
		if (id == REBUILD) { fuzzyTerm = ""; }
		boolean edited = id == CHECKBOX || id == COMMIT_SEARCH;
		if (id == scopedScript)
		{
			int[] previous = scopedFilters;
			int[] updated = edited ? readFilters() : null;
			restoreScope();
			if (edited) { writeFilterEdits(previous, updated); }
		}
		if (edited && running && supported) { queueRefresh(); }
		if (id == 227 || id == 747)
		{
			queueHeader();
		}
	}

	@Subscribe
	public void onPostClientTick(PostClientTick event)
	{
		if (scopedScript != -1) { restoreScope(); }
		restoreQuickCategory();
		fuzzyTerm = "";
		if (resetPrompt != null && resetInterrupted()) { cancelQuickReset(); }
		if ((quickSelector != null || quickSearch != null) && !sidebarVisible()) { closeQuickFilters(); }
		else if (quickSelector != null && !quickSelectorLinked()) { closeQuickSelector(); }
		applyPendingWorldSort();
		updateFilterButtons();
		if (dropdown != null)
		{
			Widget frame = client.getWidget(InterfaceID.WorldswitcherOptions.FRAME);
			if (frame == null || frame.isHidden() || !dropdown.belongsTo(frame))
			{
				removeHeader();
				if (frame != null && !frame.isHidden()) { updateHeader(); }
			}
			else { dropdown.tick(); }
		}
	}

	private void restoreScope()
	{
		if (scopedScript == -1)
		{
			return;
		}
		for (int i = 0; i < MASKS.length; i++)
		{
			client.setVarbit(MASKS[i], originalMasks[i]);
		}
		Map<Integer, Object> varcs = client.getVarcMap();
		originalSearch.forEach((key, value) ->
		{
			if (value == null)
			{
				varcs.remove(key);
			}
			else
			{
				varcs.put(key, value);
			}
		});
		originalSearch.clear();
		scopedScript = -1;
		scopedFilters = null;
	}

	private void restoreQuickCategory()
	{
		if (originalQuickCategory >= 0)
		{
			client.setVarbit(VarbitID.WORLDSWITCHER_FILTEROPEN, originalQuickCategory);
			originalQuickCategory = -1;
		}
	}

	private void queueHeader()
	{
		if (running && supported)
		{
			clientThread.invokeLater(this::updateHeader);
		}
	}

	private void queueRefresh()
	{
		if (!refreshQueued)
		{
			refreshQueued = true;
			int generation = session;
			clientThread.invokeLater(() ->
			{
				if (generation != session) { return; }
				refreshQueued = false;
				if (running)
				{
					applyPendingWorldSort();
					refresh();
				}
			});
		}
	}

	private void refresh()
	{
		replayRefresh(InterfaceID.Worldswitcher.UNIVERSE, REFRESH, 21);
		replayRefresh(InterfaceID.WorldswitcherOptions.UNIVERSE, REFRESH, 21);
		if (running && supported)
		{
			for (int id = InterfaceID.WorldswitcherOptions.FILTER_MEMBER;
				id <= InterfaceID.WorldswitcherOptions.RESET; id++)
			{
				replayRefresh(id, 7282, 8);
			}
			updateHeader();
			updateFilterButtons();
		}
	}

	private void updateFilterButtons()
	{
		if (!running || !supported || repository == null || filterButtons == null) { return; }
		if (filterButtons.visible())
		{
			filterButtons.update(settings, quickSelectorSupported, effectiveFilters(), hasActiveLocks() ? filterLocks : null);
		}
		else { filterButtons.clear(); }
	}

	private void replayRefresh(int widgetId, int script, int length)
	{
		Widget widget = client.getWidget(widgetId);
		Object[] args = widget == null ? null : widget.getOnVarTransmitListener();
		if (listener(args, script, length))
		{
			runListener(widget, args, 0);
		}
	}

	private static boolean listener(Object[] args, int script, int length)
	{
		return args != null && args.length == length && Integer.valueOf(script).equals(args[0]);
	}

	private void runListener(Widget widget, Object[] args, int op)
	{
		try
		{
			// Replayed listeners must work under RuneLite's default packet restrictions.
			client.createScriptEventBuilder(args).setSource(widget).setOp(op).build().run();
		}
		finally
		{
			restoreQuickCategory();
			restoreScope();
			fuzzyTerm = "";
		}
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (resetPrompt != null)
		{
			Widget container = chatbox.getContainerWidget();
			if (container == null || event.getParam1() != container.getId()) { cancelQuickReset(); }
		}
		if (!running || !supported || event.getId() != 1
			|| event.getMenuAction() != MenuAction.CC_OP)
		{
			return;
		}
		Widget widget = event.getWidget();
		if (widget == null)
		{
			return;
		}
		int id = widget.getId();
		if (quickSelector != null && id == InterfaceID.WorldswitcherFilter.CLOSE)
		{
			event.consume();
			dismissQuickSelector();
			return;
		}
		int sortColumn = WorldSortOrder.columnForWidget(id);
		if (sortColumn >= 0)
		{
			WorldSortOrder previous = currentWorldSort();
			WorldSortOrder predicted = WorldSortOrder.afterClick(previous, sortColumn);
			currentWorldSort = predicted;
			worldSortKnown = true;
			worldSortPending = false;
			if (repository != null)
			{
				repository.editSortOrder(currentWorldSort);
			}
			clientThread.invokeLater(() ->
			{
				if (!running) { return true; }
				WorldSortOrder detected = WorldSortOrder.detect(client.getWorldList());
				if (detected != null && detected != previous)
				{
					currentWorldSort = detected;
					worldSortKnown = true;
					if (repository != null) { repository.editSortOrder(detected); }
				}
				updateHeader();
				return true;
			});
			return;
		}
		if (repository == null) { return; }
		FilterControl button = FilterControl.forPopup(id);
		if (button != null && !canEdit(button))
		{
			event.consume();
			return;
		}
		Object[] args = widget.getOnOpListener();
		boolean quick = quickSelector != null;
		if (!quick && repository.working() == null && !hasActiveLocks()) { return; }
		if (id == InterfaceID.WorldswitcherFilter.OPTIONS && listener(args, CHECKBOX, 10))
		{
			event.consume();
			FilterControl filter = FilterControl.forSelector(quick ? quickCategory : selectorCategory());
			if (filter != null && !canEdit(filter)) { return; }
			WidgetNode selector = quickSelector;
			dispatch(session, () ->
			{
				Widget options = client.getWidget(id);
				if (quickSelector == selector && options != null && options.getChild(widget.getIndex()) == widget && !widget.isHidden()
					&& (filter == null || canEdit(filter)))
				{
					runListener(widget, args, 1);
				}
			});
		}
		else if (id == InterfaceID.WorldswitcherOptions.RESET && listener(args, 489, 3))
		{
			event.consume();
			resetFilters();
		}
		else if (id == InterfaceID.WorldswitcherFilter.CLEAR && listener(args, 489, 3))
		{
			event.consume();
			FilterControl filter = FilterControl.forSelector(quick ? quickCategory : selectorCategory());
			if (filter != null && canEdit(filter))
			{
				clearFilters(filter);
				WidgetNode selector = quickSelector;
				dispatch(session, () ->
				{
					if (quickSelector == selector)
					{
						replayRefresh(InterfaceID.WorldswitcherFilter.UNIVERSE, SELECTOR_REFRESH, 7);
					}
					refresh();
				});
			}
		}
	}

	private int selectorCategory()
	{
		Widget options = client.getWidget(InterfaceID.WorldswitcherFilter.OPTIONS);
		if (options != null)
		{
			for (Widget row : options.getDynamicChildren())
			{
				Object[] listener = row.getOnOpListener();
				if (listener(listener, CHECKBOX, 10) && listener[2] instanceof Integer)
				{
					// The native checkbox script maps enum IDs 4995–4997 to the three filter masks.
					return (Integer) listener[2] - 4994;
				}
			}
		}
		return -1;
	}

	static int quickFilterCategory(int header)
	{
		switch (header)
		{
			case InterfaceID.Worldswitcher.SORT_MEMBER: return 1;
			case InterfaceID.Worldswitcher.SORT_COUNTRY: return 2;
			case InterfaceID.Worldswitcher.SORT_THEME: return 3;
			default: return 0;
		}
	}

	private boolean sidebarVisible()
	{
		Widget sidebar = client.getWidget(InterfaceID.Worldswitcher.UNIVERSE);
		return sidebar != null && !sidebar.isHidden();
	}

	private void clickQuickButton(FilterControl button)
	{
		dispatch(session, () ->
		{
			if (!sidebarVisible() || !button.enabled(settings)) { return; }
			if (button.isSelector()) { openQuickSelector(button.selectorCategory()); }
			else if (button == FilterControl.SEARCH) { openQuickSearch(); }
			else { requestQuickReset(); }
		});
	}

	private void requestQuickReset()
	{
		if (prompts.pending()) { return; }
		if (!settings.confirmClearingFilters())
		{
			applyQuickReset();
			return;
		}
		Player player = client.getLocalPlayer();
		if (player == null || player.isInteracting()) { return; }
		resetOrigin = player.getLocalLocation();
		long ticket = prompts.begin();
		var input = chatbox.openTextMenuInput("Discard changes and clear unlocked world filters?");
		resetPrompt = input;
		input.option("Yes", () -> finish(ticket, this::applyQuickReset))
			.option("No", () -> finish(ticket, () -> { }))
			.onClose(() ->
			{
				if (resetPrompt == input) { resetPrompt = null; }
				prompts.close(ticket);
			}).build();
	}

	private boolean resetInterrupted()
	{
		Player player = client.getLocalPlayer();
		return player == null || player.isInteracting() || !resetOrigin.equals(player.getLocalLocation())
			|| !sidebarVisible();
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		if (resetPrompt != null && event.getActor() == client.getLocalPlayer()) { cancelQuickReset(); }
	}

	private void cancelQuickReset()
	{
		if (resetPrompt == null) { return; }
		prompts.invalidate();
		if (chatbox.getCurrentInput() == resetPrompt) { chatbox.close(); }
		resetPrompt = null;
	}

	private void applyQuickReset()
	{
		client.playSoundEffect(2266);
		// Only edit native values when the in-game filter itself is active.
		if (PresetRepository.CLIENT.equals(repository.selected())) { clearFilters(FilterControl.RESET); }
		else if (hasActiveLocks() && FilterControl.RESET.configured(filterLocks.apply(new int[11])))
		{
			message("Some filters are locked. Right-click a locked filter and choose Unlock to clear it.");
		}
		repository.select(PresetRepository.NONE);
		worldSortPending = false;
		queueRefresh();
	}

	private int quickSelectorHost()
	{
		Widget configFrame = client.getWidget(InterfaceID.WorldswitcherOptions.FRAME);
		if (configFrame != null && !configFrame.isHidden()) { return InterfaceID.WorldswitcherOptions.POPUP; }
		switch (client.getTopLevelInterfaceId())
		{
			case InterfaceID.TOPLEVEL: return InterfaceID.Toplevel.MAINMODAL;
			case InterfaceID.TOPLEVEL_OSRS_STRETCH: return InterfaceID.ToplevelOsrsStretch.MAINMODAL;
			case InterfaceID.TOPLEVEL_PRE_EOC: return InterfaceID.ToplevelPreEoc.MAINMODAL;
			case InterfaceID.TOPLEVEL_OSM: return InterfaceID.ToplevelOsm.MAINMODAL;
			default: return -1;
		}
	}

	private void openQuickSelector(int category)
	{
		if (!quickSelectorSupported || prompts.pending() || !sidebarVisible()) { return; }
		FilterControl filter = FilterControl.forSelector(category);
		if (filter == null || !canEdit(filter)) { return; }
		closeQuickSelector();
		int host = quickSelectorHost();
		if (host < 0 || client.getWidget(host) == null || client.getComponentTable().get(host) != null) { return; }
		for (WidgetNode node : client.getComponentTable())
		{
			if (node.getId() == InterfaceID.WORLDSWITCHER_FILTER) { return; }
		}
		quickSelectorHost = host;
		quickCategory = category;
		openingQuickSelector = true;
		try
		{
			quickSelector = client.openInterface(host, InterfaceID.WORLDSWITCHER_FILTER, WidgetModalMode.MODAL_NOCLICKTHROUGH);
			Widget universe = client.getWidget(InterfaceID.WorldswitcherFilter.UNIVERSE);
			Widget fader = client.getWidget(InterfaceID.WorldswitcherFilter.FADER);
			Widget done = client.getWidget(InterfaceID.WorldswitcherFilter.CLOSE);
			if (universe == null || fader == null || done == null)
			{
				closeQuickSelector();
				return;
			}
			universe.setOnDialogAbortListener((Object[]) null);
			fader.setOnTimerListener((Object[]) null);
			fader.setOpacity(host == InterfaceID.WorldswitcherOptions.POPUP ? 150 : 255);
			fader.setOnClickListener((JavaScriptCallback) event -> dismissQuickSelector());
			done.setOnOpListener((JavaScriptCallback) event -> dismissQuickSelector());
			client.playSoundEffect(2266);
		}
		catch (IllegalStateException ex)
		{
			log.debug("Unable to open quick world filter", ex);
			closeQuickSelector();
		}
		finally
		{
			openingQuickSelector = false;
			restoreQuickCategory();
			restoreScope();
		}
	}

	private boolean quickSelectorLinked()
	{
		return quickSelector != null && client.getComponentTable().get(quickSelectorHost) == quickSelector;
	}

	private void dismissQuickSelector()
	{
		WidgetNode selector = quickSelector;
		dispatch(session, () ->
		{
			if (selector != null && quickSelector == selector)
			{
				client.playSoundEffect(2266);
				closeQuickSelector();
			}
		});
	}

	private void closeQuickSelector()
	{
		WidgetNode selector = quickSelectorLinked() ? quickSelector : null;
		quickSelector = null;
		if (selector != null) { client.closeInterface(selector, true); }
	}

	private void openQuickSearch()
	{
		if (prompts.pending() || !sidebarVisible() || !canEdit(FilterControl.SEARCH)) { return; }
		closeQuickSelector();
		long ticket = prompts.begin();
		ChatboxTextInput input = chatbox.openTextInput("Enter a search term, or leave blank:")
			.charValidator(WorldActivitySearch::accepts).value(WorldActivitySearch.decode(effectiveFilters()))
			.onDone((java.util.function.Predicate<String>) value ->
			{
				if (value.length() > PresetCodec.SEARCH_LENGTH)
				{
					message("World search terms can contain up to " + PresetCodec.SEARCH_LENGTH + " characters.");
					return false;
				}
				finish(ticket, () -> { if (canEdit(FilterControl.SEARCH)) { client.runScript(COMMIT_SEARCH, value); } });
				return true;
			});
		input.onClose(() ->
		{
			if (quickSearch == input) { quickSearch = null; }
			prompts.close(ticket);
		});
		quickSearch = input;
		input.build();
	}

	private void closeQuickFilters()
	{
		cancelQuickReset();
		closeQuickSelector();
		if (quickSearch != null && chatbox.getCurrentInput() == quickSearch) { chatbox.close(); }
		quickSearch = null;
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		if (event.getGroupId() == InterfaceID.WORLDSWITCHER && (quickSelector != null || quickSearch != null))
		{
			dispatch(session, this::closeQuickFilters);
		}
	}

	@Subscribe
	public void onBeforeRender(BeforeRender event)
	{
		if (dropdown != null) { dropdown.tooltip(tooltipManager); }
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (GROUP.equals(event.getGroup()) && !"presets".equals(event.getKey()) && !LOCKS_KEY.equals(event.getKey()))
		{
			if ("allowFuzzySearch".equals(event.getKey()) || "enableFilterLocks".equals(event.getKey()))
			{
				dispatch(session, this::refresh);
			}
			else if (event.getKey().startsWith("quickFilter")) { dispatch(session, this::updateFilterButtons); }
			else { clientThread.invokeLater(() -> { if (dropdown != null) { dropdown.close(); updateHeader(); } }); }
		}
	}

	private void updateHeader()
	{
		if (!running || !supported || repository == null) { return; }
		Widget frame = client.getWidget(InterfaceID.WorldswitcherOptions.FRAME);
		if (frame == null || frame.isHidden()) { removeHeader(); return; }
		if (dropdown != null && !dropdown.belongsTo(frame)) { removeHeader(); }
		if (dropdown == null)
		{
			dropdown = new PresetDropdown(client, frame, new PresetDropdown.Actions()
			{
				public void select(String id) { WorldFilterPresetsPlugin.this.select(id); }
				public void add() { addPreset(); }
				public void manage(String id, int op) { managePreset(id, op); }
				public void bulk(int op) { bulkAction(op); }
			});
		}
		dropdown.update(repository, settings.hideInGameFilter(), settings.hideNoFilters(), settings.enableSubmenusOnHover());
	}

	private void removeHeader()
	{
		if (dropdown != null) { dropdown.remove(); dropdown = null; }
	}

	private void addPreset()
	{
		if (prompts.pending()) { return; }
		int[] snapshot = effectiveFilters();
		WorldSortOrder sortSnapshot = currentWorldSort();
		nameInput("New preset name (up to 80 characters)", repository.defaultName(), null, name ->
			leave(() -> { repository.add(name, snapshot, sortSnapshot); refresh(); }));
	}

	private void managePreset(String id, int op)
	{
		if (prompts.pending()) { return; }
		if (op == 8 || op == 9)
		{
			repository.move(id, op == 8 ? -1 : 1, settings.hideInGameFilter(), settings.hideNoFilters());
			updateHeader();
			return;
		}
		if (op == 10) { repository.toggleCog(id); updateHeader(); return; }
		Preset preset = repository.find(id);
		if (preset == null) { return; }
		switch (op)
		{
			case 2:
				if (!id.equals(repository.selected())) { confirmUpdateFromCurrentFilters(preset); }
				else if (repository.dirty()) { save(id); }
				break;
			case 3:
				nameInput("Preset name (up to 80 characters)", preset.name, id, value ->
				{ Preset current = repository.find(id); if (current != null) { repository.update(current.withName(value)); updateHeader(); } });
				break;
			case 4: useIcon(id); break;
			case 5: repository.update(preset.withIcon(-1)); updateHeader(); break;
			case 6: exportPresets(Collections.singletonList(preset)); break;
			case 7:
				confirm("Delete preset \"" + escaped(preset.name) + "\"?", false, () -> { repository.delete(id); refresh(); });
				break;
			default: break;
		}
	}

	private void bulkAction(int op)
	{
		if (prompts.pending()) { return; }
		if (op == 2) { importPresets(); }
		else if (!repository.presets().isEmpty())
		{
			if (op == 3) { exportPresets(repository.presets()); }
			else if (op == 4)
			{
				int count = repository.presets().size();
				confirm("Delete all " + count + " presets?", false, () ->
					confirm("Are you sure? " + count + " presets will be deleted.", true,
						() -> { repository.deleteAll(); refresh(); }));
			}
		}
	}

	private void exportPresets(List<Preset> presets)
	{
		try { clipboard.write(codec.export(presets)); }
		catch (RuntimeException ex) { message("Unable to access the clipboard. Please try again."); return; }
		String text = presets.size() == 1 ? "Copied '" + escaped(presets.get(0).name) + "' to clipboard"
			: "Copied " + presets.size() + " presets to clipboard";
		long ticket = prompts.begin();
		chatbox.openTextMenuInput(text)
			.option("Click to continue", () -> finish(ticket, () -> { }))
			.onClose(() -> prompts.close(ticket)).build();
	}

	private void importPresets()
	{
		try
		{
			List<Preset> imported = codec.importPresets(clipboard.read(), currentWorldSort());
			PresetRepository.ImportPlan plan = repository.previewImport(imported);
			if (!plan.hasChanges()) { reportSkipped(plan); return; }
			String heading = imported.size() == 1 ? "You are about to import: " + escaped(imported.get(0).name)
				: "You are about to import " + imported.size() + " presets";
			StringBuilder summary = new StringBuilder(heading).append("<br>Add: ").append(plan.additions.size())
				.append("; overwrite: ").append(plan.overwrites.size()).append("; skip: ").append(plan.skipped.size());
			if (!plan.overwrites.isEmpty())
			{
				summary.append("<br>Overwrite: ");
				for (int i = 0; i < plan.overwrites.size(); i++)
				{
					if (i > 0) { summary.append(", "); }
					summary.append(escaped(plan.overwrites.get(i).name));
				}
			}
			if (plan.overwrites(repository.selected()) && repository.dirty())
			{ summary.append("<br><col=ff0000>Your selected preset's unsaved edits will be lost.</col>"); }
			confirm(summary.toString(), false, () ->
			{
				try
				{
					boolean selectedWasOverwritten = plan.overwrites(repository.selected());
					repository.applyImport(plan);
					if (selectedWasOverwritten) { worldSortPending = true; applyPendingWorldSort(); }
					refresh();
					message("Imported " + (plan.additions.size() + plan.overwrites.size()) + " preset(s).");
					reportSkipped(plan);
				}
				catch (IllegalArgumentException ex) { message("Import failed: " + ex.getMessage()); }
			});
		}
		catch (IllegalArgumentException ex) { message("Import failed: " + ex.getMessage()); }
		catch (Exception ex) { message("Unable to read text from the clipboard. Please try again."); }
	}

	private void reportSkipped(PresetRepository.ImportPlan plan)
	{
		if (plan.skipped.isEmpty()) { return; }
		String text = plan.total == 1
			? "Skipped importing '" + plan.skipped.get(0).name + "' because it already exists"
			: "Skipped importing '" + plan.skipped.size() + "' presets that already exist";
		message(text, true);
	}

	@Subscribe
	public void onMenuOpened(MenuOpened event)
	{
		if (!running || !supported || repository == null) { return; }
		MenuEntry[] entries = event.getMenuEntries();
		for (int i = 0; i < entries.length; i++)
		{
			MenuEntry entry = entries[i];
			if (entry.getParam1() == InterfaceID.Worldswitcher.OPTIONS && "Configure".equals(entry.getOption()))
			{
				if (!settings.hideCogPresetMenu()) { addCogEntries(client.getMenu(), i, repository.cogEntries(), 0); }
				break;
			}
			if (settings.enableFilterLocks() && addLockEntry(entry, i)) { break; }
			int category = quickFilterCategory(entry.getParam1());
			if (category != 0 && "Sort".equals(entry.getOption()))
			{
				int generation = session;
				if (quickSelectorSupported)
				{
					client.getMenu().createMenuEntry(i).setOption("Filter").setType(MenuAction.RUNELITE)
						.onClick(ignored -> dispatch(generation, () -> openQuickSelector(category)));
				}
				if (entry.getParam1() == InterfaceID.Worldswitcher.SORT_THEME)
				{
					client.getMenu().createMenuEntry(i).setOption("Search").setType(MenuAction.RUNELITE)
						.onClick(ignored -> dispatch(generation, this::openQuickSearch));
				}
				break;
			}
		}
	}

	private boolean addLockEntry(MenuEntry entry, int index)
	{
		int id = entry.getParam1();
		boolean quick = id == InterfaceID.Worldswitcher.TOP;
		int child = quick ? entry.getParam0() : -1;
		FilterControl filter = quick && filterButtons != null ? filterButtons.quickControl(child) : FilterControl.forPopup(id);
		if (filter == null || filter == FilterControl.RESET || !filter.action().equals(entry.getOption())) { return false; }
		boolean lock = !isLocked(filter);
		int generation = session;
		client.getMenu().createMenuEntry(index).setOption(lock ? "Lock" : "Unlock")
			.setTarget(entry.getTarget()).setType(MenuAction.RUNELITE)
			.onClick(ignored -> dispatch(generation, () ->
			{
				if (quick)
				{
					if (filterButtons == null || filterButtons.quickControl(child) != filter) { return; }
				}
				else
				{
					Widget widget = client.getWidget(id);
					if (widget == null || widget.isHidden()) { return; }
				}
				setFilterLocked(filter, lock);
			}));
		return true;
	}

	private void addCogEntries(Menu menu, int index, List<String> ids, int start)
	{
		// Native menus are finite: overflow into submenus instead of imposing a preset limit.
		int end = Math.min(ids.size(), start + 200);
		int generation = session;
		for (int i = start; i < end; i++)
		{
			String id = ids.get(i);
			String target = escaped(repository.name(id));
			if (id.equals(repository.selected())) { target += "*"; }
			menu.createMenuEntry(index).setOption("Use").setTarget("<col=ffff00>" + target + "</col>")
				.setType(MenuAction.RUNELITE).onClick(entry ->
				{
					if (running && generation == session)
					{ if (dropdown != null) { dropdown.close(); } select(id); }
				});
		}
		if (end < ids.size())
		{
			Menu next = menu.createMenuEntry(index).setOption("More presets").setType(MenuAction.RUNELITE).createSubMenu();
			addCogEntries(next, 0, ids, end);
		}
	}

	private void useIcon(String id)
	{
		PresetDropdown currentDropdown = dropdown;
		if (currentDropdown != null) { currentDropdown.holdOpen(); }
		long ticket = prompts.begin();
		new PresetItemSearch(chatbox, clientThread, client, items, icon -> finish(ticket, () ->
		{
			Preset current = repository.find(id);
			if (current != null) { repository.update(current.withIcon(icon)); updateHeader(); }
		})).onClose(() ->
		{
			prompts.close(ticket);
			if (currentDropdown != null) { currentDropdown.releaseOpen(); }
		}).build();
	}
}
