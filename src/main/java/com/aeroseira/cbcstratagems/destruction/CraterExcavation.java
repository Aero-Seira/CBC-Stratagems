package com.aeroseira.cbcstratagems.destruction;

import java.util.BitSet;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** Trace against the intact terrain, then clear bottom-up and notify each exposed face once. */
final class CraterExcavation {
    private static final double STEP = .5;
    private static final double RAY_SPACING = .9;
    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));
    private static final float AIR_DECAY = .75f;
    private static final BlockState MISSING = Blocks.BEDROCK.defaultBlockState();

    private final BlastBlocks blocks;
    private final Vec3 center;
    private final double radius;
    private final int x0, y0, z0, width, plane, origin;
    private final int[] offsets = new int[BlastBlocks.FACES.length];
    private final LevelChunk[] columns;
    private final BlockState[] states;
    // Zero means unvisited, AIR_DECAY is open air, +infinity is opaque to the core.
    private final float[] decay;
    private final BitSet carved = new BitSet();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    CraterExcavation(BlastBlocks blocks, Vec3 center, double radius) {
        this.blocks = blocks;
        this.center = center;
        this.radius = radius;
        int reach = Mth.ceil(radius) + 2; // includes a halo for face and surface queries
        x0 = Mth.floor(center.x) - reach;
        y0 = Mth.floor(center.y) - reach;
        z0 = Mth.floor(center.z) - reach;
        width = 2 * reach + 1;
        plane = width * width;
        origin = (plane + width + 1) * reach;
        for (Direction face : BlastBlocks.FACES) {
            offsets[face.ordinal()] = face.getStepZ() * plane + face.getStepX() * width + face.getStepY();
        }
        columns = new LevelChunk[plane];
        for (int z = 0; z < width; z++) {
            for (int x = 0; x < width; x++) {
                var chunk = blocks.chunk(x0 + x, z0 + z);
                if (chunk != null && blocks.hasLoadedNeighbors(x0 + x, z0 + z)) columns[z * width + x] = chunk;
            }
        }
        states = new BlockState[plane * width];
        decay = new float[states.length];
    }

    int carve(@Nullable CanopySweep canopy) {
        int count = Mth.ceil(4 * Math.PI * radius * radius / (RAY_SPACING * RAY_SPACING));
        double rotation = blocks.random.nextDouble(2 * Math.PI);
        double strongest = 0;
        for (int i = 0; i < count; i++) {
            double dy = 1 - 2 * (i + .5) / count;
            double horizontal = Math.sqrt(1 - dy * dy);
            double angle = rotation + i * GOLDEN_ANGLE;
            double power = samplePower();
            strongest = Math.max(strongest, power);
            trace(horizontal * Math.cos(angle), dy, horizontal * Math.sin(angle), power, radius);
        }
        resolveSamplingGaps(strongest);
        for (int i = carved.nextSetBit(0); i >= 0; i = carved.nextSetBit(i + 1)) {
            unpack(i);
            // onRemove callbacks can replace a later planned block. Only clear the original state.
            var live = columns[i / width].getBlockState(pos);
            if (pos.distToCenterSqr(center) > radius * radius || !IgnitionTerrain.sameState(live, states[i])
                    || !blocks.clear(pos, live)) carved.clear(i);
        }
        for (int i = carved.nextSetBit(0); i >= 0; i = carved.nextSetBit(i + 1)) {
            unpack(i);
            if (canopy != null && !carved.get(i + 1) && (states[i].is(BlockTags.LOGS) || CanopySweep.foliage(states[i]))) {
                canopy.queueCoreContact(pos, radius * blocks.powerMultiplier);
            }
            for (Direction face : BlastBlocks.FACES) {
                if (!carved.get(i + offsets[face.ordinal()])) blocks.notifyFace(pos, face);
            }
        }
        return carved.cardinality();
    }

    private double samplePower() {
        return radius * (.82 + .32 * blocks.random.nextDouble()) * blocks.powerMultiplier;
    }

    // At the rim, even a dense angular lattice can straddle a single exposed voxel.
    // Recheck untouched solids beside ray-sampled air, and lone solids surrounded by carved faces.
    // Each confirmation traces the original terrain, so an immune shadow survives both passes.
    private void resolveSamplingGaps(double strongest) {
        for (int i = plane; i < decay.length - plane; i++) {
            float cost = decay[i];
            if (cost == AIR_DECAY || cost == Float.POSITIVE_INFINITY || carved.get(i)) continue;
            boolean missed = cost == 0 && besideOpenRay(i);
            if (!missed && !(carved.get(i - 1) && carved.get(i + 1) && carved.get(i - width)
                    && carved.get(i + width) && carved.get(i - plane) && carved.get(i + plane))) continue;
            unpack(i);
            double dx = pos.getX() + .5 - center.x, dy = pos.getY() + .5 - center.y, dz = pos.getZ() + .5 - center.z;
            double squared = dx * dx + dy * dy + dz * dz;
            if (squared == 0 || squared > radius * radius) continue;
            BlockState state = state(i);
            if (state == MISSING || state.isAir()) continue;
            double distance = Math.sqrt(squared);
            trace(dx / distance, dy / distance, dz / distance, missed ? samplePower() : strongest, distance);
        }
    }

    private boolean besideOpenRay(int i) {
        for (int offset : offsets) {
            if (decay[i + offset] == AIR_DECAY) return true;
        }
        return false;
    }

    private void trace(double dx, double dy, double dz, double power, double limit) {
        double deltaX = Math.abs(1 / dx), deltaY = Math.abs(1 / dy), deltaZ = Math.abs(1 / dz);
        double nextX = firstFace(center.x, dx), nextY = firstFace(center.y, dy), nextZ = firstFace(center.z, dz);
        int strideX = dx < 0 ? -width : width, strideY = dy < 0 ? -1 : 1, strideZ = dz < 0 ? -plane : plane;
        int i = origin;
        for (double t = 0; t < limit;) {
            double end = Math.min(limit, Math.min(nextX, Math.min(nextY, nextZ)));
            if (end > t) {
                float cost = decay[i];
                if (cost == 0) cost = sampleDecay(i);
                double spent = cost * (end - t);
                if (power <= spent) {
                    // Attenuation is constant within a voxel. At exhaustion, preserve the
                    // historical first half-block sample that decides whether this voxel breaks.
                    double first = Math.min(end, (Math.floor(t / STEP) + 1) * STEP);
                    if (cost != AIR_DECAY && power > cost * (first - t)) carved.set(i);
                    break;
                }
                power -= spent;
                if (cost != AIR_DECAY) carved.set(i);
            }
            // Simultaneous crossings advance every affected axis.
            if (end == nextX) { i += strideX; nextX += deltaX; }
            if (end == nextY) { i += strideY; nextY += deltaY; }
            if (end == nextZ) { i += strideZ; nextZ += deltaZ; }
            t = end;
        }
    }

    private static double firstFace(double coordinate, double direction) {
        if (direction == 0) return Double.POSITIVE_INFINITY;
        double fraction = coordinate - Mth.floor(coordinate);
        return direction < 0 ? -fraction / direction : (1 - fraction) / direction;
    }

    private float sampleDecay(int i) {
        BlockState state = state(i);
        if (state == MISSING) return decay[i] = Float.POSITIVE_INFINITY;
        var fluid = state.getFluidState();
        if (state.isAir() && fluid.isEmpty()) return decay[i] = AIR_DECAY;
        unpack(i);
        float resistance = state.getExplosionResistance(blocks.level, pos, blocks.context);
        if (!fluid.isEmpty()) resistance = Math.max(resistance, fluid.getExplosionResistance(blocks.level, pos, blocks.context));
        if (blocks.immune(state, pos, resistance)) return decay[i] = Float.POSITIVE_INFINITY;

        // A grazing ray spends less energy breaking an exposed face than tunnelling through bulk material.
        float material = Math.max(0, resistance) + .3f;
        float solidCost = 1.10f + .043f * material;
        for (int offset : offsets) {
            if (state(i + offset).isAir()) {
                solidCost = .21f + .043f * material;
                break;
            }
        }
        return decay[i] = AIR_DECAY + solidCost;
    }

    private BlockState state(int i) {
        if (states[i] == null) {
            unpack(i);
            var chunk = columns[i / width];
            states[i] = chunk == null || blocks.level.isOutsideBuildHeight(pos) ? MISSING : chunk.getBlockState(pos);
        }
        return states[i];
    }

    private void unpack(int i) {
        int column = i / width;
        pos.set(x0 + column % width, y0 + i % width, z0 + column / width);
    }
}
