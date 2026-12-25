package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Shown after logging out on a find, so the coordinates are still on screen. */
public class FoundScreen extends Screen {
	private final String where;
	private final int score;
	private final String reasons;

	public FoundScreen(String where, int score, String reasons) {
		super(Component.literal("Base found - logged out"));
		this.where = where;
		this.score = score;
		this.reasons = reasons;
	}

	@Override
	protected void init() {
		int y = this.height / 2 + 50;
		this.addRenderableWidget(Button.builder(Component.literal("Copy coordinates"),
			b -> Minecraft.getInstance().keyboardHandler.setClipboard(where)).bounds(this.width / 2 - 104, y, 102, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Title screen"), b -> onClose())
			.bounds(this.width / 2 + 2, y, 102, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		int x = this.width / 2, y = this.height / 2 - 60;
		g.centeredText(this.font, this.title, x, y, 0xFFFF6060);
		g.centeredText(this.font, where, x, y + 20, 0xFFFFFFFF);
		g.centeredText(this.font, "Score " + score, x, y + 34, 0xFFB0B0B0);
		y += 48;
		for (FormattedCharSequence line : this.font.split(Component.literal(reasons), Math.min(300, this.width - 20))) {
			g.centeredText(this.font, line, x, y, 0xFFB0B0B0);
			y += 10;
		}
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().setScreen(new TitleScreen());
	}
}
