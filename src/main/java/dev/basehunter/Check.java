package dev.basehunter;

import java.util.function.Predicate;

import static dev.basehunter.Tag.*;

/**
 * The 30 base checks. Points add up to a suspicion score.
 * STRONG checks are things world generation never makes. The others can also generate, so they add no points next to
 * a generated structure (village, mineshaft, trial chamber...) or outside the overworld; the ESP still shows them.
 */
public enum Check {
	CHEST_CLUSTER("Chest cluster", 10, false, c -> c.containers() >= Config.INSTANCE.minChests),
	SHULKER_BOX("Shulker boxes", 8, true, c -> c.n(SHULKER) >= 1),
	BEACON_PLACED("Beacon/conduit", 10, true, c -> c.n(BEACON) >= 1),
	ENCHANT_SETUP("Enchanting table", 6, true, c -> c.n(ENCHANTING) >= 1),
	LODESTONES("Lodestone", 6, true, c -> c.n(LODESTONE) >= 1),
	ANVILS("Anvil", 5, true, c -> c.n(ANVIL) >= 1),
	MINERALS("Mineral blocks", 7, true, c -> c.n(MINERAL) >= 2),
	CONCRETE_BUILD("Concrete", 5, true, c -> c.n(CONCRETE) >= 8),
	QUARTZ_BUILD("Quartz", 5, true, c -> c.n(QUARTZ) >= 8),
	GLASS_BUILD("Stained glass", 5, true, c -> c.n(GLASS) >= 6),
	COPPER_BUILD("Copper build", 5, true, c -> c.n(COPPER) >= 8),
	SIGNS("Signs/banners", 4, true, c -> c.n(SIGN) >= 2),
	DECORATIONS("Decorations", 4, true, c -> c.n(DECORATION) >= 3),
	NETHER_PORTAL("Lit portal", 7, true, c -> c.n(PORTAL) >= 1),
	UNNATURAL_BLOCKS("Unnatural blocks", 6, true, c -> c.unnatural() >= 12),
	ARMOR_STANDS("Armour stands", 5, false, c -> c.n(ARMOR_STAND) >= 1),
	REDSTONE_WIRING("Redstone wiring", 5, false, c -> c.n(WIRING) >= 5),
	PISTONS("Pistons", 5, false, c -> c.n(PISTON) >= 3),
	OBSERVERS("Observers", 6, false, c -> c.n(OBSERVER) >= 2),
	HOPPERS("Hoppers", 5, false, c -> c.n(HOPPER) >= 3),
	DROPPERS("Droppers", 4, false, c -> c.n(DROPPER) >= 3),
	SWITCHES("Switches", 3, false, c -> c.n(SWITCH) >= 4),
	RAILS("Rails", 3, false, c -> c.n(RAIL) >= 8),
	REDSTONE_OUTPUTS("Lamps/notes", 4, false, c -> c.n(OUTPUT) >= 2),
	ABNORMAL_LIGHT("Hidden light", 8, true, c -> c.n(HIDDEN_LIGHT) >= 1),
	UNNATURAL_LIGHT("Unnatural light", 5, false, c -> c.n(LIGHT) >= 2),
	AMETHYST_GROWTH("Amethyst growth", 5, true, c -> grown(c.n(AMETHYST_FULL), c.n(AMETHYST_BUD), 12, 0.6)),
	KELP_GROWTH("Kelp growth", 3, true, c -> grown(c.n(KELP_OLD), c.n(KELP_YOUNG), 30, 0.6)),
	TURNED_DEEPSLATE("Turned deepslate", 6, false, c -> c.n(ROTATED_DEEPSLATE) >= 3),
	MINED_TUNNEL("Mined tunnel", 5, false, c -> c.n(TUNNEL) >= 1);

	public final String label;
	public final int points;
	public final boolean strong;
	private final Predicate<Counts> test;

	Check(String label, int points, boolean strong, Predicate<Counts> test) {
		this.label = label;
		this.points = points;
		this.strong = strong;
		this.test = test;
	}

	/** Points including what {@link Learning} changed. */
	public int points() {
		return points + Learning.adjustment(this);
	}

	public boolean enabled() {
		return !Config.INSTANCE.disabledChecks.contains(name());
	}

	public boolean passes(Counts c) {
		return enabled() && (strong || !c.nearStructure && c.overworld) && test.test(c);
	}

	/**
	 * Kelp and crystals only grow while a chunk is loaded. New terrain has a mix of stages, so an area that is
	 * nearly all fully grown has had a player nearby for a long time.
	 */
	private static boolean grown(int full, int young, int min, double ratio) {
		int total = full + young;
		return total >= min && full >= total * ratio;
	}

	/** Tag counts around one spot. */
	public static final class Counts {
		public final int[] n = new int[Tag.ALL.length];
		public boolean nearStructure;
		public boolean overworld = true;

		public int n(Tag t) {
			return n[t.ordinal()];
		}

		public int containers() {
			return n(CHEST) + n(SHULKER);
		}

		public int unnatural() {
			int sum = 0;
			for (Tag t : Tag.ALL) if (t.group == Group.UNNATURAL) sum += n(t);
			return sum;
		}
	}
}
