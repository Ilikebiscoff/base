package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** Main menu: three columns of buttons. Number buttons step up and wrap around. */
public class ConfigScreen extends Screen {
	protected static final int COLUMNS = 3, W = 104, H = 18, GAP = 2;

	private int index;

	public ConfigScreen() {
		this(Component.literal("BaseHunter"));
	}

	protected ConfigScreen(Component title) {
		super(title);
	}

	@Override
	protected void init() {
		index = 0;
		Config c = Config.INSTANCE;
		action("Auto search: " + onOff(AutoFinder.INSTANCE.active()), b -> {
			AutoFinder.INSTANCE.toggle();
			b.setMessage(Component.literal("Auto search: " + onOff(AutoFinder.INSTANCE.active())));
		});
		action("Checks (" + enabledChecks() + "/" + Check.values().length + ")...", b -> Minecraft.getInstance().setScreen(new ChecksScreen()));
		action("Test alert", b -> Alerts.test());

		toggle("Start on join", () -> c.autoStart, v -> c.autoStart = v);
		toggle("Freecam", () -> c.freecam, v -> c.freecam = v);
		toggle("Logout on find", () -> c.logoutOnFind, v -> c.logoutOnFind = v);
		toggle("Stop on find", () -> c.stopOnFind, v -> c.stopOnFind = v);
		toggle("Alert sound", () -> c.alertSound, v -> c.alertSound = v);
		toggle("Alert flash", () -> c.alertFlash, v -> c.alertFlash = v);
		toggle("Base ESP", () -> c.baseEsp, v -> c.baseEsp = v);
		toggle("Unnatural ESP", () -> c.unnaturalEsp, v -> c.unnaturalEsp = v);
		toggle("Redstone ESP", () -> c.redstoneEsp, v -> c.redstoneEsp = v);
		toggle("Light ESP", () -> c.lightEsp, v -> c.lightEsp = v);
		toggle("Chest ESP", () -> c.baseBlockBoxes, v -> c.baseBlockBoxes = v);
		toggle("Player ESP", () -> c.playerEsp, v -> c.playerEsp = v);
		toggle("Tracers", () -> c.tracers, v -> c.tracers = v);
		toggle("HUD info", () -> c.hudInfo, v -> c.hudInfo = v);
		toggle("Auto update", () -> c.autoUpdate, v -> c.autoUpdate = v);

		cycle("Min chests", () -> c.minChests, v -> c.minChests = v, 2, 12, 1);
		cycle("Radius", () -> c.clusterRadius, v -> c.clusterRadius = v, 4, 24, 2);
		cycle("Scan secs", () -> c.scanSeconds, v -> c.scanSeconds = v, 4, 60, 4);
		cycle("Suspect at", () -> c.suspectScore, v -> c.suspectScore = v, 2, 20, 1);
		cycle("Confirm at", () -> c.confirmScore, v -> c.confirmScore = v, 4, 40, 2);
		cycle("Freecam secs", () -> c.freecamSeconds, v -> c.freecamSeconds = v, 4, 30, 2);

		action("Clear bases", b -> BaseDetector.INSTANCE.clearBases());
		action(Updater.statusLabel().getString(), b -> {
			Updater.onButton();
			b.setMessage(Updater.statusLabel());
		});
		action("Real base here", b -> answer(b, true));
		action("Not a base here", b -> answer(b, false));
		action("Learning log...", b -> {
			Learning.folder().toFile().mkdirs();
			Util.getPlatform().openPath(Learning.folder());
		});
		action("Done", b -> onClose());
	}

	private static void answer(Button button, boolean real) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) return;
		BaseDetector.INSTANCE.answerHere(mc.level, mc.player.blockPosition(), real);
		button.setMessage(Component.literal("Saved"));
		button.active = false;
	}

	private static long enabledChecks() {
		return java.util.Arrays.stream(Check.values()).filter(Check::enabled).count();
	}

	private static String onOff(boolean v) {
		return v ? "ON" : "OFF";
	}

	protected int top() {
		return Math.max(24, this.height / 2 - 100);
	}

	protected void resetLayout() {
		index = 0;
	}

	protected void action(String text, Button.OnPress press) {
		int left = this.width / 2 - (COLUMNS * W + (COLUMNS - 1) * GAP) / 2;
		int x = left + index % COLUMNS * (W + GAP), y = top() + index / COLUMNS * (H + GAP);
		index++;
		this.addRenderableWidget(Button.builder(Component.literal(text), press).bounds(x, y, W, H).build());
	}

	protected void toggle(String name, BooleanSupplier get, Consumer<Boolean> set) {
		action(name + ": " + onOff(get.getAsBoolean()), b -> {
			set.accept(!get.getAsBoolean());
			b.setMessage(Component.literal(name + ": " + onOff(get.getAsBoolean())));
			Config.save();
		});
	}

	private void cycle(String name, IntSupplier get, IntConsumer set, int min, int max, int step) {
		action(name + ": " + get.getAsInt(), b -> {
			int v = get.getAsInt() + step;
			set.accept(v > max ? min : v);
			b.setMessage(Component.literal(name + ": " + get.getAsInt()));
			Config.save();
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		g.centeredText(this.font, this.title, this.width / 2, top() - 14, 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		Config.save();
		Minecraft.getInstance().setScreen(null);
	}
}
