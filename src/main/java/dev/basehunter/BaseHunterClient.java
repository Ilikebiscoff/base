package dev.basehunter;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BaseHunterClient implements ClientModInitializer {
	public static final String MOD_ID = "basehunter";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final int AUTO_START_TICKS = 100;

	private static int joinedTicks = -1;
	private static KeyMapping openGui;
	private static KeyMapping toggleAuto;
	private static KeyMapping dumpMenu;

	@Override
	public void onInitializeClient() {
		Config.load();
		Finds.load();
		Tag.init();
		Learning.load();
		Updater.checkAsync(false);

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openGui = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.basehunter.gui", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
		toggleAuto = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.basehunter.auto", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_CONTROL, category));

		dumpMenu = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.basehunter.dump", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_END, category));

		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> BaseDetector.INSTANCE.onChunkLoad(chunk));
		ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> BaseDetector.INSTANCE.onChunkUnload(chunk));
		// Key mappings don't fire while a menu is open, so the dump key is read from the screen itself.
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof AbstractContainerScreen<?>)) return;
			ScreenKeyboardEvents.afterKeyPress(screen).register((s, event) -> {
				if (dumpMenu.matches(event)) AutoFinder.dumpMenu(client);
			});
		});
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> joinedTicks = 0);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> BaseDetector.INSTANCE.reset());

		ClientTickEvents.END_CLIENT_TICK.register(this::tick);

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "esp"), Esp::render);
	}

	private void tick(Minecraft mc) {
		while (openGui.consumeClick()) {
			if (mc.screen == null) {
				Config.load(); // pick up edits to the file
				mc.setScreen(new ConfigScreen());
			}
		}
		while (toggleAuto.consumeClick()) {
			if (mc.player != null) AutoFinder.INSTANCE.toggle();
		}
		Updater.tick(mc);
		autoStart(mc);
		BaseDetector.INSTANCE.tick(mc);
		AutoFinder.INSTANCE.tick(mc);
		Freecam.tick(mc);
		Alerts.tick(mc);
	}

	private void autoStart(Minecraft mc) {
		if (joinedTicks < 0 || mc.player == null) return;
		if (++joinedTicks < AUTO_START_TICKS) return;
		joinedTicks = -1;
		if (Config.INSTANCE.autoStart && !mc.hasSingleplayerServer() && !AutoFinder.INSTANCE.active()) AutoFinder.INSTANCE.start();
	}
}
