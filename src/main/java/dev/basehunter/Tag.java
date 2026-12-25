package dev.basehunter;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Everything the scanner records about a block. {@link Check} turns counts of these into a verdict. */
public enum Tag {
	/** Chests generate too, so they only matter in clusters. */
	CHEST(Group.CONTAINER),
	// Never placed by world generation (see unnatural_blocks.txt).
	SHULKER(Group.CONTAINER),
	BEACON(Group.UNNATURAL), ENCHANTING(Group.UNNATURAL), LODESTONE(Group.UNNATURAL), ANVIL(Group.UNNATURAL),
	MINERAL(Group.UNNATURAL), CONCRETE(Group.UNNATURAL), QUARTZ(Group.UNNATURAL), GLASS(Group.UNNATURAL),
	COPPER(Group.UNNATURAL), SIGN(Group.UNNATURAL), DECORATION(Group.UNNATURAL), PORTAL(Group.UNNATURAL),
	OTHER_UNNATURAL(Group.UNNATURAL), ROTATED_DEEPSLATE(Group.UNNATURAL),
	// Every redstone component except ores, whether or not it can generate.
	WIRING(Group.REDSTONE), PISTON(Group.REDSTONE), OBSERVER(Group.REDSTONE), HOPPER(Group.REDSTONE),
	DROPPER(Group.REDSTONE), SWITCH(Group.REDSTONE), RAIL(Group.REDSTONE), OUTPUT(Group.REDSTONE),
	OTHER_REDSTONE(Group.REDSTONE),
	ARMOR_STAND(Group.ARMOR_STAND),
	// Found by light or geometry, not by block type.
	LIGHT(Group.LIGHT), HIDDEN_LIGHT(Group.LIGHT), TUNNEL(Group.TUNNEL),
	// Only counted per chunk.
	AMETHYST_FULL(Group.COUNT), AMETHYST_BUD(Group.COUNT), KELP_OLD(Group.COUNT), KELP_YOUNG(Group.COUNT),
	/** One of these means a generated structure; the minor ones need several. */
	STRUCTURE(Group.COUNT), STRUCTURE_MINOR(Group.COUNT);

	public enum Group {
		CONTAINER(0xFFC030), UNNATURAL(0xFF50FF), REDSTONE(0xFF4030), ARMOR_STAND(0xFFFFFF), LIGHT(0xFFFF60),
		TUNNEL(0x60FF90), COUNT(0);

		public final int color;

		Group(int color) {
			this.color = color;
		}
	}

	public static final Tag[] ALL = values();

	public final Group group;

	Tag(Group group) {
		this.group = group;
	}

	/** Clustered tags are stored as positions, the rest only as per-chunk counts. */
	public boolean clustered() {
		return group != Group.COUNT;
	}

	private static final Map<Block, Tag> BY_BLOCK = new IdentityHashMap<>();

	public static void init() {
		Set<String> unnatural = readUnnatural();
		for (Block b : BuiltInRegistries.BLOCK) {
			String id = BuiltInRegistries.BLOCK.getKey(b).getPath();
			Tag tag = redstone(id);
			if (tag == null && b instanceof ChestBlock) tag = CHEST;
			if (tag == null && unnatural.contains(id)) tag = unnatural(b, id);
			if (tag == null) tag = marker(id);
			if (tag != null) BY_BLOCK.put(b, tag);
		}
	}

	private static Set<String> readUnnatural() {
		Set<String> out = new HashSet<>();
		try (BufferedReader r = new BufferedReader(new InputStreamReader(
			Tag.class.getResourceAsStream("/assets/basehunter/unnatural_blocks.txt"), StandardCharsets.UTF_8))) {
			r.lines().map(String::trim).filter(s -> !s.isEmpty()).forEach(out::add);
		} catch (Exception e) {
			BaseHunterClient.LOGGER.error("Could not read the unnatural block list", e);
		}
		return out;
	}

