package dev.bjmaps;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.bjmaps.mixin.HandledScreenAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.MapIdComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.Generic3x3ContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * F1..F11 u otvorenom dropperu: ostavi samo vezanu mapu (kartu) u dropperu.
 * Alt+Fx dok mis stoji na mapi = veze taj taster za tu mapu.
 */
public class BjMapsClient implements ClientModInitializer {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type CFG_TYPE = new TypeToken<Map<String, Integer>>() {}.getType();
	private static final int ACTION_DELAY_TICKS = 3; // pauza izmedju klikova

	private final Map<Integer, Boolean> wasDown = new HashMap<>();
	private final ArrayDeque<int[]> queue = new ArrayDeque<>(); // {syncId, slot}
	private int cooldown = 0;
	private Map<String, Integer> bindings = new HashMap<>();
	private Path cfgPath;

	@Override
	public void onInitializeClient() {
		cfgPath = FabricLoader.getInstance().getConfigDir().resolve("bjmaps.json");
		load();
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private void tick(MinecraftClient mc) {
		if (mc.player == null || mc.interactionManager == null) { queue.clear(); return; }

		if (!(mc.currentScreen instanceof HandledScreen<?> screen)
				|| !(screen.getScreenHandler() instanceof Generic3x3ContainerScreenHandler handler)) {
			queue.clear();
			return;
		}

		// obrada reda klikova (jedan klik na nekoliko tickova)
		if (cooldown > 0) cooldown--;
		else if (!queue.isEmpty()) {
			int[] a = queue.poll();
			mc.interactionManager.clickSlot(a[0], a[1], 0, SlotActionType.QUICK_MOVE, mc.player);
			cooldown = ACTION_DELAY_TICKS;
		}

		long win = mc.getWindow().getHandle();
		boolean alt = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
				|| GLFW.glfwGetKey(win, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS;

		for (int i = 1; i <= 11; i++) {
			int key = GLFW.GLFW_KEY_F1 + (i - 1);
			if (!pressedOnce(win, key)) continue;
			if (alt) bind(mc, screen, "F" + i);
			else select(mc, handler, "F" + i);
		}
	}

	private boolean pressedOnce(long win, int key) {
		boolean down = GLFW.glfwGetKey(win, key) == GLFW.GLFW_PRESS;
		boolean was = wasDown.getOrDefault(key, false);
		wasDown.put(key, down);
		return down && !was;
	}

	private static Integer mapId(ItemStack s) {
		if (s.isEmpty() || !s.isOf(Items.FILLED_MAP)) return null;
		MapIdComponent c = s.get(DataComponentTypes.MAP_ID);
		return c == null ? null : c.id();
	}

	private void bind(MinecraftClient mc, HandledScreen<?> screen, String name) {
		Slot hov = ((HandledScreenAccessor) screen).bjmaps$getFocusedSlot();
		Integer id = hov == null ? null : mapId(hov.getStack());
		if (id == null) { msg(mc, "Stavi miša na mapu pa pritisni Alt+" + name); return; }
		bindings.put(name, id);
		save();
		msg(mc, name + " = mapa #" + id);
	}

	private void select(MinecraftClient mc, Generic3x3ContainerScreenHandler h, String name) {
		Integer want = bindings.get(name);
		if (want == null) { msg(mc, name + " nije vezan (Alt+" + name + " na mapi)"); return; }
		boolean found = false;
		queue.clear();
		for (int s = 0; s < 9; s++) {
			ItemStack st = h.getSlot(s).getStack();
			if (st.isEmpty()) continue;
			if (want.equals(mapId(st))) found = true;
			else queue.add(new int[]{h.syncId, s}); // vadi sve ostalo u inventar
		}
		msg(mc, found ? name + " -> mapa #" + want + " spremna, povuci lever"
				: "Mape #" + want + " nema u dropperu");
	}

	private void msg(MinecraftClient mc, String t) {
		if (mc.player != null) mc.player.sendMessage(Text.literal("[BJ] " + t), true);
	}

	private void load() {
		try (Reader r = Files.newBufferedReader(cfgPath)) {
			Map<String, Integer> m = GSON.fromJson(r, CFG_TYPE);
			if (m != null) bindings = m;
		} catch (Exception ignored) {}
	}

	private void save() {
		try (Writer w = Files.newBufferedWriter(cfgPath)) {
			GSON.toJson(bindings, w);
		} catch (Exception ignored) {}
	}
}
