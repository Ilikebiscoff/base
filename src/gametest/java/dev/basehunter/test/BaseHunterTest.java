package dev.basehunter.test;

import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import dev.basehunter.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class BaseHunterTest implements FabricClientGameTest {
	/** Blocks for each check, inside a block of stone from 20,-60,-15 to 50,-40,15. */
	private static final Map<Check, String[]> CASES = new EnumMap<>(Check.class);

	private static void row(Check check, String block, int count) {
		CASES.put(check, rowCommands(block, count, -55));
	}

	private static String[] rowCommands(String block, int count, int y) {
		List<String> out = new ArrayList<>();
		for (int left = count, z = -4; left > 0; left -= 8, z++) {
			out.add("fill 28 " + y + " " + z + " " + (27 + Math.min(8, left)) + " " + y + " " + z + " " + block);
		}
		return out.toArray(String[]::new);
	}

	static {
		row(Check.CHEST_CLUSTER, "chest", 5);
		row(Check.SHULKER_BOX, "red_shulker_box", 1);
		row(Check.BEACON_PLACED, "beacon", 1);
		row(Check.ENCHANT_SETUP, "enchanting_table", 1);
		row(Check.LODESTONES, "lodestone", 1);
		row(Check.ANVILS, "anvil", 1);
		row(Check.MINERALS, "iron_block", 2);
		row(Check.CONCRETE_BUILD, "white_concrete_powder", 8);
		row(Check.QUARTZ_BUILD, "quartz_bricks", 8);
		row(Check.GLASS_BUILD, "blue_stained_glass", 6);
		row(Check.COPPER_BUILD, "cut_copper", 8);
		row(Check.SIGNS, "oak_sign", 2);
		row(Check.DECORATIONS, "oak_shelf", 3);
		row(Check.NETHER_PORTAL, "nether_portal", 1);
		row(Check.UNNATURAL_BLOCKS, "mangrove_planks", 12);
		CASES.put(Check.ARMOR_STANDS, new String[]{"fill 30 -55 0 30 -54 0 air", "summon armor_stand 30.5 -55 0.5"});
		row(Check.REDSTONE_WIRING, "repeater", 5);
		row(Check.PISTONS, "sticky_piston", 3);
		row(Check.OBSERVERS, "observer", 2);
		row(Check.HOPPERS, "hopper", 3);
		row(Check.DROPPERS, "dispenser", 3);
		row(Check.SWITCHES, "lever", 4);
		row(Check.RAILS, "rail", 8);
		row(Check.REDSTONE_OUTPUTS, "redstone_lamp", 2);
		CASES.put(Check.ABNORMAL_LIGHT, new String[]{"fill 30 -56 -4 40 -50 4 air", "setblock 35 -53 0 glowstone"});
		CASES.put(Check.UNNATURAL_LIGHT, new String[]{"fill 30 -56 -4 40 -50 4 air", "setblock 31 -53 0 lantern[hanging=true]", "setblock 39 -53 0 torch"});
		row(Check.AMETHYST_GROWTH, "amethyst_cluster", 12);
		row(Check.KELP_GROWTH, "kelp[age=25]", 30);
		row(Check.TURNED_DEEPSLATE, "deepslate[axis=x]", 3);
		CASES.put(Check.MINED_TUNNEL, new String[]{"fill 32 -55 5 47 -54 5 air"});
	}

	/** Blocks that generate or are used in fights, and ores: a pile of them must mean nothing. */
	private static final String[] IGNORED = {
		"barrel", "furnace", "red_bed", "ender_chest", "obsidian", "respawn_anchor", "cobweb", "crafting_table", "brewing_stand",
		"bookshelf", "diamond_block", "gold_block", "redstone_ore", "deepslate_redstone_ore", "iron_ore"
	};

	@Override
	public void runTest(ClientGameTestContext context) {
		Config cfg = Config.INSTANCE;
		cfg.autoUpdate = false;
		context.waitTicks(5);
		if (Check.values().length != 30) throw new AssertionError("expected 30 checks");

		String only = System.getenv("BASEHUNTER_TEST"); // "checks" or "loop", both when unset
		if ("terrain".equals(only)) {
			sampleTerrain(context, cfg);
			return;
		}
		if ("structures".equals(only)) {
			sampleStructures(context, cfg);
			return;
		}
		if (!"loop".equals(only)) runChecks(context, cfg);
		if (!"checks".equals(only)) runLoop(context, cfg);
	}

	/** Not a pass/fail test: prints what untouched terrain scores, for tuning the points. */
	private void sampleTerrain(ClientGameTestContext context, Config cfg) {
		cfg.autoStart = false;
		Properties props = new Properties();
		props.setProperty("view-distance", "8");
		props.setProperty("server-port", Objects.requireNonNullElse(System.getenv("BASEHUNTER_PORT"), "25565"));
		context.runOnClient(mc -> mc.options.renderDistance().set(8));
		try (TestDedicatedServerContext world = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(BaseHunterTest::seed).createServer(props); TestServerConnection c = world.connect()) {
			world.runCommand("gamemode spectator @a");
			long end = System.currentTimeMillis() + 45_000;
			for (int i = 1, chunks = 0; System.currentTimeMillis() < end; i++) {
				world.runCommand("tp @a " + i * 1500 + " 150 " + (i % 3 * 1500));
				context.waitTicks(20);
				chunks += waitScanned(context);
				context.runOnClient(mc -> {
					BlockPos here = mc.player.blockPosition();
					System.out.println("[terrain] " + mc.level.getBiome(here).getRegisteredName() + ", surface at "
						+ mc.level.getHeight(Heightmap.Types.WORLD_SURFACE, here.getX(), here.getZ()));
				});
				printBases(context, "stop " + i + ", " + chunks + " chunks so far");
			}
		}
	}

	/** Like sampleTerrain, but for the generated structures most likely to be mistaken for a base. */
	private void sampleStructures(ClientGameTestContext context, Config cfg) {
		cfg.autoStart = false;
		String[] places = {
			"structure village_plains 64", "structure village_desert 64", "structure village_savanna 64",
			"structure village_snowy 64", "structure village_taiga 64", "structure pillager_outpost 64",
			"structure trial_chambers 0", "structure trial_chambers 0", "structure mineshaft_mesa 40", "structure mineshaft_mesa 40",
			"structure stronghold 20", "structure ancient_city -30", "structure mansion 64", "structure desert_pyramid 64",
			"structure jungle_pyramid 64", "structure igloo 64", "structure shipwreck_beached 64", "structure ruined_portal 64",
			"structure trail_ruins 60", "feature amethyst_geode 10", "feature amethyst_geode 10", "feature amethyst_geode 10",
			"feature amethyst_geode 10", "feature monster_room 10"
		};
		// BASEHUNTER_PLACES="structure mineshaft 20;..." samples just those.
		if (System.getenv("BASEHUNTER_PLACES") != null) places = System.getenv("BASEHUNTER_PLACES").split(";");
		Properties props = new Properties();
		props.setProperty("view-distance", "7");
		props.setProperty("server-port", Objects.requireNonNullElse(System.getenv("BASEHUNTER_PORT"), "25565"));
		context.runOnClient(mc -> mc.options.renderDistance().set(7));
		try (TestDedicatedServerContext world = context.worldBuilder().adjustSettings(BaseHunterTest::deepStone).createServer(props); TestServerConnection c = world.connect()) {
			world.runCommand("gamemode spectator @a");
			// BASEHUNTER_SLICE=1/3 does every third one, so several clients can share the work.
			String[] slice = Objects.requireNonNullElse(System.getenv("BASEHUNTER_SLICE"), "0/1").split("/");
			int from = Integer.parseInt(Objects.requireNonNullElse(System.getenv("BASEHUNTER_FROM"), "0"));
			for (int i = from + Integer.parseInt(slice[0]); i < places.length; i += Integer.parseInt(slice[1])) {
				String[] p = places[i].split(" ");
				int x = (i + 1) * 640;
				world.runCommand("tp @a " + x + " 80 0");
				context.waitTicks(10);
				waitScanned(context);
				context.runOnClient(mc -> System.out.println("[terrain] ground at " + mc.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, 0)));
				world.runCommand("place " + p[0] + " minecraft:" + p[1] + " " + x + " " + p[2] + " 0");
				context.waitTicks(30);
				context.runOnClient(mc -> {
					BaseDetector.INSTANCE.clearBases();
					BaseDetector.INSTANCE.rescanAround(new BlockPos(x, 64, 0), 7);
				});
				context.waitTicks(2);
				waitScanned(context);
				printBases(context, String.join(" ", p));
			}
		}
	}

	// The harness takes the terrain from the create-world screen, not from server.properties.
	private static void seed(WorldCreationUiState state) {
		state.setSeed(Objects.requireNonNullElse(System.getenv("BASEHUNTER_SEED"), "1"));
	}

	/** 126 blocks of stone, quick to generate. Ordinary mineshafts end up below its bedrock, so use mineshaft_mesa. */
	private static void deepStone(WorldCreationUiState state) {
		seed(state);
		state.setGenerateStructures(false);
		state.updateDimensions((registries, dimensions) -> {
			Holder<Biome> plains = registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
			FlatLevelGeneratorSettings flat = new FlatLevelGeneratorSettings(Optional.empty(), plains, List.of());
			flat.getLayersInfo().add(new FlatLayerInfo(1, Blocks.BEDROCK));
			flat.getLayersInfo().add(new FlatLayerInfo(126, Blocks.STONE));
			flat.getLayersInfo().add(new FlatLayerInfo(1, Blocks.GRASS_BLOCK));
			flat.updateLayers();
			return dimensions.replaceOverworldGenerator(registries, new FlatLevelSource(flat));
		});
	}

	/** Until no new chunks arrive and all are scanned. */
	private static int waitScanned(ClientGameTestContext context) {
		int[] last = {0, 0};
		context.waitFor(mc -> {
			int n = BaseDetector.INSTANCE.loadedChunks();
			last[1] = n == last[0] && BaseDetector.INSTANCE.idle() ? last[1] + 1 : 0;
			last[0] = n;
			return last[1] > 25;
		}, 2400);
		return last[0];
	}

	private static void printBases(ClientGameTestContext context, String what) {
		context.runOnClient(mc -> {
			System.out.println("[terrain] " + what + ": " + BaseDetector.INSTANCE.bases.size() + " spots, saw " + BaseDetector.INSTANCE.totals());
			for (BaseDetector.Base b : BaseDetector.INSTANCE.bases) {
				System.out.println("[terrain]    " + b.score + " " + b.status + " at " + b.center.toShortString() + ": " + b.reasonText());
			}
			BaseDetector.INSTANCE.clearBases();
		});
	}

	private void runChecks(ClientGameTestContext context, Config cfg) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getClientLevel().waitForChunksRender();
			for (String rule : new String[]{"advance_time", "random_tick_speed", "block_drops"}) {
				world.getServer().runCommand("gamerule " + rule + (rule.equals("random_tick_speed") ? " 0" : " false"));
			}
			testMenus(context);
			testChecks(context, world, cfg);
		}
	}

	private void testChecks(ClientGameTestContext context, TestSingleplayerContext world, Config cfg) {
		cfg.suspectScore = 1;
		cfg.confirmScore = 1000;
		List<String> failed = new ArrayList<>();
		rebuildStone(world);
		sync(context, world);
		Set<Check> empty = scan(context);
		if (!empty.isEmpty()) failed.add("plain stone gave " + empty);

		for (Map.Entry<Check, String[]> e : CASES.entrySet()) {
			rebuildStone(world);
			for (String c : e.getValue()) world.getServer().runCommand(c + (c.startsWith("summon") || c.endsWith("air") ? "" : " strict"));
			sync(context, world);
			if (e.getKey() == Check.UNNATURAL_LIGHT) {
				context.waitFor(mc -> mc.level.getBrightness(LightLayer.BLOCK, new BlockPos(31, -53, 1)) == 14
					&& mc.level.getBrightness(LightLayer.BLOCK, new BlockPos(39, -53, 1)) == 13);
			}
			if (e.getKey() == Check.ARMOR_STANDS) context.waitTicks(30);
			if (e.getKey() == Check.ABNORMAL_LIGHT) {
				context.waitFor(mc -> mc.level.getBrightness(LightLayer.BLOCK, new BlockPos(35, -53, 1)) == 14);
				// What an anti-xray server sends: the real light, but with the glowing block swapped for stone.
				context.runOnClient(mc -> {
					var chunk = mc.level.getChunkAt(new BlockPos(35, -53, 0));
					chunk.getSection(chunk.getSectionIndex(-53)).setBlockState(35 & 15, -53 & 15, 0, Blocks.STONE.defaultBlockState());
				});
			}
			Set<Check> got = scan(context);
			System.out.println("[check] " + e.getKey() + " -> " + got);
			if (!got.contains(e.getKey())) failed.add(e.getKey() + " gave " + got);
			if (e.getKey() == Check.ARMOR_STANDS) {
				world.getServer().runCommand("kill @e[type=armor_stand]");
				context.waitTicks(30);
			}
		}

		for (String block : IGNORED) {
			rebuildStone(world);
			for (String c : rowCommands(block, 12, -55)) world.getServer().runCommand(c + " strict");
			sync(context, world);
			Set<Check> got = scan(context);
			Map<Tag, Integer> saw = context.computeOnClient(mc -> BaseDetector.INSTANCE.totals());
			System.out.println("[ignored] " + block + " -> " + got + " " + saw);
			if (!got.isEmpty()) failed.add(block + " should be ignored, gave " + got);
		}
		testEsp(context, world, failed);

		// The same chest cluster next to a village bell must not count.
		rebuildStone(world);
		for (String c : CASES.get(Check.CHEST_CLUSTER)) world.getServer().runCommand(c);
		world.getServer().runCommand("setblock 30 -55 3 bell");
		sync(context, world);
		Set<Check> village = scan(context);
		if (village.contains(Check.CHEST_CLUSTER)) failed.add("village gave " + village);

		world.getServer().runCommand("fill 20 -60 -15 50 -40 15 air strict");
		sync(context, world);
		if (!failed.isEmpty()) throw new AssertionError("Checks failed: " + failed);
	}

	/** Every redstone component and unnatural block gets a box; ores and single chests don't. */
	private static void testEsp(ClientGameTestContext context, TestSingleplayerContext world, List<String> failed) {
		world.getServer().runCommand("fill 20 -60 -15 50 -40 15 air strict");
		Map<String, Boolean> blocks = new LinkedHashMap<>();
		for (String b : new String[]{"redstone_wire", "repeater", "dispenser", "hopper", "tnt", "rail", "note_block", "lever", "beacon", "white_concrete_powder"}) blocks.put(b, true);
		for (String b : new String[]{"redstone_ore", "deepslate_redstone_ore", "obsidian", "barrel"}) blocks.put(b, false);
		int x = 28;
		for (String b : blocks.keySet()) world.getServer().runCommand("setblock " + x++ + " -55 0 " + b + " strict");
		world.getServer().runCommand("summon armor_stand 32.5 -60 3.5");
		world.getServer().runCommand("tp @a 35 -57 -9 0 -5");
		BlockPos lone = new BlockPos(-40, -60, 0); // a single chest can be a shipwreck's or a dungeon's
		world.getServer().runCommand("setblock -40 -60 0 chest");
		sync(context, world);
		context.waitTicks(30);
		scan(context);
		// The background refresh has to find this one by itself.
		context.waitFor(mc -> BaseDetector.INSTANCE.totals().containsKey(Tag.CHEST), 1200);
		context.waitTicks(15);
		Map<BlockPos, Tag> shown = context.computeOnClient(mc -> {
			Map<BlockPos, Tag> out = new HashMap<>();
			for (BaseDetector.Hit h : BaseDetector.INSTANCE.espHits()) out.put(h.pos(), h.tag());
			return out;
		});
		x = 28;
		for (Map.Entry<String, Boolean> e : blocks.entrySet()) {
			if (shown.containsKey(new BlockPos(x++, -55, 0)) != e.getValue()) failed.add("ESP wrong for " + e.getKey());
		}
		if (shown.containsKey(lone)) failed.add("ESP for a lone chest");
		if (!shown.containsValue(Tag.ARMOR_STAND)) failed.add("no ESP for armour stand");
		context.takeScreenshot("esp");
		world.getServer().runCommand("kill @e[type=armor_stand]");
		world.getServer().runCommand("setblock -40 -60 0 air");
		world.getServer().runCommand("tp @a 0 -60 0");
		context.waitTicks(25);
	}

	/** Waits until the client has every block the server has in the test area. */
	private static void sync(ClientGameTestContext context, TestSingleplayerContext world) {
		List<BlockPos> area = new ArrayList<>();
		BlockPos.betweenClosed(28, -56, -4, 47, -50, 6).forEach(p -> area.add(p.immutable()));
		List<BlockState> want = world.getServer().computeOnServer(server -> area.stream().map(server.overworld()::getBlockState).toList());
		context.waitFor(mc -> {
			for (int i = 0; i < area.size(); i++) if (mc.level.getBlockState(area.get(i)) != want.get(i)) return false;
			return true;
		});
	}

	private static void rebuildStone(TestSingleplayerContext world) {
		world.getServer().runCommand("fill 20 -60 -15 50 -40 15 stone strict");
	}

	private static Set<Check> scan(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			BaseDetector.INSTANCE.clearBases();
			BaseDetector.INSTANCE.rescanAround(new BlockPos(32, -55, 0), 2);
		});
		context.waitTicks(3);
		context.waitFor(mc -> BaseDetector.INSTANCE.idle());
		return context.computeOnClient(mc -> {
			Set<Check> out = EnumSet.noneOf(Check.class);
			for (BaseDetector.Base b : BaseDetector.INSTANCE.bases) out.addAll(b.reasons);
			return out;
		});
	}

	private void testMenus(ClientGameTestContext context) {
		context.setScreen(ConfigScreen::new);
		context.waitTicks(2);
		context.takeScreenshot("menu");
		context.setScreen(ChecksScreen::new);
		context.waitTicks(2);
		context.takeScreenshot("checks");
		context.setScreen(() -> null);
	}

	/** The whole thing against a real dedicated server, starting by itself on join. */
	private void runLoop(ClientGameTestContext context, Config cfg) {
		cfg.suspectScore = 5;
		cfg.confirmScore = 10;
		cfg.scanSeconds = 2;
		cfg.freecamSeconds = 4;
		cfg.rtpRetrySeconds = 2;
		cfg.rtpClicks = new ArrayList<>(List.of("Overworld", "EU West")); // not in the menu
		Properties props = new Properties();
		props.setProperty("server-port", Objects.requireNonNullElse(System.getenv("BASEHUNTER_PORT"), "25565"));
		props.setProperty("level-type", "minecraft:flat");
		props.setProperty("generate-structures", "false");
		props.setProperty("spawn-protection", "0");
		props.setProperty("view-distance", "6");
		try (TestDedicatedServerContext world = context.worldBuilder().createServer(props)) {
			testLoop(context, world);
		}
	}

	private void testLoop(ClientGameTestContext context, TestDedicatedServerContext world) {
		// Something suspicious at spawn that is not enough for a base.
		world.runCommand("setworldspawn 0 -60 0");
		world.runCommand("fill 10 -60 10 12 -60 10 hopper");
		// The base at the teleport target.
		int x = FakeRtp.TARGET;
		world.runCommand("forceload add " + x + " 0 " + (x + 32) + " 32");
		context.waitTicks(20);
		world.runCommand("fill " + (x + 12) + " -60 12 " + (x + 17) + " -60 12 chest");
		world.runCommand("setblock " + (x + 12) + " -60 14 enchanting_table");
		context.waitTicks(5);

		// Not closed here: the mod is supposed to log out by itself.
		TestServerConnection connection = world.connect();
		connection.getClientLevel().waitForChunksDownload();
		// A decoy the menu clicker must not touch.
		world.runCommand("give @a stone[custom_name=\"NA East\"]");
		// The End key dumps menu names while the menu is open.
		context.runOnClient(mc -> mc.player.connection.sendCommand("rtp"));
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(3);
		context.getInput().pressKey(GLFW.GLFW_KEY_END);
		context.waitTicks(2);
		context.runOnClient(mc -> mc.player.closeContainer());
		context.waitTicks(2);
		context.takeScreenshot("dump");
		search(context);

		// Coming back must not trigger on the same base again.
		context.runOnClient(mc -> Config.INSTANCE.autoStart = false);
		context.setScreen(TitleScreen::new);
		context.waitTicks(5);
		try (TestServerConnection again = world.connect()) {
			context.waitFor(mc -> !BaseDetector.INSTANCE.bases.isEmpty(), 400);
			context.waitTicks(20);
			context.runOnClient(mc -> {
				for (BaseDetector.Base base : BaseDetector.INSTANCE.bases) {
					if (base.status != BaseDetector.Status.KNOWN) throw new AssertionError("rejoin gave " + base.status);
				}
			});
			System.out.println("[loop] rejoin ok");
			testLearning(context, world);
		}
	}

	/** Two answers against a check cost it a point, survive a restart, and can be taken back. */
	private void testLearning(ClientGameTestContext context, TestDedicatedServerContext world) {
		int x = FakeRtp.TARGET;
		expectAdjustment(context, 0, "one answer");
		context.runOnClient(mc -> BaseDetector.INSTANCE.answerHere(mc.level, new BlockPos(x + 14, -60, 12), false));
		expectAdjustment(context, 0, "the same spot twice");
		// Six chests that were never flagged because the search is off by then.
		BlockPos second = new BlockPos(x - 50, -60, 0);
		world.runCommand("fill " + (x - 52) + " -60 0 " + (x - 47) + " -60 0 chest");
		context.waitTicks(20);
		context.runOnClient(mc -> BaseDetector.INSTANCE.rescanAround(second, 1));
		context.waitTicks(3);
		context.waitFor(mc -> BaseDetector.INSTANCE.idle());
		context.runOnClient(mc -> BaseDetector.INSTANCE.answerHere(mc.level, second, false));
		expectAdjustment(context, -1, "two false alarms");
		context.runOnClient(mc -> Learning.load());
		expectAdjustment(context, -1, "reloading the log");
		System.out.println("[loop] improve.md\n" + improvements());
		context.runOnClient(mc -> BaseDetector.INSTANCE.answerHere(mc.level, second, true));
		expectAdjustment(context, 0, "a corrected answer");
		System.out.println("[loop] learning ok");
	}

	private static void expectAdjustment(ClientGameTestContext context, int want, String after) {
		int got = context.computeOnClient(mc -> Learning.adjustment(Check.CHEST_CLUSTER));
		if (got != want) throw new AssertionError("after " + after + ": adjustment " + got + ", expected " + want + "\n" + improvements());
	}

	private static String improvements() {
		try {
			Path p = Learning.folder().resolve("improve.md");
			return Files.exists(p) ? Files.readString(p) : "";
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void search(ClientGameTestContext context) {
		waitState(context, AutoFinder.State.INVESTIGATE);
		context.waitTicks(40);
		if (!context.computeOnClient(mc -> Freecam.active() && mc.getCameraEntity() != mc.player)) throw new AssertionError("no freecam");
		context.takeScreenshot("freecam-suspect");
		// The wrong menu item has to end up on the improvement list, with what the menu really has.
		context.waitFor(mc -> improvements().contains("\"EU West\" is not in the menu \"RTP\", which has [NA East]"), 600);
		context.runOnClient(mc -> Config.INSTANCE.rtpClicks.set(1, "NA East"));
		waitState(context, AutoFinder.State.WAIT_TELEPORT);
		if (context.computeOnClient(mc -> Freecam.active() || mc.getCameraEntity() != mc.player)) throw new AssertionError("freecam still on");
		waitState(context, AutoFinder.State.INVESTIGATE);
		context.waitTicks(50);
		context.takeScreenshot("freecam-base");
		waitState(context, AutoFinder.State.LOGOUT);
		context.takeScreenshot("alert");
		context.waitForScreen(FoundScreen.class);
		context.waitTicks(2);
		if (context.computeOnClient(mc -> mc.level != null)) throw new AssertionError("still in the world");
		context.takeScreenshot("found");
		String report = improvements();
		if (report.contains("EU West")) throw new AssertionError("solved /rtp problem still listed");
		if (!report.contains("Called a base")) throw new AssertionError("find not waiting for an answer:\n" + report);
		context.clickScreenButton("False alarm");
		report = improvements();
		if (!report.contains("**False alarm**") || report.contains("Called a base")) throw new AssertionError("answer not used:\n" + report);
		try (var files = Files.list(Learning.folder().resolve("screenshots"))) {
			if (files.count() < 3) throw new AssertionError("screenshots missing");
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static void waitState(ClientGameTestContext context, AutoFinder.State state) {
		context.waitFor(mc -> AutoFinder.INSTANCE.state() == state, 1200);
		System.out.println("[loop] reached " + state);
	}
}
