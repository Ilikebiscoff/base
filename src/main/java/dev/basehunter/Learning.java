package dev.basehunter;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

/**
 * Learns from real play. Everything the search does goes to config/basehunter-learning/log.jsonl; from that come
 * the learned check points and improve.md, the list of what to work on. Nothing leaves the computer.
 */
public final class Learning {
	public enum Kind { CONFIRMED, DISMISSED, REAL, FALSE_ALARM, TELEPORT, RTP_PROBLEM }

	/** Answers needed, net of opposite ones, to move a check by one point. */
	private static final int ANSWERS_PER_POINT = 2;
	private static final int MAX_BONUS = 2;
	private static final int MAX_SCREENSHOTS = 100;
	private static final Gson GSON = new Gson();
	private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("basehunter-learning");
	private static final Path LOG = DIR.resolve("log.jsonl");
	private static final Path REPORT = DIR.resolve("improve.md");

	/** One line of the log. */
	public static final class Entry {
		String time, version, server, pos, detail, screenshot;
		Kind kind;
		int score;
		/** False if the mod had not flagged the spot itself. */
		boolean flagged = true;
		List<String> checks = List.of();
		Map<String, Integer> blocks = Map.of();
	}

	private static final List<Entry> entries = new ArrayList<>();
	private static final Map<String, Integer> learned = new HashMap<>();

	private Learning() {}

	public static Path folder() {
		return DIR;
	}

	public static void load() {
		entries.clear();
		if (Files.exists(LOG)) {
			try {
				for (String line : Files.readAllLines(LOG)) {
					try {
						Entry e = GSON.fromJson(line, Entry.class);
						if (e != null && e.kind != null) entries.add(e);
					} catch (RuntimeException broken) {
						BaseHunterClient.LOGGER.warn("Skipping a broken line in the learning log");
					}
				}
			} catch (Exception e) {
				BaseHunterClient.LOGGER.warn("Could not read the learning log", e);
			}
		}
		learn();
	}

	/** What the answers so far add to or take from a check. */
	public static int adjustment(Check c) {
		return learned.getOrDefault(c.name(), 0);
	}

	public static void spot(BaseDetector.Base b, boolean confirmed) {
		add(entry(confirmed ? Kind.CONFIRMED : Kind.DISMISSED, b));
	}

	/** The player's answer about a spot. Answering again for the same spot replaces the old answer. */
	public static void answer(BaseDetector.Base b, boolean real, boolean flagged) {
		Entry e = entry(real ? Kind.REAL : Kind.FALSE_ALARM, b);
		e.flagged = flagged;
		add(e);
	}

	public static void teleported() {
		add(entry(Kind.TELEPORT, null));
	}

	public static void rtpProblem(String detail) {
		Entry e = entry(Kind.RTP_PROBLEM, null);
		e.detail = detail;
		// A blocked /rtp repeats every few seconds; once is enough.
		if (!entries.isEmpty()) {
			Entry last = entries.getLast();
			if (last.kind == Kind.RTP_PROBLEM && detail.equals(last.detail)) return;
		}
		e.screenshot = screenshot("rtp");
		add(e);
	}

	private static Entry entry(Kind kind, BaseDetector.Base b) {
		Entry e = new Entry();
		e.kind = kind;
		e.time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
		e.version = Updater.version();
		if (b == null) {
			e.server = server();
			return e;
		}
		e.server = b.server;
		e.pos = b.center.getX() + " " + b.center.getY() + " " + b.center.getZ();
		e.score = b.score;
		e.screenshot = b.screenshot;
		e.checks = b.reasons.stream().map(Check::name).toList();
		e.blocks = new TreeMap<>();
		for (Tag t : Tag.ALL) if (b.counts != null && b.counts.n(t) > 0) e.blocks.put(t.name(), b.counts.n(t));
		return e;
	}

	public static String server() {
		ServerData s = Minecraft.getInstance().getCurrentServer();
		return s == null ? "singleplayer" : s.ip;
	}

