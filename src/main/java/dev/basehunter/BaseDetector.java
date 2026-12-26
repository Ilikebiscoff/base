package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * Scans chunks as they load, records tagged blocks and runs every {@link Check} on each cluster.
 * Everything runs on the client main thread with a time budget per tick.
 */
public class BaseDetector {
	public static final BaseDetector INSTANCE = new BaseDetector();

	private static final int SCAN_DELAY_TICKS = 20;          // light data arrives a little after the blocks
	private static final long BUDGET_NANOS = 5_000_000L;
	private static final int MAX_HITS_PER_TAG = 400;         // per chunk
	private static final int MAX_ANCHORS = 60;
	private static final int TUNNEL_LENGTH = 14;
	private static final int UNDERGROUND = 6;                // blocks below the surface

	public enum Status { SUSPECT, CONFIRMED, DISMISSED, KNOWN }

	public record Hit(BlockPos pos, Tag tag) {}

	private static final class ChunkData {
		final List<Hit> hits = new ArrayList<>();
		final int[] counts = new int[Tag.ALL.length];
		/** Somewhere to look when a chunk only has growth evidence. */
		BlockPos growth;

		void add(BlockPos pos, Tag tag) {
			int n = ++counts[tag.ordinal()];
			if (tag.clustered() && n <= MAX_HITS_PER_TAG) hits.add(new Hit(pos, tag));
			else if (tag == Tag.AMETHYST_FULL || tag == Tag.KELP_OLD) growth = pos;
		}
	}

	public static final class Base {
		public final ClientLevel level;
		public Status status = Status.SUSPECT;
		public BlockPos center;
		public AABB bounds;
		public int chests;
		public int score;
		public List<Check> reasons = new ArrayList<>();
		public List<BlockPos> containers = new ArrayList<>();
		public Check.Counts counts;
		public final String server = Learning.server();
		public String screenshot;

		Base(ClientLevel level) {
			this.level = level;
		}

		public String reasonText() {
			StringJoiner j = new StringJoiner(", ");
			for (Check c : reasons) j.add(c.label);
			return j.toString();
		}

		private void copyFrom(Base o) {
			center = o.center;
			bounds = o.bounds;
			chests = o.chests;
			score = o.score;
			reasons = o.reasons;
			containers = o.containers;
			counts = o.counts;
		}
	}

	private record Pending(LevelChunk chunk, long key, long dueTick) {}

	private final Map<Long, ChunkData> chunks = new HashMap<>();
	private final Map<Long, LevelChunk> loaded = new HashMap<>();
	private final ArrayDeque<Pending> queue = new ArrayDeque<>();
	public final List<Base> bases = new ArrayList<>();
	private final ArrayDeque<Long> refresh = new ArrayDeque<>();
	private Set<BlockPos> armorStands = new HashSet<>();
	private List<Hit> espHits = List.of();
	private long tick;

	private static long key(int chunkX, int chunkZ) {
		return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
	}

	private static int chunkX(LevelChunk chunk) {
		return chunk.getPos().getMinBlockX() >> 4;
	}

	private static int chunkZ(LevelChunk chunk) {
		return chunk.getPos().getMinBlockZ() >> 4;
	}

	public void reset() {
		chunks.clear();
		loaded.clear();
		queue.clear();
		armorStands.clear();
		espHits = List.of();
		bases.clear();
	}

	public void onChunkLoad(LevelChunk chunk) {
		long k = key(chunkX(chunk), chunkZ(chunk));
		loaded.put(k, chunk);
		queue.add(new Pending(chunk, k, tick + SCAN_DELAY_TICKS));
	}

	public void onChunkUnload(LevelChunk chunk) {
		long k = key(chunkX(chunk), chunkZ(chunk));
		// After a teleport the old chunk can unload after a new one took its slot.
		if (loaded.remove(k, chunk)) chunks.remove(k);
	}

	/** True once every loaded chunk has been scanned. */
	public boolean idle() {
		return queue.isEmpty();
	}

	public int scannedChunks() {
		return loaded.size() - Math.min(loaded.size(), queue.size());
	}

	public int loadedChunks() {
		return loaded.size();
	}

	/** Everything recorded in the loaded chunks, for debugging. */
	public Map<Tag, Integer> totals() {
		Map<Tag, Integer> out = new EnumMap<>(Tag.class);
		if (!armorStands.isEmpty()) out.put(Tag.ARMOR_STAND, armorStands.size());
		for (ChunkData d : chunks.values()) {
			for (Tag t : Tag.ALL) if (d.counts[t.ordinal()] > 0) out.merge(t, d.counts[t.ordinal()], Integer::sum);
		}
		return out;
	}

