package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.BlastSurfacePacket;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Anchor heights and collision samples are absolute surface Y, including slabs and fluids. */
final class ImpactGround {
    private final Level level;
    private final Vec3 center;
    private final Long2ObjectOpenHashMap<BlastSurfacePacket> patches = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Sample> cache = new Long2ObjectOpenHashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private record Sample(long tick, int revision, double y) {}

    private static final int SKY = 2047;
    final double clearance;
    double lowest;

    ImpactGround(Level level, Vec3 center, float ignitionClearance, double maxReach) {
        this.level = level;
        this.center = center;
        this.clearance = Float.isNaN(ignitionClearance)
                ? StrikeGroundContact.clearance(level, center, maxReach) : ignitionClearance;
        lowest = center.y;
    }

    void accept(BlastSurfacePacket packet) {
        long key = packet.chunk().toLong();
        var old = patches.get(key);
        if (old == null || packet.revision() > old.revision()) patches.put(key, packet);
    }

    void forget(ChunkPos chunk) {
        patches.remove(chunk.toLong());
        cache.clear();
    }

    // The ceiling selects a contact layer beneath a bridge or overhang. SKY selects its top.
    double surface(double wx, double wz, int ceiling) {
        int x = Mth.floor(wx), z = Mth.floor(wz);
        var patch = patches.get(ChunkPos.asLong(x >> 4, z >> 4));
        int revision = patch == null ? 0 : patch.revision();
        long key = BlockPos.asLong(x, ceiling, z), tick = level.getGameTime();
        var old = cache.get(key);
        if (old != null && old.tick == tick && old.revision == revision) return old.y;

        double visible = StrikeGroundContact.surface(level, x, z, ceiling, pos);
        if (cache.size() >= 16384) cache.clear();
        cache.put(key, new Sample(tick, revision, visible));
        if (Double.isFinite(visible)) lowest = Math.min(lowest, visible);
        return visible;
    }

    // Under an overhang use the impact's exposed layer. On a solid hillside follow its outer face.
    private double floor(double wx, double wz) {
        double top = surface(wx, wz, SKY);
        if (!(top > center.y + 3)) return top;
        int y = Mth.floor(center.y);
        var state = level.getBlockState(pos.set(Mth.floor(wx), y, Mth.floor(wz)));
        if (!state.getCollisionShape(level, pos).isEmpty() || !state.getFluidState().isEmpty()) return top;
        return surface(wx, wz, y);
    }

    /** Nearest confirmed contact in the selected chunk, or the current collision surface for previews/packet lag. */
    Vec3 root(double wx, double wz) {
        int x = Mth.floor(wx), z = Mth.floor(wz);
        double y = floor(wx, wz);
        if (!Double.isFinite(y)) return null;
        var patch = patches.get(ChunkPos.asLong(x >> 4, z >> 4));
        Vec3 result = new Vec3(wx, y, wz);
        double nearest = 25;
        if (patch != null)
            for (var point : patch.anchors()) {
                if (point.face() != Direction.UP) continue;
                int ax = patch.chunk().getMinBlockX() + (point.localXZ() & 15);
                int az = patch.chunk().getMinBlockZ() + (point.localXZ() >> 4);
                double dx = ax + .5 - wx, dz = az + .5 - wz;
                double distance = dx * dx + dz * dz;
                if (distance >= nearest) continue;
                double local = floor(ax + .5, az + .5);
                if (!Double.isFinite(local)
                        || cliff(y, local, Math.sqrt(distance))
                        || Math.abs(local - point.y()) > .125
                        || !level.getFluidState(pos.set(ax, Mth.ceil(local) - 1, az))
                                        .isEmpty()
                                != point.liquid()) continue;
                nearest = distance;
                result = new Vec3(ax + .5, local, az + .5);
            }
        return result;
    }

    static Vec3 stem(Vec3 root, Vec3 neck, double fraction) {
        return root.lerp(neck, fraction);
    }

