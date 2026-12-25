package dev.basehunter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Plain Gson POJO stored in config/basehunter.json. Edit the strings there if your server's /rtp menu differs. */
public class Config {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("basehunter.json");

	public static Config INSTANCE = new Config();

	// ESP
	public boolean baseEsp = true;
	public boolean baseBlockBoxes = true;
	public boolean unnaturalEsp = true; // every block that never generates
	public boolean redstoneEsp = true;  // every redstone component except ores, and armour stands
	public boolean lightEsp = true;     // placed or hidden light sources underground
	public int maxEspBlocks = 400;      // nearest first
	public boolean playerEsp = true;
	public boolean tracers = true;
	public boolean hudInfo = true;

	// Detection
	public int minChests = 5;          // containers within clusterRadius for the chest cluster check
	public int clusterRadius = 10;     // blocks
	public int suspectScore = 5;       // total check points that make a spot worth a freecam look
	public int confirmScore = 10;      // total check points that count as a base
	public Set<String> disabledChecks = new TreeSet<>(); // names from Check.java, toggled in the checks menu

	// Alerts
	public boolean alertSound = true;
	public boolean alertFlash = true;
	public boolean stopOnFind = true;
	public boolean logoutOnFind = true; // only while the auto search is running

	// Updates
	public boolean autoUpdate = true;   // check GitHub on launch and download new builds (applied on next restart)

	// Auto search (/rtp loop)
	public boolean autoStart = true;   // start searching by itself after joining a server
	public boolean freecam = true;     // fly the camera around suspicious spots
	public int freecamSeconds = 8;
	public int scanSeconds = 12;       // how long to scan after each teleport
	public String rtpCommand = "rtp";  // command without the slash
	// Menu items to click, in order, after the command. Matches any slot whose item name contains the text
	// (case-insensitive). Leave empty if the server teleports without a menu. Use the "dump menu" key to see names.
	public List<String> rtpClicks = new ArrayList<>(List.of("Overworld", "NA East"));
	public int rtpRetrySeconds = 8;    // how long to wait for a menu / cooldown before sending the command again

	public boolean espShows(Tag.Group group) {
		return switch (group) {
			case UNNATURAL -> unnaturalEsp;
			case REDSTONE, ARMOR_STAND -> redstoneEsp;
			case LIGHT -> lightEsp;
			case CONTAINER -> baseBlockBoxes;
			default -> false;
		};
	}

	public static void load() {
		try {
			if (Files.exists(FILE)) {
				Config c = GSON.fromJson(Files.readString(FILE), Config.class);
				if (c != null) INSTANCE = c;
			}
		} catch (Exception e) {
			BaseHunterClient.LOGGER.warn("Could not read config, using defaults", e);
		}
		save();
	}

	public static void save() {
		try {
			Files.writeString(FILE, GSON.toJson(INSTANCE));
		} catch (Exception e) {
			BaseHunterClient.LOGGER.warn("Could not save config", e);
		}
	}
}
