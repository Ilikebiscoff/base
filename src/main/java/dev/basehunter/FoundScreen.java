package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Shown after logging out on a find, so the coordinates are still on screen. */
public class FoundScreen extends Screen {
	private List<Button> answers = List.of();
	private final String where;
	private final BaseDetector.Base base;

	public FoundScreen(BaseDetector.Base base, String where) {
		super(Component.literal("Base found - logged out"));
		this.where = where;
		this.base = base;
	}

	@Override
	protected void init() {
		int y = this.height / 2 + 50;
		this.addRenderableWidget(Button.builder(Component.literal("Copy coordinates"),
			b -> Minecraft.getInstance().keyboardHandler.setClipboard(where)).bounds(this.width / 2 - 104, y, 102, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Title screen"), b -> onClose())
			.bounds(this.width / 2 + 2, y, 102, 20).build());
		Button real = Button.builder(Component.literal("Real base"), b -> answer(b, true))
			.bounds(this.width / 2 - 104, y + 24, 102, 20).build();
		Button wrong = Button.builder(Component.literal("False alarm"), b -> answer(b, false))
			.bounds(this.width / 2 + 2, y + 24, 102, 20).build();
		answers = List.of(this.addRenderableWidget(real), this.addRenderableWidget(wrong));
	}

	/** The other button stays usable, to correct a misclick. */
	private void answer(Button clicked, boolean isBase) {
		Learning.answer(base, isBase, true);
		for (Button b : answers) b.active = b != clicked;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		int x = this.width / 2, y = this.height / 2 - 60;
		g.centeredText(this.font, this.title, x, y, 0xFFFF6060);
		g.centeredText(this.font, where, x, y + 20, 0xFFFFFFFF);
		g.centeredText(this.font, "Score " + base.score, x, y + 34, 0xFFB0B0B0);
		y += 48;
		for (FormattedCharSequence line : this.font.split(Component.literal(base.reasonText()), Math.min(300, this.width - 20))) {
			g.centeredText(this.font, line, x, y, 0xFFB0B0B0);
			y += 10;
		}
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().setScreen(new TitleScreen());
	}
}