    boolean belowWaterSurface(Vec3 root, double neckY) {
        if (neckY >= root.y) return false;
        var state = level.getBlockState(pos.set(Mth.floor(root.x), Mth.ceil(root.y) - 1, Mth.floor(root.z)));
        return state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)
                && state.getFluidState().getHeight(level, pos) >= root.y - pos.getY() - 1.e-5;
    }

    static AABB encloseRoot(AABB bounds, double worldY, double radius) {
        return worldY - radius < bounds.minY ? bounds.setMinY(worldY - radius) : bounds;
    }

    /** Horizontal radius where this ray's live terrain meets the spherical Mach front. */
    double machRadius(double angle, double sphere) {
        // On level terrain the ignition plane gives the exact intersection, even at touchdown.
        double projected = Math.sqrt(Math.max(0, (sphere - clearance) * (sphere + clearance)));
        double y = offset(angle, projected);
        if (Double.isFinite(y) && Math.abs(Math.hypot(projected, y) - sphere) < .001) return projected;

        // A slope or a deepened crater moves the intersection. Search from the outside so a
        // discontinuity along the ray cannot hide a valid contact on a nearer ledge.
        for (double r = sphere; ; r = Math.max(0, r - 3)) {
            if (Math.hypot(r, offset(angle, r)) <= sphere) {
                double outside = Math.min(r + 3, sphere);
                for (int i = 0; i < 8; i++) {
                    double mid = (r + outside) * .5;
                    if (Math.hypot(mid, offset(angle, mid)) <= sphere) r = mid;
                    else outside = mid;
                }
                return r;
            }
            if (r == 0) return Double.NaN;
        }
    }

    private static final double FIRST_FALL = 1.25, ACCELERATION = .75, TERMINAL_FALL = 5.75;
    static final double AIRBORNE_ADVANCE = .35;

    static double nextFallSpeed(double speed) {
        return Math.min(TERMINAL_FALL, Math.max(FIRST_FALL, speed + ACCELERATION));
    }

    // Discrete sum of the same capped per-tick speeds used by live sprites.
    private static double fallen(int ticks) {
        int accelerating = Math.min(ticks, (int) ((TERMINAL_FALL - FIRST_FALL) / ACCELERATION) + 1);
        return accelerating * (FIRST_FALL + .5 * (accelerating - 1) * ACCELERATION)
                + (ticks - accelerating) * TERMINAL_FALL;
    }

    /** Vertical displacement of the supporting surface, independent of the puff's own curl and lift. */
    static final class Support {
        private double height, speed;
        private final double weight;

        Support(double height, double weight) {
            this.weight = weight;
            this.height = height;
        }

        double follow(double surface) {
            double gap = height - surface;
            if (gap <= 0) {
                speed = 0;
                // Rise gradually with shallow steps and refilling fluids.
                double rise = Math.min(-gap, 1);
                height += rise;
                return weight * rise;
            }
            speed = nextFallSpeed(speed);
            double descent = Math.min(gap, speed);
            height -= descent;
            if (descent == gap) speed = 0;
            return -weight * descent;
        }
    }

    static final class SkirtRoll {
        private double previousSurface, fallSpeed;

        SkirtRoll(double surface, double fallSpeed) {
            previousSurface = surface;
            this.fallSpeed = fallSpeed;
        }

        boolean falling() {
            return fallSpeed > 0;
        }

        double follow(double foot, double surface, double run) {
            boolean drop = surface < previousSurface && cliff(previousSurface, surface, run);
            previousSurface = surface;
            double gap = foot - surface;
            if (drop || falling()) {
                fallSpeed = nextFallSpeed(fallSpeed);
                if (gap > fallSpeed) return -fallSpeed;
            }
            fallSpeed = 0;
            return -gap; // Roll up steps and resume rolling immediately on landing.
        }
    }

    record DustContact(int tick, double distance, double y, double fallSpeed) {}

    /** Follow the front backwards through its recent footprints; a lower shelf starts rolling after impact. */
    DustContact dust(double angle, int age, double fraction, java.util.function.IntToDoubleFunction front) {
        // Local block updates and blast anchors can arrive in either order.
        double distance = fraction * front.applyAsDouble(age);
        double current = offset(angle, distance);
        if (!Double.isFinite(current)) return null;
        double previous = current, previousR = distance;
        for (int ticks = 1; ticks <= Math.min(age, 48); ticks++) {
            double r = fraction * front.applyAsDouble(age - ticks);
            if (r == previousR) continue;
            double height = offset(angle, r);
            if (!Double.isFinite(height)) break; // Current footprint is loaded; its distant history may not be.
            if (height > previous && cliff(height, previous, previousR - r)) {
                double airborneR = previousR + AIRBORNE_ADVANCE * (distance - previousR);
                double below = offset(angle, airborneR);
                if (!Double.isFinite(below)) break;
                double y = height - fallen(ticks);
                if (y > below) {
                    double speed = Math.min(TERMINAL_FALL, FIRST_FALL + ACCELERATION * (ticks - 1));
                    return new DustContact(age, airborneR, y, -speed);
                }
                break;
            }
            if (height < previous && cliff(height, previous, previousR - r)) break;
            previous = height;
            previousR = r;
        }
        return new DustContact(age, distance, current, 0);
    }

    static boolean cliff(double a, double b, double run) {
        return Math.abs(a - b) > Math.max(2.25, 1.3 * run);
    }

    /** Piecewise tangent plane; discard the normal component across a height discontinuity. */
    double tangent(double wx, double wz) {
        int x = Mth.floor(wx), z = Mth.floor(wz);
        double h = floor(wx, wz);
        double dx = wx - x - .5, dz = wz - z - .5;
        double east = floor(x + .5 + Math.signum(dx), z + .5);
        double south = floor(x + .5, z + .5 + Math.signum(dz));
        double base = h;
        if (Double.isFinite(east) && !cliff(h, east, 1)) h += Math.abs(dx) * (east - h);
        if (Double.isFinite(south) && !cliff(base, south, 1)) h += Math.abs(dz) * (south - base);
        return h;
    }

    double surfaceHeight(Level ignored, Vec3 origin, double dx, double dz) {
        return surface(origin.x + dx, origin.z + dz, SKY) - origin.y;
    }

    double offset(double angle, double distance) {
        return tangent(center.x + Math.cos(angle) * distance, center.z + Math.sin(angle) * distance) - center.y;
    }
}