	public static Tag of(BlockState state) {
		Block b = state.getBlock();
		// Generated deepslate always points up; only a player placing it turns it sideways.
		if (b == Blocks.DEEPSLATE) return state.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y ? null : ROTATED_DEEPSLATE;
		if (b == Blocks.KELP) return state.getValue(BlockStateProperties.AGE_25) == 25 ? KELP_OLD : KELP_YOUNG;
		return BY_BLOCK.get(b);
	}

	private static Tag redstone(String id) {
		if (id.endsWith("_button") || id.endsWith("_pressure_plate")) return SWITCH;
		if (id.endsWith("copper_bulb")) return OUTPUT;
		return switch (id) {
			case "redstone_wire", "redstone_torch", "redstone_wall_torch", "redstone_block", "repeater", "comparator" -> WIRING;
			case "piston", "sticky_piston", "piston_head", "slime_block", "honey_block" -> PISTON;
			case "observer", "daylight_detector", "calibrated_sculk_sensor" -> OBSERVER;
			case "hopper" -> HOPPER;
			case "dispenser", "dropper", "crafter" -> DROPPER;
			case "lever", "tripwire_hook", "target" -> SWITCH;
			case "rail", "powered_rail", "detector_rail", "activator_rail" -> RAIL;
			case "redstone_lamp", "note_block" -> OUTPUT;
			case "tnt", "tripwire", "lectern", "jukebox", "iron_door", "iron_trapdoor", "sculk_sensor", "lightning_rod" -> OTHER_REDSTONE;
			default -> null;
		};
	}

	private static Tag unnatural(Block b, String id) {
		if (b instanceof ShulkerBoxBlock) return SHULKER;
		if (b instanceof AnvilBlock) return ANVIL;
		if (id.contains("concrete")) return CONCRETE;
		if (id.contains("quartz")) return QUARTZ;
		if (id.contains("glass")) return GLASS;
		if (id.contains("copper")) return COPPER;
		if (id.endsWith("sign") || id.endsWith("banner")) return SIGN;
		if (id.endsWith("shelf") || id.contains("candle") || id.startsWith("potted_") || id.endsWith("_head") || id.endsWith("_skull")) return DECORATION;
		return switch (id) {
			case "beacon", "conduit" -> BEACON;
			case "enchanting_table" -> ENCHANTING;
			case "lodestone" -> LODESTONE;
			case "iron_block", "emerald_block", "netherite_block", "raw_gold_block" -> MINERAL;
			case "nether_portal" -> PORTAL;
			default -> OTHER_UNNATURAL;
		};
	}

	private static Tag marker(String id) {
		return switch (id) {
			case "amethyst_cluster" -> AMETHYST_FULL;
			case "small_amethyst_bud", "medium_amethyst_bud", "large_amethyst_bud" -> AMETHYST_BUD;
			case "bell", "trial_spawner", "vault", "reinforced_deepslate", "sculk_shrieker", "end_portal_frame",
				"infested_stone_bricks", "infested_mossy_stone_bricks" -> STRUCTURE;
			case "dirt_path", "cobweb", "netherrack", "chiseled_sandstone", "mossy_cobblestone", "sculk", "chiseled_tuff",
				"chiseled_tuff_bricks" -> STRUCTURE_MINOR;
			default -> null;
		};
	}

	/** Light sources that are there without a player: anything else glowing underground was placed. */
	public static boolean glowsNaturally(BlockState state) {
		String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return switch (id) {
			case "lava", "fire", "magma_block", "glow_lichen", "cave_vines", "cave_vines_plant", "sea_pickle", "brown_mushroom",
				"redstone_ore", "deepslate_redstone_ore", "sculk_catalyst", "sculk_sensor", "sculk_shrieker", "trial_spawner",
				"vault", "spawner", "firefly_bush", "end_portal_frame", "end_portal", "crying_obsidian" -> true;
			default -> id.contains("amethyst");
		};
	}
}
