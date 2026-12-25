package dev.basehunter;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Automatic camera flight: from the player to a spot, then around it. Only the camera moves (a client-side
 * marker entity); the player stays where they are.
 */
public final class Freecam {
	private static final double APPROACH = 0.25; // share of the flight spent getting there

	private static Entity camera;
	private static Vec3 from, target;
	private static double radius;
	private static int age, length;
	private static boolean oldSmartCull;

	private Freecam() {}

	public static boolean active() {
		return camera != null;
	}

	public static void start(Minecraft mc, AABB box, int ticks) {
		stop(mc);
		from = mc.player.getEyePosition();
		target = box.getCenter();
		radius = Math.max(8, Math.max(box.getXsize(), box.getZsize()) * 0.5 + 6);
		age = 0;
		length = Math.max(ticks, 20);
		camera = new Marker(EntityType.MARKER, mc.level);
		camera.setPos(from);
		face(from);
		camera.setOldPosAndRot();
		oldSmartCull = mc.smartCull;
		mc.smartCull = false; // keep drawing caves while the camera passes through stone
		mc.setCameraEntity(camera);
	}

	public static void tick(Minecraft mc) {
		if (camera == null) return;
		if (mc.player == null || mc.level != camera.level() || mc.getCameraEntity() != camera) {
			stop(mc);
			return;
		}
		camera.setOldPosAndRot();
		double t = Math.min(1, ++age / (double) length);
		double turn = Math.max(0, (t - APPROACH) / (1 - APPROACH));
		double angle = Math.atan2(from.z - target.z, from.x - target.x) + turn * Math.PI * 2;
		Vec3 orbit = target.add(Math.cos(angle) * radius, radius * 0.6, Math.sin(angle) * radius);
		Vec3 pos = t < APPROACH ? from.lerp(orbit, Mth.smoothstep(t / APPROACH)) : orbit;
		camera.setPos(pos);
		face(pos);
	}

	private static void face(Vec3 pos) {
		Vec3 d = target.subtract(pos);
		float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
		// Stay within half a turn of the last yaw so interpolation doesn't spin.
		camera.setYRot(camera.getYRot() + Mth.wrapDegrees(yaw - camera.getYRot()));
		camera.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
	}

	public static void stop(Minecraft mc) {
		if (camera == null) return;
		if (mc.player != null && mc.getCameraEntity() == camera) mc.setCameraEntity(mc.player);
		mc.smartCull = oldSmartCull;
		camera = null;
	}
}
