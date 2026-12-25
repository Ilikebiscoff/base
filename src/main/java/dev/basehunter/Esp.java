package dev.basehunter;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Screen-space ESP. Everything is projected to the 2D HUD with the camera's own matrix, so it shows through walls
 * and lines up at any FOV, in third person and in the freecam.
 */
public final class Esp {
	private static final int BASE_COLOR = 0xFF3030;
	private static final int PLAYER_COLOR = 0x30D0FF;
	private static final int SUSPECT_COLOR = 0xFFE040;
	private static final double NEAR = 0.05;

	// Camera for the current frame.
	private static Vec3 eye;
	private static final Matrix4f viewProjection = new Matrix4f();
	private static int sw, sh;

	private Esp() {}

	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		Config cfg = Config.INSTANCE;
		if (mc.player == null || mc.level == null || mc.options.hideGui) return;

		Alerts.renderFlash(g);
		if (cfg.hudInfo) renderInfo(g, mc);

		float pt = delta.getGameTimeDeltaPartialTick(true);
		Camera camera = mc.gameRenderer.getMainCamera();
		eye = camera.position();
		camera.getViewRotationProjectionMatrix(viewProjection);
		sw = g.guiWidth();
		sh = g.guiHeight();

		for (BaseDetector.Hit h : BaseDetector.INSTANCE.espHits()) {
			String label = switch (h.tag()) {
				case LIGHT -> "light";
				case HIDDEN_LIGHT -> "hidden light";
				default -> null;
			};
			AABB box = h.tag() == Tag.ARMOR_STAND ? new AABB(h.pos()).expandTowards(0, 1, 0) : new AABB(h.pos());
			drawBox(g, box, h.tag().group.color, label, false);
		}

		if (cfg.baseEsp) {
			for (BaseDetector.Base base : BaseDetector.INSTANCE.bases) {
				if (base.level != mc.level || base.status == BaseDetector.Status.DISMISSED) continue;
				boolean suspect = base.status == BaseDetector.Status.SUSPECT;
				double dist = Math.sqrt(base.center.distToCenterSqr(eye.x, eye.y, eye.z));
				drawBox(g, base.bounds, suspect ? SUSPECT_COLOR : BASE_COLOR,
					String.format("%s  score %d  %.0fm", suspect ? "SUSPECT" : "BASE", base.score, dist), cfg.tracers);
			}
		}

