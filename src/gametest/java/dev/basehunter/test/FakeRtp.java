package dev.basehunter.test;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A server-side /rtp with the same two menus as the real thing. */
public class FakeRtp implements ModInitializer {
	public static final int TARGET = 3000;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(Commands.literal("rtp").executes(ctx -> {
			ServerPlayer player = ctx.getSource().getPlayerOrException();
			open(player, "Overworld", () -> open(player, "NA East", () -> {
				player.closeContainer();
				player.teleportTo(TARGET + 0.5, -60, 0.5);
			}));
			return 1;
		})));
	}

	private static void open(ServerPlayer player, String item, Runnable onClick) {
		SimpleContainer box = new SimpleContainer(27);
		ItemStack stack = new ItemStack(Items.GRASS_BLOCK);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(item));
		box.setItem(11, stack);
		player.openMenu(new SimpleMenuProvider((id, inv, p) -> new ChestMenu(MenuType.GENERIC_9x3, id, inv, box, 3) {
			@Override
			public void clicked(int slot, int button, ContainerInput input, Player who) {
				if (slot == 11) onClick.run();
			}
		}, Component.literal("RTP")));
	}
}
