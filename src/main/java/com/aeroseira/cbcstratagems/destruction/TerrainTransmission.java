package com.aeroseira.cbcstratagems.destruction;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.IdentityHashMap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Explosion;
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Conservative section corridors. Ambiguous sections use exact traversed lengths and collision shapes. */
final class TerrainTransmission {
    private static final byte CLEAR = 1, MIXED = 2, FLUID = 3, MISSING = 4, AIR = 5, UNIFORM = 6;
    private static final double ROCK_COST = .12, FLUID_COST = .06;
    private final Long2ByteOpenHashMap sections = new Long2ByteOpenHashMap();
    private final Long2DoubleOpenHashMap bounds = new Long2DoubleOpenHashMap(), corridors = new Long2DoubleOpenHashMap();
    private final IdentityHashMap<BlockState, Double> costs = new IdentityHashMap<>();
    private final IgnitionTerrain view;
    private final Vec3 source;
    private int topologyRevision;
    private final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();

    TerrainTransmission(IgnitionTerrain view, Vec3 source) {
        this.view = view;
        this.source = source;
    }

    // A custom contextual override may depend on position, block entities or this explosion.
    private static final ClassValue<Boolean> STATIC_RESISTANCE = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getExplosionResistance", BlockState.class, BlockGetter.class,
                        BlockPos.class, Explosion.class).getDeclaringClass() == IBlockExtension.class
                        && type.getMethod("getExplosionResistance").getDeclaringClass() == Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };

    static boolean fixedResistance(BlockState state) {
        return state.getClass() == BlockState.class && STATIC_RESISTANCE.get(state.getBlock().getClass());
    }

    private double cost(BlockState state) {
        return costs.computeIfAbsent(state, s -> {
            if (s.isAir()) return 0.;
            if (fluidOnly(s)) return FLUID_COST;
            if (!fixedResistance(s)
                    || s.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0)
                return Double.POSITIVE_INFINITY;
            double resistance = s.getBlock().getExplosionResistance();
            return resistance >= view.blocks.shieldThreshold ? Double.POSITIVE_INFINITY : absorption(s, resistance);
        });
    }

    private static double absorption(BlockState state, double resistance) {
        double extra = Math.max(0, resistance - 6);
        return ROCK_COST + (state.getFluidState().isEmpty() ? 0 : FLUID_COST)
                + ROCK_COST * extra / (1 + extra / 180);
    }

    static boolean fluidOnly(BlockState state) {
        return state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock || state.is(Blocks.BUBBLE_COLUMN);
    }

    private byte section(int x, int y, int z) {
        if (y < view.blocks.level.getMinSection() || y >= view.blocks.level.getMaxSection()) return AIR;
        long key = SectionPos.asLong(x, y, z);
        byte cached = sections.get(key);
        if (cached != 0) return cached;
        var chunk = view.chunk(x << 4, z << 4);
        byte result = MISSING;
        if (chunk != null) {
            var palette = view.palette(chunk, y);
            if (palette == null || !palette.maybeHas(s -> !s.isAir())) result = AIR;
            else if (!palette.maybeHas(s -> !fluidOnly(s))) result = FLUID;
            else {
                double[] range = {Double.POSITIVE_INFINITY, 0};
                palette.getAll(s -> {
                    double fixed = cost(s);
                    range[0] = Math.min(range[0], fixed);
                    range[1] = Math.max(range[1], fixed);
                });
                bounds.put(key, range[1]);
                if (!Double.isFinite(range[1])) result = MIXED;
                else result = range[0] == range[1] ? UNIFORM : CLEAR;
            }
        }
        sections.put(key, result);
        return result;
    }

    private void checkRevision() {
        if (topologyRevision != view.topologyRevision) {
            sections.clear();
            bounds.clear();
            corridors.clear();
            topologyRevision = view.topologyRevision;
        }
    }

    // A box is the union of its three shorter boxes and its far corner section.
    // Shared prefixes avoid a fresh volume walk for every endpoint.
    double corridor(int x, int y, int z) {
        checkRevision();
        long key = SectionPos.asLong(x, y, z);
        double cached = corridors.getOrDefault(key, -1);
        if (cached >= 0) return cached;
        double max = switch (section(x, y, z)) {
            case AIR -> 0;
            case FLUID -> FLUID_COST;
            case CLEAR, UNIFORM -> bounds.get(key);
            default -> Double.POSITIVE_INFINITY;
        };
        int dx = Integer.compare(Mth.floor(source.x) >> 4, x);
        int dy = Integer.compare(Mth.floor(source.y) >> 4, y);
        int dz = Integer.compare(Mth.floor(source.z) >> 4, z);
        if (dx != 0 && Double.isFinite(max)) max = Math.max(max, corridor(x + dx, y, z));
        if (dy != 0 && Double.isFinite(max)) max = Math.max(max, corridor(x, y + dy, z));
        if (dz != 0 && Double.isFinite(max)) max = Math.max(max, corridor(x, y, z + dz));
        corridors.put(key, max);
        return max;
    }

    boolean reaches(BlockPos target, double allowance) {
        double distance = Math.sqrt(target.distToCenterSqr(source));
        if (distance * corridor(target.getX() >> 4, target.getY() >> 4, target.getZ() >> 4) <= allowance) return true;
        return trace(target, allowance, distance, true);
    }

    private boolean trace(BlockPos target, double allowance, double distance, boolean boundClearSections) {
        double initial = allowance;
        boolean estimated = false;
        // Start at the target so its own resistance is evaluated only by the caller.
        Vec3 start = Vec3.atCenterOf(target), delta = source.subtract(start);
        if (section(target.getX() >> 4, target.getY() >> 4, target.getZ() >> 4) == MISSING) return false;
        // From a cell center the first crossed face is half a block along the dominant axis.
        double t = .5 / Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
        while (t < 1) {
            double sample = Math.min(1, t + 1.e-9);
            int x = Mth.floor(start.x + sample * delta.x), y = Mth.floor(start.y + sample * delta.y);
            int z = Mth.floor(start.z + sample * delta.z);
            byte type = section(x >> 4, y >> 4, z >> 4);
            if (type == MISSING) return false;
            int size = type == MIXED || type == CLEAR && !boundClearSections ? 1 : 16;
            double end = Math.min(
                    1,
                    Math.min(
                            exit(start.x, delta.x, x, size),
                            Math.min(exit(start.y, delta.y, y, size), exit(start.z, delta.z, z, size))));
            if (end <= t) return false;
            double traversed = (end - t) * distance;
            if (type == UNIFORM || type == CLEAR && boundClearSections) {
                allowance -= traversed * bounds.get(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
                estimated |= type == CLEAR;
            }
            if (type == FLUID) allowance -= traversed * FLUID_COST;
            if (size == 1) {
                cell.set(x, y, z);
                allowance -= traversed * cellCost(start);
            }
            if (allowance < 0) {
                return estimated && Double.isFinite(allowance) && trace(target, initial, distance, false);
            }
            t = end;
        }
        return true;
    }

    private double cellCost(Vec3 start) {
        var state = view.getBlockState(cell);
        if (state.isAir()) return 0;
        if (fluidOnly(state)) return FLUID_COST;
        double fixed = cost(state);
        if (Double.isFinite(fixed)) return fixed;
        double base = state.getFluidState().isEmpty() ? ROCK_COST : ROCK_COST + FLUID_COST;
        float resistance = state.getExplosionResistance(view.blocks.level, cell, view.blocks.context);
        if (view.blocks.immune(state, cell, resistance)) {
            var shape = state.getCollisionShape(view, cell);
            return shape.clip(start, source, cell) != null ? Double.POSITIVE_INFINITY : base;
        }
        // Sub-threshold armor absorbs a finite amount of energy. Compress high resistance
        // so a single ordinary obstacle cannot extinguish a high-energy core ray.
        return absorption(state, resistance);
    }

    private static double exit(double start, double delta, int cell, int size) {
        if (delta == 0) return Double.POSITIVE_INFINITY;
        int low = cell & -size;
        return ((delta > 0 ? low + size : low) - start) / delta;
    }
}
