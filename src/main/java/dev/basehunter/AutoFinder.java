package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hands-off loop: scan -> freecam pass over anything suspicious -> /rtp, click through its menu, wait for the
 * teleport -> scan again. A confirmed base is saved and, if enabled, logs out.
 */
public class AutoFinder {
	public static final AutoFinder INSTANCE = new AutoFinder();

	public enum State { OFF, SCAN, INVESTIGATE, SEND_RTP, MENU, WAIT_TELEPORT, LOGOUT }

	private static final int TELEPORT_TIMEOUT = 20 * 40;
	private static final int CLICK_COOLDOWN = 6;
	private static final int LOGOUT_DELAY = 60;      // let the alert play first

	private State state = State.OFF;
	private int timer;
	private int sinceClick;
	private int step;
	private Vec3 origin = Vec3.ZERO;
	private Object originLevel;
	public int teleports;
	private BaseDetector.Base suspect;

	public State state() {
		return state;
	}

	public boolean active() {
		return state != State.OFF;
	}

	public void toggle() {
		if (active()) stop("Stopped"); else start();
	}

	public void start() {
		state = State.SCAN;
		timer = 0;
		teleports = 0;
		say("Auto base search started");
	}

	public void stop(String why) {
		if (state == State.OFF) return;
		state = State.OFF;
		suspect = null;
		Freecam.stop(Minecraft.getInstance());
		say(why + " - auto search off");
	}

	private void say(String msg) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[BaseHunter] " + msg));
	}

	public void tick(Minecraft mc) {
		if (state == State.OFF) return;
		if (mc.player == null || mc.level == null || mc.gameMode == null) return;
		Config cfg = Config.INSTANCE;
		timer++;
		sinceClick++;
		if (mc.player.isDeadOrDying() && state != State.LOGOUT) {
			Freecam.stop(mc);
			if (timer % 40 == 0) mc.player.respawn();
			if (state != State.SCAN) { state = State.SCAN; timer = 0; }
			return;
		}

		switch (state) {
			case SCAN -> {
				suspect = BaseDetector.INSTANCE.nextSuspect(mc.level);
				if (suspect != null) {
					investigate(mc, cfg);
					return;
				}
				// Finish scanning what is loaded, but don't wait forever on a server that keeps sending chunks.
				boolean done = BaseDetector.INSTANCE.idle() || timer >= cfg.scanSeconds * 60;
				if (timer >= cfg.scanSeconds * 20 && done) {
					state = State.SEND_RTP;
					timer = 0;
				}
			}
			case INVESTIGATE -> {
				int length = cfg.freecam ? cfg.freecamSeconds * 20 : 40;
				if (timer == length / 2) BaseDetector.INSTANCE.rescanAround(suspect.center, 2);
				if (timer == length * 3 / 4) suspect.screenshot = Learning.screenshot("spot");
				if (timer >= length) finishInvestigation(mc, cfg);
			}
			case LOGOUT -> {
				if (timer >= LOGOUT_DELAY) logout(mc);
			}
			case SEND_RTP -> {
				origin = mc.player.position();
				originLevel = mc.level;
				step = 0;
				mc.player.connection.sendCommand(cfg.rtpCommand);
				state = cfg.rtpClicks.isEmpty() ? State.WAIT_TELEPORT : State.MENU;
				timer = 0;
			}
			case MENU -> {
				if (timer > cfg.rtpRetrySeconds * 20) { Learning.rtpProblem(menuProblem(mc, cfg.rtpClicks.get(step))); state = State.SEND_RTP; timer = 0; return; }
				if (clickByName(mc, cfg.rtpClicks.get(step))) {
					timer = 0;
					if (++step >= cfg.rtpClicks.size()) state = State.WAIT_TELEPORT;
				}
			}
			case WAIT_TELEPORT -> {
				boolean moved = mc.level != originLevel || mc.player.position().distanceToSqr(origin) > 64 * 64;
				if (moved) {
					if (mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
					teleports++;
					Learning.teleported();
					state = State.SCAN;
					timer = 0;
				} else if (timer > TELEPORT_TIMEOUT) {
					Learning.rtpProblem("no teleport after /" + cfg.rtpCommand + " and clicking " + cfg.rtpClicks);
					state = State.SEND_RTP;
					timer = 0;
				}
			}
			default -> {}
		}
	}

	private void investigate(Minecraft mc, Config cfg) {
		state = State.INVESTIGATE;
		timer = 0;
		say("Checking " + suspect.center.toShortString() + " (score " + suspect.score + ": " + suspect.reasonText() + ")");
		BaseDetector.INSTANCE.rescanAround(suspect.center, 2);
		if (cfg.freecam) Freecam.start(mc, suspect.bounds, cfg.freecamSeconds * 20);
	}

	private void finishInvestigation(Minecraft mc, Config cfg) {
		Freecam.stop(mc);
		BaseDetector.Base b = suspect;
		BaseDetector.INSTANCE.recheck(b);
		timer = 0;
		if (b.score < cfg.confirmScore) {
			b.status = BaseDetector.Status.DISMISSED;
			Learning.spot(b, false);
			state = State.SCAN;
			say("Not a base (score " + b.score + ")");
			return;
		}
		BaseDetector.INSTANCE.confirm(b);
		if (cfg.logoutOnFind) state = State.LOGOUT;
		else if (cfg.stopOnFind) stop("Base found");
		else state = State.SCAN;
	}

	private void logout(Minecraft mc) {
		BaseDetector.Base b = suspect;
		state = State.OFF;
		suspect = null;
		String where = b.center.getX() + ", " + b.center.getY() + ", " + b.center.getZ();
		mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
		mc.setScreen(new FoundScreen(b, where));
	}

	private static String menuProblem(Minecraft mc, String wanted) {
		if (!(mc.screen instanceof AbstractContainerScreen<?>)) return "no menu opened while waiting for \"" + wanted + "\"";
		List<String> names = new ArrayList<>();
		for (Slot slot : mc.player.containerMenu.slots) {
			if (!(slot.container instanceof Inventory) && slot.hasItem()) names.add(slot.getItem().getHoverName().getString());
		}
		return "\"" + wanted + "\" is not in the menu \"" + mc.screen.getTitle().getString() + "\", which has " + names
			+ ". Set rtpClicks to match";
	}

	/** Clicks the first slot whose item name contains {@code name} in the open container. Returns true if clicked. */
	private boolean clickByName(Minecraft mc, String name) {
		if (!(mc.screen instanceof AbstractContainerScreen<?>)) return false;
		if (sinceClick < CLICK_COOLDOWN) return false;
		AbstractContainerMenu menu = mc.player.containerMenu;
		String needle = name.toLowerCase(Locale.ROOT);
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory) continue; // never click our own items
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) continue;
			if (stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(needle)) {
				mc.gameMode.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.PICKUP, mc.player);
				sinceClick = 0;
				return true;
			}
		}
		return false;
	}

	/** Prints every named item in the open container to chat, so you can fill in rtpClicks for a new server. */
	public static void dumpMenu(Minecraft mc) {
		if (mc.player == null || mc.screen == null) return;
		mc.player.sendSystemMessage(Component.literal("[BaseHunter] Menu: " + mc.screen.getTitle().getString()));
		for (Slot slot : mc.player.containerMenu.slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) continue;
			String line = "slot " + slot.index + ": " + stack.getHoverName().getString();
			mc.player.sendSystemMessage(Component.literal(line));
			BaseHunterClient.LOGGER.info(line);
		}
	}
}
