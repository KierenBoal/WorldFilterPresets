package com.kierenboal.worldfilterpresets;

import com.google.inject.Provider;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.chatbox.ChatboxPanelManager;
import net.runelite.client.game.chatbox.ChatboxTextInput;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class QuickWorldSearchTest
{
	@Test
	public void quickSearchPrefillsTheWorkingTermAndOnlyCommitsOnEnter() throws Exception
	{
		List<Runnable> pending = new ArrayList<>();
		List<String> committed = new ArrayList<>();
		Widget sidebar = (Widget) Proxy.newProxyInstance(Widget.class.getClassLoader(), new Class<?>[]{Widget.class},
			(widget, method, args) -> method.getName().equals("isHidden") ? false : null);
		Client client = (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{Client.class},
			(object, method, args) ->
			{
				if (method.getName().equals("getWidget") && args[0].equals(InterfaceID.Worldswitcher.UNIVERSE)) { return sidebar; }
				if (method.getName().equals("runScript"))
				{
					Object[] script = (Object[]) args[0];
					assertEquals(7330, script[0]);
					committed.add((String) script[1]);
				}
				return null;
			});
		ClientThread thread = new ClientThread()
		{
			@Override public void invokeLater(Runnable action) { pending.add(action); }
		};
		List<ChatboxTextInput> inputs = new ArrayList<>();
		Provider<ChatboxTextInput> inputProvider = () ->
		{
			ChatboxTextInput input = new ChatboxTextInput(null, thread)
			{
				@Override public ChatboxTextInput build() { return this; }
			};
			inputs.add(input);
			return input;
		};
		Constructor<ChatboxPanelManager> constructor = ChatboxPanelManager.class.getDeclaredConstructor(EventBus.class,
			Client.class, ClientThread.class, KeyManager.class, MouseManager.class, Provider.class, Provider.class);
		constructor.setAccessible(true);

		WorldFilterPresetsPlugin plugin = new WorldFilterPresetsPlugin();
		PresetRepository repository = new PresetRepository(PresetTestSupport.codec(), null, ignored -> { });
		int[] filters = {0, 0, 0, 17, 25, 30, 28, 0, 0, 0, 0};
		repository.add("Rift", filters);
		set(plugin, "repository", repository);
		set(plugin, "client", client);
		set(plugin, "clientThread", thread);
		set(plugin, "chatbox", constructor.newInstance(new EventBus(), client, thread, null, null, null, inputProvider));
		set(plugin, "running", true);
		Method open = plugin.getClass().getDeclaredMethod("openQuickSearch");
		open.setAccessible(true);

		open.invoke(plugin);
		assertEquals("gotr", inputs.get(0).getValue());
		assertTrue(inputs.get(0).getCharValidator().test('A'));
		assertFalse(inputs.get(0).getCharValidator().test('<'));
		inputs.get(0).getOnClose().run();
		assertTrue(pending.isEmpty());
		assertArrayEquals(filters, repository.working());

		open.invoke(plugin);
		assertTrue(inputs.get(1).getOnDone().test(""));
		inputs.get(1).getOnClose().run();
		assertEquals(1, pending.size());
		pending.remove(0).run();
		assertEquals(Collections.singletonList(""), committed);
	}

	private static void set(WorldFilterPresetsPlugin plugin, String name, Object value) throws Exception
	{
		Field field = plugin.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(plugin, value);
	}
}
