package dev.basehunter;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Confirmed bases, one tab-separated line each in config/basehunter-finds.txt. Also stops repeat alerts on rejoin. */
public final class Finds {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("basehunter-finds.txt");
	private static final int SAME_BASE = 64;

	private record Known(String place, BlockPos pos) {}

	private static final List<Known> known = new ArrayList<>();

	private Finds() {}

	private static String place(BaseDetector.Base b) {
		ServerData server = Minecraft.getInstance().getCurrentServer();
		return (server == null ? "singleplayer" : server.ip) + "\t" + b.level.dimension().identifier();
	}

	public static void load() {
		known.clear();
		try {
			if (!Files.exists(FILE)) return;
			for (String line : Files.readAllLines(FILE)) {
				String[] f = line.split("\t");
				if (f.length < 4) continue;
				String[] p = f[3].split(" ");
				known.add(new Known(f[1] + "\t" + f[2],
					new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]))));
			}
		} catch (Exception e) {
			BaseHunterClient.LOGGER.warn("Could not read saved finds", e);
		}
	}

	public static boolean isKnown(BaseDetector.Base b) {
		String place = place(b);
		for (Known k : known) {
			if (k.place().equals(place) && k.pos().distSqr(b.center) <= SAME_BASE * SAME_BASE) return true;
		}
		return false;
	}

	public static void save(BaseDetector.Base b) {
		String place = place(b);
		known.add(new Known(place, b.center));
		String line = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "\t" + place
			+ "\t" + b.center.getX() + " " + b.center.getY() + " " + b.center.getZ()
			+ "\tscore " + b.score + "\t" + b.reasonText() + "\n";
		try {
			Files.writeString(FILE, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (Exception e) {
			BaseHunterClient.LOGGER.warn("Could not save find: {}", line, e);
		}
	}
}