		if (cfg.playerEsp) {
			List<AbstractClientPlayer> players = new ArrayList<>(mc.level.players());
			int tracerBudget = 16;
			for (Player p : players) {
				if (p == mc.player) continue;
				double ix = Mth.lerp((double) pt, p.xo, p.getX()) - p.getX();
				double iy = Mth.lerp((double) pt, p.yo, p.getY()) - p.getY();
				double iz = Mth.lerp((double) pt, p.zo, p.getZ()) - p.getZ();
				AABB box = p.getBoundingBox().move(ix, iy, iz);
				double dist = eye.distanceTo(box.getCenter());
				boolean tracer = cfg.tracers && tracerBudget-- > 0;
				drawBox(g, box, PLAYER_COLOR, String.format("%s  %.0fm", p.getName().getString(), dist), tracer);
			}
		}
	}

	private static void renderInfo(GuiGraphicsExtractor g, Minecraft mc) {
		AutoFinder af = AutoFinder.INSTANCE;
		int y = 4;
		g.text(mc.font, "BaseHunter" + (af.active() ? "  [" + af.state() + "]  tps:" + af.teleports : ""), 4, y, 0xFFFFFFFF, true);
		y += 10;
		BaseDetector det = BaseDetector.INSTANCE;
		g.text(mc.font, "Chunks " + det.scannedChunks() + "/" + det.loadedChunks(), 4, y, 0xFFB0B0B0, true);
		y += 10;
		int shown = 0;
		for (BaseDetector.Base b : BaseDetector.INSTANCE.bases) {
			if (b.status == BaseDetector.Status.DISMISSED) continue;
			if (shown++ >= 5) break;
			g.text(mc.font, String.format("%s %d, %d, %d  (%d)", b.status, b.center.getX(), b.center.getY(), b.center.getZ(), b.score),
				4, y, 0xFFFF6060, true);
			y += 10;
		}
	}

	/** Clip-space x and y, plus w (the distance in front of the camera). */
	private static double[] toClip(Vec3 world) {
		Vec3 d = world.subtract(eye);
		Vector4f v = viewProjection.transform(new Vector4f((float) d.x, (float) d.y, (float) d.z, 1));
		return new double[]{v.x, v.y, v.w};
	}

	private static double[] toScreen(double[] c) {
		return new double[]{(c[0] / c[2] * 0.5 + 0.5) * sw, (0.5 - c[1] / c[2] * 0.5) * sh};
	}

	private static final int[][] EDGES = {
		{0, 1}, {1, 3}, {3, 2}, {2, 0}, {4, 5}, {5, 7}, {7, 6}, {6, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}
	};

	/** Draws a 2D bounding rectangle of the projected box, plus an optional label and tracer. */
	private static void drawBox(GuiGraphicsExtractor g, AABB box, int rgb, String label, boolean tracer) {
		double[][] corners = new double[8][];
		for (int i = 0; i < 8; i++) {
			Vec3 w = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ);
			corners[i] = toClip(w);
		}

		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		boolean any = false;
		for (int[] e : EDGES) {
			double[] a = corners[e[0]], b = corners[e[1]];
			if (a[2] < NEAR && b[2] < NEAR) continue;
			// Clip the edge against the near plane so boxes that straddle the camera still draw.
			if (a[2] < NEAR) a = lerpToNear(a, b);
			else if (b[2] < NEAR) b = lerpToNear(b, a);
			for (double[] c : new double[][]{a, b}) {
				double[] s = toScreen(c);
				minX = Math.min(minX, s[0]); maxX = Math.max(maxX, s[0]);
				minY = Math.min(minY, s[1]); maxY = Math.max(maxY, s[1]);
				any = true;
			}
		}
		if (!any) return;

		int x1 = clamp(minX), y1 = clamp(minY), x2 = clamp(maxX), y2 = clamp(maxY);
		int color = ARGB.color(255, (rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);
		int fillColor = ARGB.color(36, (rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);

		g.fill(x1, y1, x2, y2, fillColor);
		g.fill(x1, y1, x2, y1 + 1, color);
		g.fill(x1, y2 - 1, x2, y2, color);
		g.fill(x1, y1, x1 + 1, y2, color);
		g.fill(x2 - 1, y1, x2, y2, color);

		if (label != null) {
			Minecraft mc = Minecraft.getInstance();
			int tx = (x1 + x2) / 2 - mc.font.width(label) / 2;
			g.text(mc.font, label, tx, Math.min(y2 + 3, sh - 10), color, true);
		}
		if (tracer) line(g, sw / 2, sh, (x1 + x2) / 2, (y1 + y2) / 2, color);
	}

	private static double[] lerpToNear(double[] behind, double[] front) {
		double t = (NEAR - behind[2]) / (front[2] - behind[2]);
		return new double[]{
			behind[0] + (front[0] - behind[0]) * t,
			behind[1] + (front[1] - behind[1]) * t,
			NEAR
		};
	}

	private static int clamp(double v) {
		return (int) Math.max(-4000, Math.min(4000, v));
	}

	/** Cheap line: a trail of 2x2 squares. Only used for a handful of tracers. */
	private static void line(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
		int steps = Math.min(Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)) / 2, 700);
		if (steps <= 0) return;
		for (int i = 0; i <= steps; i++) {
			int x = x1 + (x2 - x1) * i / steps;
			int y = y1 + (y2 - y1) * i / steps;
			g.fill(x, y, x + 2, y + 2, color);
		}
	}
}
