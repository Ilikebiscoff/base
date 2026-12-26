package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Set;

/** One toggle per {@link Check}, with its points. */
public class ChecksScreen extends ConfigScreen {
	public ChecksScreen() {
		super(Component.literal("Base checks (points)"));
	}

	@Override
	protected void init() {
		resetLayout();
		for (Check c : Check.values()) {
			action(label(c), b -> {
				Set<String> off = Config.INSTANCE.disabledChecks;
				if (!off.remove(c.name())) off.add(c.name());
				b.setMessage(Component.literal(label(c)));
				Config.save();
			});
		}
		action("Back", b -> onClose());
	}

	private static String label(Check c) {
		return (c.enabled() ? "§a" : "§8") + c.label + " " + c.points();
	}

	@Override
	protected int top() {
		return Math.max(16, this.height / 2 - 105);
	}

	@Override
	public void onClose() {
		Config.save();
		Minecraft.getInstance().setScreen(new ConfigScreen());
	}
}