	/** Queues the chunks around a spot again, e.g. while the freecam looks at it. */
	public void rescanAround(BlockPos pos, int radius) {
		int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				long k = key(cx + dx, cz + dz);
				LevelChunk c = loaded.get(k);
				if (c == null) continue;
				chunks.remove(k); // or a neighbour would be judged with the old data
				queue.addFirst(new Pending(c, k, tick));
			}
		}
	}

	public void tick(Minecraft mc) {
		tick++;
		if (mc.level == null) return;
		if (tick % 20 == 0) findArmorStands(mc.level);
		if (tick % 10 == 0) espHits = collectEsp(mc);
		if (queue.isEmpty() && tick % 2 == 0) refreshOne(mc.level);
		long end = System.nanoTime() + BUDGET_NANOS;
		while (!queue.isEmpty() && queue.peekFirst().dueTick() <= tick && System.nanoTime() < end) {
			Pending p = queue.pollFirst();
			if (loaded.get(p.key()) != p.chunk() || p.chunk().getLevel() != mc.level) continue;
			try {
				scan(mc.level, p.chunk(), p.key());
			} catch (Exception e) {
				BaseHunterClient.LOGGER.warn("Chunk scan failed", e);
			}
		}
	}

	/** Scans loaded chunks again in turn, so blocks that were placed or broken since show up. */
	private void refreshOne(ClientLevel level) {
		if (refresh.isEmpty()) refresh.addAll(loaded.keySet());
		Long k = refresh.poll();
		LevelChunk c = k == null ? null : loaded.get(k);
		if (c != null && c.getLevel() == level) scan(level, c, k);
	}

	private void findArmorStands(ClientLevel level) {
		Set<BlockPos> now = new HashSet<>();
		for (Entity e : level.entitiesForRendering()) {
			// Servers build floating text out of invisible stands.
			if (e instanceof ArmorStand && !e.isInvisible()) now.add(e.blockPosition());
		}
		Set<BlockPos> added = new HashSet<>(now);
		added.removeAll(armorStands);
		armorStands = now;
		for (BlockPos p : added) {
			LevelChunk c = loaded.get(key(p.getX() >> 4, p.getZ() >> 4));
			if (c != null) evaluate(level, c);
		}
	}

	/** What the block ESP draws; refreshed twice a second. */
	public List<Hit> espHits() {
		return espHits;
	}

	private List<Hit> collectEsp(Minecraft mc) {
		Config cfg = Config.INSTANCE;
		Entity camera = mc.getCameraEntity();
		if (camera == null) return List.of();
		BlockPos eye = camera.blockPosition();
		List<Hit> out = new ArrayList<>();
		// Single chests and torches generate too: show chests only in a suspected base, lights only away from structures.
		Set<BlockPos> baseChests = new HashSet<>();
		for (Base b : bases) if (b.level == mc.level && b.status != Status.DISMISSED) baseChests.addAll(b.containers);
		for (LevelChunk c : loaded.values()) {
			ChunkData d = chunks.get(key(chunkX(c), chunkZ(c)));
			if (d == null || d.hits.isEmpty()) continue;
			boolean lights = d.counts[Tag.LIGHT.ordinal()] > 0 && !area(chunkX(c), chunkZ(c)).nearStructure();
			for (Hit h : d.hits) {
				if (!cfg.espShows(h.tag().group)) continue;
				if (h.tag() == Tag.CHEST && !baseChests.contains(h.pos())) continue;
				if (h.tag() == Tag.LIGHT && !lights) continue;
				out.add(h);
			}
		}
		if (cfg.espShows(Tag.Group.ARMOR_STAND)) for (BlockPos p : armorStands) out.add(new Hit(p, Tag.ARMOR_STAND));
		// The nearest ones, so a huge build can't sink the frame rate.
		out.sort(Comparator.comparingDouble(h -> h.pos().distSqr(eye)));
		return out.size() > cfg.maxEspBlocks ? new ArrayList<>(out.subList(0, cfg.maxEspBlocks)) : out;
	}

	private void scan(ClientLevel level, LevelChunk chunk, long k) {
		LevelChunkSection[] sections = chunk.getSections();
		int minY = level.getMinY();
		int baseX = chunk.getPos().getMinBlockX();
		int baseZ = chunk.getPos().getMinBlockZ();
		ChunkData data = new ChunkData();

		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			int baseY = minY + i * 16;
			if (section == null || section.hasOnlyAir()) continue;
			if (section.maybeHas(s -> Tag.of(s) != null)) {
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						for (int x = 0; x < 16; x++) {
							Tag tag = Tag.of(section.getBlockState(x, y, z));
							if (tag == null) continue;
							BlockPos pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
							data.add(pos, tag);
						}
					}
				}
			}
			if (section.maybeHas(BlockBehaviour.BlockStateBase::isAir)) findTunnels(level, chunk, baseY, data);
			findUnnaturalLight(level, baseX, baseY, baseZ, data);
		}
		chunks.put(k, data);
		evaluate(level, chunk);
	}

	private static boolean underground(ClientLevel level, BlockPos pos) {
		return pos.getY() < level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) - UNDERGROUND;
	}

	/** Straight 1x2 corridors running (almost) the whole width of a chunk. Caves are never this regular. */
	private static void findTunnels(ClientLevel level, LevelChunk chunk, int baseY, ChunkData data) {
		int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int y = baseY; y < baseY + 16; y++) {
			for (int side = 1; side < 15; side++) {
				for (int axis = 0; axis < 2; axis++) {
					int run = 0;
					for (int along = 0; along < 16; along++) {
						// Not enough blocks left to reach the length: stop early.
						if (run + 16 - along < TUNNEL_LENGTH) break;
						int x = axis == 0 ? along : side, z = axis == 0 ? side : along;
						int sx = axis == 0 ? 0 : 1, sz = axis == 0 ? 1 : 0;
						boolean ok = air(chunk, m, x, y, z) && air(chunk, m, x, y + 1, z)
							&& !air(chunk, m, x, y - 1, z) && !air(chunk, m, x, y + 2, z)
							&& !air(chunk, m, x + sx, y, z + sz) && !air(chunk, m, x - sx, y, z - sz)
							&& !air(chunk, m, x + sx, y + 1, z + sz) && !air(chunk, m, x - sx, y + 1, z - sz);
						run = ok ? run + 1 : 0;
						if (run == TUNNEL_LENGTH) {
							BlockPos pos = new BlockPos(baseX + (axis == 0 ? 8 : side), y, baseZ + (axis == 0 ? side : 8));
							if (underground(level, pos)) data.add(pos, Tag.TUNNEL);
						}
					}
				}
			}
		}
	}

	private static boolean air(LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int y, int z) {
		return chunk.getBlockState(m.set(x, y, z)).isAir();
	}

	/**
	 * Samples block light underground and follows it uphill to its source. A source that never generates was placed
	 * by a player; no source at all means the server is hiding the block.
	 */
	private void findUnnaturalLight(ClientLevel level, int baseX, int baseY, int baseZ, ChunkData data) {
		Set<BlockPos> seen = new HashSet<>();
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int y = 2; y < 16; y += 4) {
			for (int z = 2; z < 16; z += 4) {
				for (int x = 2; x < 16; x += 4) {
					m.set(baseX + x, baseY + y, baseZ + z);
					int light = level.getBrightness(LightLayer.BLOCK, m);
					if (light < 6 || !underground(level, m)) continue;
					boolean climbing = true;
					while (climbing) {
						climbing = false;
						for (Direction d : Direction.values()) {
							m.move(d);
							int next = level.getBrightness(LightLayer.BLOCK, m);
							if (next > light) {
								light = next;
								climbing = true;
								break;
							}
							m.move(d.getOpposite());
						}
					}
					BlockPos source = m.immutable();
					if (!surroundingsLoaded(source) || !seen.add(source)) continue;
					BlockState state = level.getBlockState(source);
					if (state.getLightEmission() == 0) data.add(source, Tag.HIDDEN_LIGHT);
					else if (!Tag.glowsNaturally(state)) data.add(source, Tag.LIGHT);
				}
			}
		}
	}

	private boolean surroundingsLoaded(BlockPos p) {
		int cx = p.getX() >> 4, cz = p.getZ() >> 4;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (!loaded.containsKey(key(cx + dx, cz + dz))) return false;
			}
		}
		return true;
	}

	/** The hits and counts of 3x3 chunks. */
	private record Area(List<Hit> hits, int[] counts) {
		boolean nearStructure() {
			return counts[Tag.STRUCTURE.ordinal()] > 0 || counts[Tag.STRUCTURE_MINOR.ordinal()] >= 5;
		}
	}

	private Area area(int cx, int cz) {
		List<Hit> hits = new ArrayList<>();
		int[] counts = new int[Tag.ALL.length];
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				ChunkData d = chunks.get(key(cx + dx, cz + dz));
				if (d == null) continue;
				hits.addAll(d.hits);
				for (int i = 0; i < counts.length; i++) counts[i] += d.counts[i];
			}
		}
		for (BlockPos p : armorStands) {
			if (Math.abs((p.getX() >> 4) - cx) <= 1 && Math.abs((p.getZ() >> 4) - cz) <= 1) hits.add(new Hit(p, Tag.ARMOR_STAND));
		}
		return new Area(hits, counts);
	}

	/** Runs the checks on the clusters of a freshly scanned chunk, using the 3x3 chunks around it. */
	private void evaluate(ClientLevel level, LevelChunk chunk) {
		int cx = chunkX(chunk), cz = chunkZ(chunk);
		Area area = area(cx, cz);

		// One anchor per 4x4x4 cell is enough and keeps big builds cheap.
		Map<BlockPos, BlockPos> anchors = new LinkedHashMap<>();
		for (Hit h : area.hits()) {
			if (h.pos().getX() >> 4 != cx || h.pos().getZ() >> 4 != cz) continue;
			if (anchors.size() >= MAX_ANCHORS) break;
			anchors.putIfAbsent(new BlockPos(h.pos().getX() >> 2, h.pos().getY() >> 2, h.pos().getZ() >> 2), h.pos());
		}
		ChunkData centre = chunks.get(key(cx, cz));
		if (anchors.isEmpty() && centre != null && centre.growth != null) anchors.put(BlockPos.ZERO, centre.growth);

		Base best = null;
		for (BlockPos anchor : anchors.values()) {
			Base b = judge(level, anchor, area);
			if (b.score >= Config.INSTANCE.suspectScore && (best == null || b.score > best.score)) best = b;
		}
		if (best != null) register(best);
	}

	private Base judge(ClientLevel level, BlockPos anchor, Area area) {
		int r = Config.INSTANCE.clusterRadius;
		Check.Counts counts = new Check.Counts();
		counts.overworld = level.dimension() == Level.OVERWORLD;
		counts.nearStructure = area.nearStructure();
		for (Tag t : Tag.ALL) if (!t.clustered()) counts.n[t.ordinal()] = area.counts()[t.ordinal()];

		Base b = new Base(level);
		AABB box = new AABB(anchor);
		for (Hit h : area.hits()) {
			if (anchor.distSqr(h.pos()) > (double) r * r) continue;
			counts.n[h.tag().ordinal()]++;
			box = box.minmax(new AABB(h.pos()));
			if (h.tag().group == Tag.Group.CONTAINER) b.containers.add(h.pos());
		}
		for (Check c : Check.values()) {
			if (c.passes(counts)) {
				b.reasons.add(c);
				b.score += c.points();
			}
		}
		b.counts = counts;
		b.chests = counts.containers();
		b.bounds = box.inflate(0.5);
		b.center = BlockPos.containing(b.bounds.getCenter());
		return b;
	}

	private void register(Base candidate) {
		for (Base existing : bases) {
			if (existing.level != candidate.level || existing.center.distSqr(candidate.center) > 48.0 * 48.0) continue;
			if (candidate.score > existing.score) {
				existing.copyFrom(candidate);
				if (existing.status == Status.DISMISSED) existing.status = Status.SUSPECT;
				confirmIfManual(existing);
			}
			return;
		}
		if (Finds.isKnown(candidate)) candidate.status = Status.KNOWN;
		bases.add(candidate);
		confirmIfManual(candidate);
	}

	/** While the auto search runs it does its own freecam pass first; otherwise alert straight away. */
	private void confirmIfManual(Base b) {
		if (b.status != Status.SUSPECT || AutoFinder.INSTANCE.active()) return;
		if (b.score >= Config.INSTANCE.confirmScore) confirm(b);
	}

	public void confirm(Base b) {
		b.status = Status.CONFIRMED;
		Finds.save(b);
		Learning.spot(b, true);
		Alerts.baseFound(b);
	}

	/** The most suspicious spot that has not been looked at yet. */
	public Base nextSuspect(ClientLevel level) {
		Base best = null;
		for (Base b : bases) {
			if (b.level == level && b.status == Status.SUSPECT && (best == null || b.score > best.score)) best = b;
		}
		return best;
	}

	/** Judges a suspect again from the current scan data; the result replaces the old score. */
	public void recheck(Base b) {
		int cx = b.center.getX() >> 4, cz = b.center.getZ() >> 4;
		Area area = area(cx, cz);
		Base best = judge(b.level, b.center, area);
		int tried = 0;
		for (Hit h : area.hits()) {
			if (h.pos().distSqr(b.center) > 24 * 24 || tried++ > 300) continue;
			Base j = judge(b.level, h.pos(), area);
			if (j.score > best.score) best = j;
		}
		b.copyFrom(best);
	}

	/** Stores the player's answer about where they stand: the flagged spot nearby, or else the place itself. */
	public Base answerHere(ClientLevel level, BlockPos pos, boolean real) {
		Base near = null;
		for (Base b : bases) {
			if (b.level != level || b.center.distSqr(pos) > 48 * 48) continue;
			if (near == null || b.center.distSqr(pos) < near.center.distSqr(pos)) near = b;
		}
		boolean flagged = near != null;
		if (!flagged) {
			near = new Base(level);
			near.center = pos;
			recheck(near);
			near.screenshot = Learning.screenshot("missed");
		}
		Learning.answer(near, real, flagged);
		return near;
	}

	public void clearBases() {
		bases.clear();
	}
}