	private static void add(Entry e) {
		entries.add(e);
		learn();
		try {
			Files.createDirectories(DIR);
			Files.writeString(LOG, GSON.toJson(e) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			Files.writeString(REPORT, report());
		} catch (Exception ex) {
			BaseHunterClient.LOGGER.warn("Could not write the learning log", ex);
		}
	}

	/** Saves what is on screen, so the spot can be judged later. Returns the file name. */
	public static String screenshot(String what) {
		Minecraft mc = Minecraft.getInstance();
		String name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + what + ".png";
		try {
			Files.createDirectories(DIR);
			dropOldScreenshots();
			Screenshot.grab(DIR.toFile(), name, mc.getMainRenderTarget(), 1, msg -> {});
			return "screenshots/" + name;
		} catch (Exception e) {
			BaseHunterClient.LOGGER.warn("Could not save a screenshot", e);
			return null;
		}
	}

	private static void dropOldScreenshots() throws java.io.IOException {
		Path dir = DIR.resolve(Screenshot.SCREENSHOT_DIR);
		if (!Files.isDirectory(dir)) return;
		try (Stream<Path> files = Files.list(dir)) {
			List<File> old = files.map(Path::toFile).filter(f -> f.getName().endsWith(".png")).sorted().toList();
			for (int i = 0; i <= old.size() - MAX_SCREENSHOTS; i++) Files.deleteIfExists(old.get(i).toPath());
		}
	}

	/** The latest answer for every spot. */
	private static Collection<Entry> answers() {
		Map<String, Entry> out = new LinkedHashMap<>();
		for (Entry e : entries) if (e.kind == Kind.REAL || e.kind == Kind.FALSE_ALARM) out.put(e.server + e.pos, e);
		return out.values();
	}

	private static void learn() {
		Map<String, Integer> balance = new HashMap<>();
		for (Entry e : answers()) for (String c : e.checks) balance.merge(c, e.kind == Kind.REAL ? 1 : -1, Integer::sum);
		learned.clear();
		for (Check c : Check.values()) {
			int change = balance.getOrDefault(c.name(), 0) / ANSWERS_PER_POINT;
			change = Math.max(1 - c.points, Math.min(MAX_BONUS, change));
			if (change != 0) learned.put(c.name(), change);
		}
	}

	private static String report() {
		Map<Kind, Integer> count = new EnumMap<>(Kind.class);
		for (Entry e : entries) count.merge(e.kind, 1, Integer::sum);
		Map<String, Entry> answered = new HashMap<>();
		for (Entry e : answers()) answered.put(e.server + e.pos, e);
		int confirmAt = Config.INSTANCE.confirmScore;

		StringBuilder todo = new StringBuilder();
		// /rtp problems count until a teleport works again.
		Map<String, Entry> rtp = new LinkedHashMap<>();
		for (Entry e : entries) {
			if (e.kind == Kind.TELEPORT) rtp.clear();
			if (e.kind == Kind.RTP_PROBLEM) rtp.put(e.detail, e);
		}
		for (Entry e : rtp.values()) todo.append("- **/rtp is stuck**: ").append(e.detail).append(picture(e)).append('\n');

		for (Entry e : answered.values()) {
			if (e.kind == Kind.REAL && (!e.flagged || e.score < confirmAt)) {
				todo.append("- **Missed base** at ").append(where(e)).append(", scored ").append(e.score).append(" of ")
					.append(confirmAt).append(". Blocks: ").append(e.blocks).append(picture(e)).append('\n');
			}
		}
		for (Entry e : answered.values()) {
			if (e.kind == Kind.FALSE_ALARM) {
				todo.append("- **False alarm** at ").append(where(e)).append(", scored ").append(e.score).append(": ")
					.append(names(e)).append(". Blocks: ").append(e.blocks).append(picture(e)).append('\n');
			}
		}

		StringBuilder review = new StringBuilder();
		for (Entry e : entries) {
			boolean close = e.kind == Kind.DISMISSED && e.score >= confirmAt - 3;
			if (e.kind != Kind.CONFIRMED && !close || answered.containsKey(e.server + e.pos)) continue;
			review.append("- ").append(e.kind == Kind.CONFIRMED ? "Called a base" : "Just under").append(": ").append(where(e))
				.append(", scored ").append(e.score).append(": ").append(names(e)).append(picture(e)).append('\n');
		}

		StringBuilder checks = new StringBuilder("| Check | Points | Spots | Real | False |\n|---|---|---|---|---|\n");
		for (Check c : Check.values()) {
			int spots = 0, real = 0, wrong = 0;
			for (Entry e : entries) {
				if ((e.kind == Kind.CONFIRMED || e.kind == Kind.DISMISSED) && e.checks.contains(c.name())) spots++;
			}
			for (Entry e : answered.values()) {
				if (!e.checks.contains(c.name())) continue;
				if (e.kind == Kind.REAL) real++; else wrong++;
			}
			if (spots + real + wrong == 0) continue;
			int change = adjustment(c);
			checks.append("| ").append(c.label).append(" | ").append(c.points())
				.append(change == 0 ? "" : " (learned " + (change > 0 ? "+" : "") + change + ")").append(" | ").append(spots)
				.append(" | ").append(real).append(" | ").append(wrong).append(" |\n");
		}

		return "# What to improve\n\nMade by BaseHunter from real play. Raw data: `log.jsonl`.\n\n"
			+ count.getOrDefault(Kind.TELEPORT, 0) + " teleports, " + count.getOrDefault(Kind.CONFIRMED, 0) + " spots called a base, "
			+ count.getOrDefault(Kind.DISMISSED, 0) + " dismissed, " + answered.size() + " answered.\n\n"
			+ "## Fix\n" + (todo.isEmpty() ? "Nothing known.\n" : todo)
			+ "\n## Needs an answer: real base or not?\n" + (review.isEmpty() ? "Nothing waiting.\n" : review)
			+ "\n## Checks\n" + checks;
	}

	private static String where(Entry e) {
		return e.pos + " (" + e.server + ", version " + e.version + ")";
	}

	private static String names(Entry e) {
		StringJoiner j = new StringJoiner(", ");
		for (Check c : Check.values()) if (e.checks.contains(c.name())) j.add(c.label);
		return j.length() == 0 ? "no checks" : j.toString();
	}

	private static String picture(Entry e) {
		return e.screenshot == null ? "" : " [screenshot](" + e.screenshot + ")";
	}
}
