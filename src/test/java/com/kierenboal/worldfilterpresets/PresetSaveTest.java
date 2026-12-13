package com.kierenboal.worldfilterpresets;

import com.google.inject.Provider;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.events.PostClientTick;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.chatbox.ChatboxPanelManager;
import net.runelite.client.game.chatbox.ChatboxTextMenuInput;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class PresetSaveTest
{
	private static final int[] RIFT = {0, 0, 0, 28, 19, 16, 30, 0, 0, 0, 0};
	private static final int[] GOTR = {0, 2, 0, 17, 25, 30, 28, 0, 0, 0, 0};
	private final WorldFilterPresetsPlugin plugin = new WorldFilterPresetsPlugin();
	private final Map<String, Runnable> choices = new HashMap<>();
	private String document;
	private LocalPoint location = new LocalPoint(100, 100, 0);
	private final PresetRepository repository = new PresetRepository(PresetTestSupport.codec(), null, value -> document = value);
	private final Preset target = repository.add("Other", new int[11]).withIcon(2132).withCogVisibility(false);
	private final Preset source = repository.add("GOTR", RIFT, WorldSortOrder.NUMBER_ASC);

	@Test
	public void saveSelectedPersistsTheWorkingSearchAndSort() throws Exception
	{
		setup();
		activate(source.id);
		assertTrue(choices.isEmpty());
		assertEquals(source.id, repository.selected());
		assertEquals("GOTR", repository.selectedDisplayName());
		assertFalse(repository.dirty());
		assertArrayEquals(GOTR, repository.working());
		assertSame(WorldSortOrder.PLAYERS_DESC, repository.workingSortOrder());
		PresetRepository reloaded = new PresetRepository(PresetTestSupport.codec(), document, ignored -> { });
		assertArrayEquals(GOTR, reloaded.working());
		assertSame(WorldSortOrder.PLAYERS_DESC, reloaded.workingSortOrder());
	}

	@Test
	public void updatingAnotherPresetCopiesTheViewCapturedBeforeConfirmation() throws Exception
	{
		setup();
		activate(target.id);
		assertArrayEquals(target.filters(), repository.find(target.id).filters());
		repository.edit(RIFT);
		repository.editSortOrder(WorldSortOrder.COUNTRY_ASC);
		set("currentWorldSort", WorldSortOrder.COUNTRY_ASC);
		choices.get("Yes").run();
		Preset result = repository.find(target.id);
		assertArrayEquals(GOTR, result.filters());
		assertSame(WorldSortOrder.PLAYERS_DESC, result.sortOrder);
		assertEquals(target.name, result.name);
		assertEquals(target.icon, result.icon);
		assertFalse(result.showInCogMenu);
		assertEquals(source.id, repository.selected());
		assertArrayEquals(RIFT, repository.working());
		assertSame(WorldSortOrder.COUNTRY_ASC, repository.workingSortOrder());
		assertSame(source, repository.find(source.id));
		assertTrue(repository.dirty());
	}

	@Test
	public void decliningTheOverwriteKeepsBothPresetsAndTheDraft()
		throws Exception
	{
		setup();
		String previousDocument = document;
		activate(target.id);
		choices.get("No").run();
		assertEquals(previousDocument, document);
		assertEquals(source.id, repository.selected());
		assertArrayEquals(GOTR, repository.working());
		assertTrue(repository.dirty());
	}

	@Test
	public void savingTheDraftKeepsItsUnderlyingValuesWhileUpdateCopiesTheLockedView() throws Exception
	{
		setup();
		Field locksField = plugin.getClass().getDeclaredField("filterLocks");
		locksField.setAccessible(true);
		FilterLocks locks = (FilterLocks) locksField.get(plugin);
		locks.lock(FilterControl.LOCATION, new int[11]);
		locks.lock(FilterControl.SEARCH, RIFT);
		set("settings", new WorldFilterPresetsConfig() { });

		activate(source.id);
		assertArrayEquals(GOTR, repository.find(source.id).filters());
		assertFalse(repository.dirty());
		activate(target.id);
		choices.get("Yes").run();
		assertArrayEquals(RIFT, repository.find(target.id).filters());
		assertArrayEquals(GOTR, repository.find(source.id).filters());
	}

	@Test
	public void quickResetRequiresYesByDefault() throws Exception
	{
		setup();
		set("settings", new WorldFilterPresetsConfig() { });
		requestQuickReset();
		assertArrayEquals(GOTR, repository.working());
		choices.get("No").run();
		assertArrayEquals(GOTR, repository.working());
		assertTrue(repository.dirty());
		choices.clear();
		requestQuickReset();
		choices.get("Yes").run();
		assertEquals(PresetRepository.NONE, repository.selected());
		assertFalse(repository.dirty());
		assertArrayEquals(RIFT, repository.find(source.id).filters());
		assertArrayEquals(new int[11], repository.working());
	}

	@Test
	public void movingInvalidatesQuickReset() throws Exception
	{
		setup();
		set("settings", new WorldFilterPresetsConfig() { });
		requestQuickReset();
		location = new LocalPoint(228, 100, 0);
		plugin.onPostClientTick(new PostClientTick());
		choices.get("Yes").run();
		assertArrayEquals(GOTR, repository.working());
		assertTrue(repository.dirty());
	}

	@Test
	public void quickResetCanSkipConfirmation() throws Exception
	{
		setup();
		set("settings", new WorldFilterPresetsConfig()
		{
			@Override public boolean confirmClearingFilters() { return false; }
		});
		requestQuickReset();
		assertTrue(choices.isEmpty());
		assertEquals(PresetRepository.NONE, repository.selected());
		assertArrayEquals(new int[11], repository.working());
	}

	private void requestQuickReset() throws Exception
	{
		set("refreshQueued", true);
		Method reset = plugin.getClass().getDeclaredMethod("requestQuickReset");
		reset.setAccessible(true);
		reset.invoke(plugin);
	}

	private void setup() throws Exception
	{
		repository.update(target);
		repository.edit(GOTR);
		repository.editSortOrder(WorldSortOrder.PLAYERS_DESC);
		Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
			(object, method, args) -> method.getName().equals("isInteracting") ? false : location);
		Client client = (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{Client.class},
			(object, method, args) ->
			{
				switch (method.getName())
				{
					case "getVarbitValue": return 0;
					case "getLocalPlayer": return player;
					case "getVarcIntValue":
						switch ((int) args[0])
						{
							case 1157: return 28;
							case 1158: return 19;
							case 1159: return 16;
							case 1160: return 30;
							default: return 0;
						}
					default: return null;
				}
			});
		ClientThread thread = new ClientThread()
		{
			@Override public void invokeLater(Runnable action) { action.run(); }
		};
		Provider<ChatboxTextMenuInput> input = () -> new ChatboxTextMenuInput(null)
		{
			@Override public ChatboxTextMenuInput option(String label, Runnable action)
			{
				choices.put(label, action);
				return this;
			}
			@Override public ChatboxTextMenuInput build() { return this; }
		};
		Constructor<ChatboxPanelManager> constructor = ChatboxPanelManager.class.getDeclaredConstructor(EventBus.class,
			Client.class, ClientThread.class, KeyManager.class, MouseManager.class, Provider.class, Provider.class);
		constructor.setAccessible(true);
		set("chatbox", constructor.newInstance(new EventBus(), client, thread, null, null, input, null));
		set("client", client);
		set("clientThread", thread);
		set("repository", repository);
		set("running", true);
		set("supported", true);
		set("currentWorldSort", WorldSortOrder.PLAYERS_DESC);
		set("worldSortKnown", true);
	}

	private void activate(String id) throws Exception
	{
		Method manage = plugin.getClass().getDeclaredMethod("managePreset", String.class, int.class);
		manage.setAccessible(true);
		manage.invoke(plugin, id, 2);
	}

	private void set(String name, Object value) throws Exception
	{
		Field field = plugin.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(plugin, value);
	}
}
